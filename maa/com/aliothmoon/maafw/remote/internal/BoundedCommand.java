// Delta Assistant platform adapter for Maa Android runtime. AGPL-3.0.
// Owns a single argv invocation. No shell interpolation, command logging or automatic retries.
package com.aliothmoon.maafw.remote.internal;

import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;

/**
 * A deadline includes launch, reading the merged pipe and waiting for exit. Never wait for EOF or
 * process destruction on the caller. A blocked launcher/pipe can only occupy a bounded worker slot.
 * Once starting has been claimed the result may be unknown, even if the caller has already stopped.
 */
public final class BoundedCommand {
    private BoundedCommand() {}
    public enum Status { EXITED, CANCELLED, TIMEOUT, BUSY, TOO_LARGE, IO_ERROR }
    public static final class Result {
        public final Status status;
        public final boolean dispatched;
        public final int exitCode;
        public final String output;
        private Result(Status status,boolean dispatched,int code,String text) {
            this.status=status; this.dispatched=dispatched; exitCode=code; output=text;
        }
        public boolean success(){return status==Status.EXITED && exitCode==0;}
        private static Result failure(Status reason,boolean dispatched){
            return new Result(reason,dispatched,-1,"");
        }
    }

    interface Launcher { Process start(String[] argv) throws Exception; }
    private static final Launcher SYSTEM=argv->new ProcessBuilder(argv).redirectErrorStream(true).start();
    private static final AtomicInteger SERIAL=new AtomicInteger();
    private static ThreadPoolExecutor pool(String kind,int limit){
        // No pending command queue. A handoff must never turn into deferred input.
        return new ThreadPoolExecutor(0,limit,15,TimeUnit.SECONDS,new SynchronousQueue<>(),task->{
            Thread thread=new Thread(task,"maa-"+kind+"-"+SERIAL.incrementAndGet());
            thread.setDaemon(true);
            return thread;
        });
    }
    private static final ExecutorService WORKERS=pool("cmd",6);
    private static final ExecutorService REAPERS=pool("reap",6);

    public static Result run(String[] argv,long timeoutMs,int maxBytes,BooleanSupplier cancelled) {
        return run(argv,timeoutMs,maxBytes,cancelled,SYSTEM,WORKERS);
    }

    static Result run(String[] argv,long timeoutMs,int maxBytes,BooleanSupplier cancelled,
                      Launcher launcher,Executor executor) {
        if(argv==null || argv.length==0 || timeoutMs<=0 || timeoutMs>600_000 || maxBytes<=0
                || maxBytes>16*1024*1024)throw new IllegalArgumentException("Invalid command limits");
        if(Thread.currentThread().isInterrupted() || cancelled(cancelled))
            return Result.failure(Status.CANCELLED,false);
        long deadline=System.nanoTime()+TimeUnit.MILLISECONDS.toNanos(timeoutMs);
        Job job=new Job(argv.clone(),maxBytes,launcher,cancelled,deadline);
        FutureTask<Result> task=new FutureTask<>(job);
        try {
            executor.execute(task);
        } catch(RejectedExecutionException busy) {
            return job.abort(task,Status.BUSY);
        }
        for(;;){
            if(Thread.currentThread().isInterrupted() || cancelled(cancelled))
                return job.abort(task,Status.CANCELLED);
            long remaining=deadline-System.nanoTime();
            if(remaining<=0)return job.abort(task,Status.TIMEOUT);
            try {
                return task.get(cancelled==null?remaining:Math.min(remaining,40_000_000L),TimeUnit.NANOSECONDS);
            } catch(TimeoutException pending){
                // Check the absolute deadline again, even when a cancellation poll took time.
            } catch(InterruptedException stop){
                Thread.currentThread().interrupt();
                return job.abort(task,Status.CANCELLED);
            } catch(ExecutionException | CancellationException failure){
                return job.abort(task,Status.IO_ERROR);
            }
        }
    }

    private static boolean cancelled(BooleanSupplier stop){
        if(stop==null)return false;
        try{return stop.getAsBoolean();}catch(RuntimeException stale){return true;}
    }

    private static void close(Closeable stream){
        try{stream.close();}catch(Exception ignored){}
    }

    private static void terminate(Process child){
        try{child.destroyForcibly();}catch(RuntimeException failure){
            try{child.destroy();}catch(RuntimeException ignored){}
        }
    }

    private static final class Job implements Callable<Result>{
        private static final int NEW=0, CLAIMED=1, WITHDRAWN=2;
        final AtomicInteger phase=new AtomicInteger(NEW);
        final String[] argv;
        final int cap;
        final Launcher launcher;
        final BooleanSupplier stop;
        final long deadline;
        volatile Process child;
        volatile boolean aborted;
        Job(String[] args,int cap,Launcher launcher,BooleanSupplier stop,long deadline){
            argv=args;this.cap=cap;this.launcher=launcher;this.stop=stop;this.deadline=deadline;
        }
        Result abort(FutureTask<Result> task,Status reason){
            aborted=true;
            phase.compareAndSet(NEW,WITHDRAWN);
            task.cancel(true);
            Process current=child;
            if(current!=null){
                try{REAPERS.execute(()->terminate(current));}
                catch(RejectedExecutionException ignored){} // Worker also reaps on exit.
            }
            return Result.failure(reason,phase.get()==CLAIMED);
        }
        @Override public Result call(){
            if(aborted || cancelled(stop))return Result.failure(Status.CANCELLED,false);
            if(deadline-System.nanoTime()<=0)return Result.failure(Status.TIMEOUT,false);
            if(!phase.compareAndSet(NEW,CLAIMED))return Result.failure(Status.CANCELLED,false);
            Process p=null;
            boolean exited=false;
            try{
                if(aborted || Thread.currentThread().isInterrupted())return Result.failure(Status.CANCELLED,false);
                p=launcher.start(argv);
                child=p;
                // A cancelled call can race start(). A returned process is still ours to release.
                if(aborted)return Result.failure(Status.CANCELLED,true);
                close(p.getOutputStream());
                InputStream input=p.getInputStream();
                byte[] buffer=new byte[4096];
                ByteArrayOutputStream data=new ByteArrayOutputStream(Math.min(cap,buffer.length));
                for(int n;(n=input.read(buffer))!=-1;){
                    if(aborted)return Result.failure(Status.CANCELLED,true);
                    if(n>cap-data.size())return Result.failure(Status.TOO_LARGE,true);
                    data.write(buffer,0,n);
                }
                int code=p.waitFor();
                exited=true;
                return new Result(Status.EXITED,true,code,new String(data.toByteArray(),StandardCharsets.UTF_8));
            } catch(InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                return Result.failure(Status.CANCELLED,true);
            } catch(Exception failure){
                return Result.failure(Status.IO_ERROR,true);
            } finally {
                if(p!=null){
                    if(!exited)terminate(p);
                    close(p.getOutputStream());
                    close(p.getInputStream());
                    close(p.getErrorStream());
                }
                child=null;
            }
        }
    }
}
