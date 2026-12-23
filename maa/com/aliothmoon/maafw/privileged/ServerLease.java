// Delta Assistant (AGPL-3.0), 2026-12-21. Local ServerLease from 5cf4d30f, src/local/delta/collector/ServerLease.java.
// Moved into the Maa runtime to share authorization and launch rules across controller and short-lived sessions.
package com.aliothmoon.maafw.privileged;

import java.util.function.LongSupplier;

/**
 * Grants are checked for every transaction. A brief gap in the authority can
 * delay admission, never re-run a call. No lock is held across Binder calls.
 */
final class ServerLease<B> {
    enum Result { ALLOW, WAIT, REVOKED, CHANGED, EXPIRED, CLOSED }
    interface Source<B> {
        B current();
        int uid(B binder) throws Exception;
        boolean granted(B binder) throws Exception;
    }

    static final long GRACE_MS=3000;
    private final Source<B> source;
    private final int uid;
    private final LongSupplier clock;
    private long deadline=Long.MAX_VALUE;
    private Result end;
    private B verified;
    private long generation;
    synchronized long generation(){return generation;}

    ServerLease(Source<B> source,int uid,LongSupplier clock){
        this.source=source;
        this.uid=uid;
        this.clock=clock;
    }

    synchronized void close(){end=Result.CLOSED;}

    private synchronized Result terminal(){
        if(end==null && clock.getAsLong()>=deadline)end=Result.EXPIRED;
        return end;
    }

    Result check(){
        B prior;
        synchronized(this){
            if(terminal()!=null)return end;
            prior=verified;
        }
        B binder=null;
        Result result=Result.WAIT;
        try{
            binder=source.current();
            if(binder!=null){
                if(prior!=binder && source.uid(binder)!=uid)result=Result.CHANGED;
                else result=source.granted(binder)?Result.ALLOW:Result.REVOKED;
            }
        }catch(SecurityException denied){result=Result.REVOKED;}
        catch(Exception unavailable){result=Result.WAIT;}
        synchronized(this){
            if(terminal()!=null)return end;
            // current() only reads the local SDK reference, never does IPC.
            if(binder!=source.current())result=Result.WAIT;
            if(result==Result.ALLOW){
                if(verified!=binder || deadline!=Long.MAX_VALUE)generation++;
                verified=binder;
                deadline=Long.MAX_VALUE;
            }else if(result==Result.WAIT){
                if(deadline==Long.MAX_VALUE)deadline=clock.getAsLong()+GRACE_MS;
            }else end=result;
            return result;
        }
    }
}
