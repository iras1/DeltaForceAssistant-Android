package com.aliothmoon.maafw.remote.internal;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import java.util.function.BooleanSupplier;
import static com.aliothmoon.maafw.remote.internal.BoundedCommand.*;

public final class RuntimeCommandChecks {
    private static final String[] SAMPLE={"test-command","argument-must-never-be-logged"};
    private static final ExecutorService workers=Executors.newFixedThreadPool(4);
    private static void check(boolean ok,String message){if(!ok)throw new AssertionError(message);}
    private static void uninterruptible(CountDownLatch gate){
        for(;;)try {gate.await();return;}catch(InterruptedException ignored){}
    }
    private static void await(CountDownLatch signal) throws InterruptedException {
        check(signal.await(3,TimeUnit.SECONDS),"cleanup not observed");
    }
    private static final class Stub extends Process{
        final CountDownLatch stopped=new CountDownLatch(1);
        final CountDownLatch read=new CountDownLatch(1);
        final CountDownLatch waited=new CountDownLatch(1);
        InputStream input;
        int code;
        boolean stallExit;
        Stub(String text){input=new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8));}
        Stub freezeRead(){
            input=new InputStream(){
                @Override public int read(){read.countDown();uninterruptible(stopped);return -1;}
            };
            return this;
        }
        @Override public InputStream getInputStream(){return input;}
        @Override public InputStream getErrorStream(){return new ByteArrayInputStream(new byte[0]);}
        @Override public OutputStream getOutputStream(){return new ByteArrayOutputStream();}
        @Override public void destroy(){stopped.countDown();}
        @Override public Process destroyForcibly(){destroy();return this;}
        @Override public int waitFor(){waited.countDown();if(stallExit)uninterruptible(stopped);return code;}
        @Override public int exitValue(){return code;}
    }
    private static Result exec(long ms,Launcher launcher,BooleanSupplier stop){
        return BoundedCommand.run(SAMPLE,ms,64,stop,launcher,workers);
    }
    private static void noDispatch() throws Exception{
        AtomicInteger calls=new AtomicInteger();
        Launcher count=a->{calls.incrementAndGet();return new Stub("no");};
        Result early=exec(250,count,()->true);
        check(!early.dispatched && early.status==Status.CANCELLED,"pre-cancel");
        AtomicReference<Runnable> queued=new AtomicReference<>();
        Result pending=BoundedCommand.run(SAMPLE,30,64,null,count,queued::set);
        check(!pending.dispatched && pending.status==Status.TIMEOUT,"pre-start timeout");
        queued.get().run();
        Result rejected=BoundedCommand.run(SAMPLE,50,64,null,count,r->{throw new RejectedExecutionException();});
        check(rejected.status==Status.BUSY && !rejected.dispatched,"busy queue");
        check(calls.get()==0,"late command dispatched");
    }
    private static void limits() throws Exception{
        Stub p=new Stub("测试\n");
        Result ok=exec(2000,a->p,null);
        check(ok.dispatched && ok.success() && ok.output.equals("测试\n") && ok.exitCode==0,"UTF-8");
        Stub denied=new Stub("denied");denied.code=7;
        Result failed=exec(2000,a->denied,null);
        check(!failed.success() && failed.status==Status.EXITED && failed.exitCode==7,"exit status");
        check(exec(2000,a->new Stub(new String(new char[64])),null).success(),"exact cap");
        Stub huge=new Stub(new String(new char[65]));
        Result overflow=exec(2000,a->huge,null);
        check(overflow.status==Status.TOO_LARGE && overflow.output.isEmpty(),"partial output must never escape");
        await(huge.stopped);
        Result io=exec(2000,a->{throw new IOException(a[1]);},null);
        check(io.status==Status.IO_ERROR && io.output.isEmpty() && !io.toString().contains(SAMPLE[1]),"error redaction");
    }
    private static void hangAndCancel() throws Exception{
        Stub stalled=new Stub("x").freezeRead();
        Result hung=exec(190,a->stalled,null);
        check(hung.status==Status.TIMEOUT && hung.dispatched,"no EOF");
        await(stalled.stopped);
        Stub wait=new Stub("ok"); wait.stallExit=true;
        Result blocked=exec(190,a->wait,null);
        check(blocked.status==Status.TIMEOUT && blocked.dispatched,"waitFor");
        await(wait.stopped);
        Stub late=new Stub("late");
        CountDownLatch gate=new CountDownLatch(1);
        AtomicInteger calls=new AtomicInteger();
        Result race=exec(220,a->{calls.incrementAndGet();uninterruptible(gate);return late;},null);
        gate.countDown();
        check(race.dispatched && race.status==Status.TIMEOUT && calls.get()==1,"launcher");
        await(late.stopped);
        Stub cancel=new Stub("never").freezeRead();
        Result cancelled=exec(4000,a->{calls.incrementAndGet();return cancel;},()->cancel.read.getCount()==0);
        check(cancelled.status==Status.CANCELLED && cancelled.dispatched && calls.get()==2,"lost reply replay");
        await(cancel.stopped);
        Stub interrupt=new Stub("never").freezeRead();
        AtomicBoolean preserved=new AtomicBoolean();
        Thread caller=new Thread(()->{
            Result result=exec(5000,a->interrupt,null);
            preserved.set(result.status==Status.CANCELLED && result.dispatched && Thread.currentThread().isInterrupted());
        });
        caller.start();await(interrupt.read);caller.interrupt();caller.join(2000);
        check(preserved.get() && !caller.isAlive(),"interrupt preservation");
        await(interrupt.stopped);
        for(int i=0;i<100;i++)check(exec(2000,a->new Stub("a"),null).success(),"post-cleanup");
    }

    private static Result child(String task,long ms,int bytes) {
        String java=new File(System.getProperty("java.home"),"bin/"+(File.separatorChar=='\\'?"java.exe":"java")).getPath();
        return BoundedCommand.run(new String[]{java,"-cp",System.getProperty("java.class.path"),
            RuntimeCommandChecks.class.getName(),task},ms,bytes,null);
    }
    public static void main(String[] args)throws Exception{
        if(args.length!=0){
            if("pipe".equals(args[0])){
                byte[] buf=new byte[4096];
                for(int n=0;n<64;n++)System.out.write(buf);
                System.err.print("tail");
            }else if("stall".equals(args[0]))Thread.sleep(8000);
            else System.exit(9);
            return;
        }
        try{
            noDispatch();limits();hangAndCancel();
            System.out.println("PASS predispatch, cancellation, busy, late start, blocked pipe/exit, overflow, redaction, interrupt, 100 follow-up commands");
            Result pipe=child("pipe",8000,400000);
            check(pipe.success() && pipe.output.length()==262148 && pipe.output.endsWith("tail"),"real large merged output");
            Result bad=child("fail",8000,65536);
            check(!bad.success() && bad.exitCode==9,"real error");
            long started=System.nanoTime();
            Result asleep=child("stall",500,65536);
            check(asleep.status==Status.TIMEOUT && System.nanoTime()-started<4_000_000_000L,"bounded real process");
            check(child("fail",8000,65536).exitCode==9,"new child after timeout");
            System.out.println("PASS real child, 256KiB pipe, exit, 500ms deadline and clean reuse");
        }finally{workers.shutdownNow();}
    }
}
