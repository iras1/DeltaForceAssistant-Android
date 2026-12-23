package com.aliothmoon.maafw.root;

import java.util.concurrent.atomic.AtomicInteger;

/** Verify status using the existing test hook. This never halts a process. */
public final class WorkerExitChecks {
    public static void main(String[] args){
        AtomicInteger status=new AtomicInteger(-1);
        ProcessExit.halt=code->{if(!status.compareAndSet(-1,code))throw new AssertionError("duplicate exit");};
        ProcessExit.fail("startup");
        ProcessExit.exit("late",()->{});
        if(status.get()!=1)throw new AssertionError("startup failure was reported as clean");
        ProcessExit.resetForTest();
        status.set(-1);
        ProcessExit.exit("close",()->{});
        if(status.get()!=0)throw new AssertionError("unclean exit");
        System.out.println("PASS failed worker startup and clean release have distinct exit codes");
    }
}
