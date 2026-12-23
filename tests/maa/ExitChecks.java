package com.aliothmoon.maafw.root;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/** Replace the upstream halt hook inside this test JVM. No process is killed. */
public final class ExitChecks {
    public static void main(String[] args)throws Exception{
        LinkedBlockingQueue<Integer> result=new LinkedBlockingQueue<>();
        ProcessExit.halt=result::add;
        AtomicInteger calls=new AtomicInteger();
        ProcessExit.exit("clean",()->{
            calls.incrementAndGet();
            ProcessExit.exit("same-thread",calls::incrementAndGet);
        });
        assert calls.get()==2 && result.remove()==0;
        ProcessExit.resetForTest();
        ProcessExit.exit("failed",()->{throw new IllegalStateException("cleanup");});
        assert result.remove()==0;
        ProcessExit.resetForTest();

        CountDownLatch entered=new CountDownLatch(1);
        CountDownLatch release=new CountDownLatch(1);
        ProcessExit.deadlineMs=140;
        Thread owner=new Thread(()->ProcessExit.exit("slow",()->{
            entered.countDown();
            try{release.await(3,TimeUnit.SECONDS);}catch(InterruptedException e){Thread.currentThread().interrupt();}
        }));
        owner.start();
        try{
            assert entered.await(1,TimeUnit.SECONDS);
            ProcessExit.exit("competing owner",calls::incrementAndGet);
            assert calls.get()==2 && Integer.valueOf(1).equals(result.poll(2,TimeUnit.SECONDS));
        }finally{
            release.countDown();
            owner.join(2000);
        }
        // The test halt returns, unlike the platform's halt.
        assert !owner.isAlive() && result.remove()==0 && result.isEmpty();
        System.out.println("PASS process exit, reentrant cleanup, failed cleanup, one owner, bounded exit deadline");
    }
}
