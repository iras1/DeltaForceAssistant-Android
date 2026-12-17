package local.delta.collector;

import android.os.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.*;

/** The UI never waits for a pipe, a logcat child or a service binder. */
final class DiagnosticStreams {
    private final SessionFiles files;
    private final ScopedLogcat local;
    private final long sessionStart=ScopedLogcat.startup();
    private final IBinder owner=new Binder();
    private final ExecutorService serial=Executors.newSingleThreadExecutor(r->new Thread(r,"diagnostics-link"));
    private IScreen attached;
    private ParcelFileDescriptor pipe;
    private Thread reader;
    private volatile boolean closed;
    DiagnosticStreams(SessionFiles files){
        this.files=files;
        local=new ScopedLogcat(sessionStart,files.app::add,null);
        local.start();
        note("# 等待特权服务连接。未授权、未连接或系统限制时没有对应的 logcat。");
    }
    private void note(String line){
        if(!closed)try{files.service.add(line);}catch(IOException ignored){}
    }
    synchronized void bind(IScreen remote,boolean root){
        if(closed)return;
        try{serial.execute(()->{
            if(attached==remote || closed)return;
            disconnect();
            try{
                note("# source="+(root?"Root":"Shizuku")+" connected "+java.time.Instant.now());
                ParcelFileDescriptor fd=remote.beginDiagnosticLog(owner,sessionStart);
                if(fd==null){note("# service logcat unavailable");return;}
                if(closed){fd.close();remote.endDiagnosticLog(owner);return;}
                attached=remote;pipe=fd;
                reader=new Thread(()->{
                    try(BufferedReader in=new BufferedReader(new InputStreamReader(
                            new ParcelFileDescriptor.AutoCloseInputStream(fd),StandardCharsets.UTF_8))){
                        boolean ended=false;
                        for(String line;!closed && (line=in.readLine())!=null;){
                            if(line.startsWith("# records="))ended=true;
                            note(line);
                        }
                        if(!ended)note("# service stream interrupted before final marker");
                    }catch(IOException e){note("# stream disconnected");}
                },"diagnostics-receiver");
                reader.start();
            }catch(Exception e){note("# service capture failed "+e.getClass().getSimpleName());}
        });}catch(RejectedExecutionException ignored){}
    }
    synchronized void unbind(IScreen remote){
        if(closed || remote==null)return;
        try{serial.execute(()->{if(attached==remote)disconnect();});}catch(RejectedExecutionException ignored){}
    }
    private void disconnect(){
        IScreen previous=attached;attached=null;
        if(previous!=null)try{previous.endDiagnosticLog(owner);}catch(Exception ignored){note("# service stopped");}
        if(reader!=null)try{reader.join(350);}catch(InterruptedException e){Thread.currentThread().interrupt();}
        if(pipe!=null)try{pipe.close();}catch(IOException ignored){}
        reader=null;pipe=null;
    }
    void close(){
        Future<?> stop;
        synchronized(this){
            if(closed)return;
            stop=serial.submit(this::disconnect);
            serial.shutdown();
        }
        local.stop();
        try{stop.get(1300,TimeUnit.MILLISECONDS);}catch(Exception e){
            note("# service close timed out");
            if(pipe!=null)try{pipe.close();}catch(IOException ignored){}
        }finally{closed=true;}
    }
}
