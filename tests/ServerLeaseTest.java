package com.aliothmoon.maafw.privileged;

import java.util.concurrent.*;
import static java.util.concurrent.TimeUnit.SECONDS;
import static com.aliothmoon.maafw.privileged.ServerLease.Result.*;

public final class ServerLeaseTest {
    static final class Peer {
        final int uid;
        int reads, grants;
        boolean ok=true;
        Peer(int uid){this.uid=uid;}
    }
    static final class Fake implements ServerLease.Source<Peer> {
        volatile Peer live=new Peer(7);
        Peer slow;
        long now;
        final CountDownLatch entered=new CountDownLatch(1),release=new CountDownLatch(1);
        public Peer current(){return live;}
        public int uid(Peer b){b.reads++;return b.uid;}
        public boolean granted(Peer b)throws Exception{
            b.grants++;
            if(b==slow){entered.countDown();release.await();}
            return b.ok;
        }
        ServerLease<Peer> open(){return new ServerLease<>(this,7,()->now);}
    }
    static void eq(Object want,Object got){
        if(!want.equals(got))throw new AssertionError("expected "+want+", got "+got);
    }
    static void auth(){
        Fake f=new Fake();
        ServerLease<Peer> l=f.open();
        eq(ALLOW,l.check());eq(ALLOW,l.check());
        eq(1,f.live.reads);eq(2,f.live.grants);
        f.live.ok=false;eq(REVOKED,l.check());
        f.live.ok=true;eq(REVOKED,l.check());
        l=f.open();eq(ALLOW,l.check());
        f.live=new Peer(8);eq(CHANGED,l.check());
        f.live=new Peer(7);eq(CHANGED,l.check());
    }
    static void timeout(){
        Fake f=new Fake();
        ServerLease<Peer> l=f.open();
        eq(ALLOW,l.check());
        for(long delay:new long[]{418,2999,3000}){
            f.live=null;eq(WAIT,l.check());
            f.now+=delay;f.live=new Peer(7);
            if(delay<3000){eq(ALLOW,l.check());eq(1,f.live.reads);}
            else{eq(EXPIRED,l.check());eq(EXPIRED,l.check());}
        }
    }
    static void race(boolean close)throws Exception{
        Fake f=new Fake();
        f.slow=f.live;
        ServerLease<Peer> old=f.open();
        ExecutorService pool=Executors.newFixedThreadPool(2);
        try{
            Future<ServerLease.Result> late=pool.submit(old::check);
            if(!f.entered.await(3,SECONDS))throw new AssertionError("granted timeout");
            if(close)pool.submit(old::close).get(3,SECONDS);
            f.live=new Peer(7);
            ServerLease<Peer> next=f.open();
            eq(ALLOW,pool.submit(next::check).get(3,SECONDS));
            f.release.countDown();
            eq(close?CLOSED:WAIT,late.get(3,SECONDS));
            eq(close?CLOSED:ALLOW,old.check());
            eq(ALLOW,next.check());
        }finally{f.release.countDown();pool.shutdownNow();}
    }
    public static void main(String[] args)throws Exception{
        auth();timeout();race(true);race(false);
        System.out.println("PASS server: fresh grant, revoke, UID, 418 ms restart, 3 s expiry, stale return and close");
    }
}
