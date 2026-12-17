package local.delta.collector;

import android.os.IBinder;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;
import android.util.Log;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.concurrent.*;

/** A reader for the process that constructs it. Neither the PID nor the filter is supplied by a caller. */
final class ScopedLogcat {
    interface Lines {void put(String text)throws IOException;}
    private final Lines lines;
    private final long from;
    private final int pid=android.os.Process.myPid();
    private final Runnable finished;
    private volatile Process child;
    private volatile boolean closing,abort;
    // logcat can block forever if its selected process dies without another log record.
    // stdin belongs solely to this process. Kernel EOF on owner death wakes the guard
    // even when no Binder callback or Java finally block can run. Only fixed argv follows.
    private static final String GUARD=
            "\"$@\" </dev/null & reader=$!; exec 1>&-; read -r unused; "
            +"if [ \"$(jobs -p %1 2>/dev/null)\" = \"$reader\" ]; then "
            +"kill -KILL \"$reader\" 2>/dev/null; fi; wait \"$reader\" 2>/dev/null";
    private final CountDownLatch done=new CountDownLatch(1);
    ScopedLogcat(long from,Lines lines,Runnable finished){
        this.from=from;this.lines=lines;this.finished=finished;
    }
    static long startup(){
        long elapsed=SystemClock.elapsedRealtime(),start=android.os.Process.getStartElapsedRealtime();
        return System.currentTimeMillis()-(start>0 && start<=elapsed?elapsed-start:0);
    }
    void start(){
        new Thread(this::read,"feedback-logcat").start();
        Log.i("DeltaDiag","capture.begin");
    }
    private void read(){
        int received=0;
        try{
            lines.put("# own process pid="+pid+" since="+from+" main system crash");
            String time=String.format(Locale.US,"%d.%03d",from/1000,from%1000);
            if(abort)return;
            child=new ProcessBuilder("/system/bin/sh","-c",GUARD,"diagnostic-log",
                    "/system/bin/logcat","-b","main","-b","system","-b","crash",
                    "--pid="+pid,"-v","threadtime","-v","epoch","-T",time,"*:V").start();
            if(abort)return;
            try(BufferedReader in=new BufferedReader(new InputStreamReader(child.getInputStream(),StandardCharsets.UTF_8))){
                for(String raw;(raw=in.readLine())!=null;){
                    String safe=LogFilter.parse(raw,pid,from);
                    if(safe==null)continue;
                    lines.put(safe);received++;
                    if(closing && safe.endsWith(" DeltaDiag: capture.end"))break;
                }
            }
        }catch(Exception error){
            try{if(!closing)lines.put("# unavailable "+error.getClass().getSimpleName());}catch(IOException ignored){}
        }finally{
            Process p=child;
            if(p!=null){
                signal(p);
                try{if(!p.waitFor(350,TimeUnit.MILLISECONDS))p.destroy();}
                catch(InterruptedException stop){Thread.currentThread().interrupt();}
            }
            try{lines.put("# records="+received+(received==0?" logcat unavailable or empty":"")+
                    (closing?" stopped":" stream ended early"));}catch(IOException ignored){}
            try{if(finished!=null)finished.run();}finally{done.countDown();}
        }
    }
    private static void signal(Process p){
        try{p.getOutputStream().close();}catch(IOException ignored){}
    }
    void stop(){
        closing=true;
        Log.i("DeltaDiag","capture.end");
        try{if(done.await(350,TimeUnit.MILLISECONDS))return;}
        catch(InterruptedException e){Thread.currentThread().interrupt();}
        abort=true;
        Process p=child;
        if(p!=null)signal(p);
        try{done.await(400,TimeUnit.MILLISECONDS);}catch(InterruptedException e){Thread.currentThread().interrupt();}
    }
    // The service supplies a read-only endpoint. It never accepts a filename, PID, command or output target.
    static final class Remote implements IBinder.DeathRecipient {
        final IBinder owner;
        final ScopedLogcat capture;
        final OutputStream out;
        volatile boolean ended;
        Remote(IBinder client,ParcelFileDescriptor write,long start){
            owner=client;
            out=new ParcelFileDescriptor.AutoCloseOutputStream(write);
            capture=new ScopedLogcat(start,line->out.write((line+"\n").getBytes(StandardCharsets.UTF_8)),this::disconnect);
        }
        void disconnect(){
            ended=true;
            try{out.close();}catch(IOException ignored){}
            try{owner.unlinkToDeath(this,0);}catch(RuntimeException ignored){}
        }
        @Override public void binderDied(){disconnect();capture.stop();}
    }
}
