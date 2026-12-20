package local.delta.collector;

import android.os.IBinder;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;
import java.io.IOException;
import java.io.OutputStream;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import moe.shizuku.server.IRemoteProcess;
import moe.shizuku.server.IShizukuService;
import rikka.shizuku.Shizuku;

/** Shizuku only launches the process. IScreen and the owner Binder go directly between peers. */
final class IndependentProcess {
    private static final ServerLease.Source<IBinder> SERVER=new ServerLease.Source<IBinder>(){
        public IBinder current(){return Shizuku.getBinder();}
        public int uid(IBinder b)throws Exception{return IShizukuService.Stub.asInterface(b).getUid();}
        public boolean granted(IBinder b)throws Exception{
            return IShizukuService.Stub.asInterface(b).checkSelfPermission();
        }
    };
    private final AtomicBoolean closed=new AtomicBoolean();
    private final ExecutorService checks=Executors.newSingleThreadExecutor(
            r->new Thread(r,"control-grant"));
    private volatile ServerLease<IBinder> lease;
    private volatile IRemoteProcess child;
    long generation(){
        ServerLease<IBinder> current=lease;
        return current==null?0:current.generation();
    }

    void start(IBinder source,int uid,String command,String nonce)throws Exception{
        lease=new ServerLease<>(SERVER,uid,SystemClock::elapsedRealtime);
        if(closed.get() || !CompatLink.granted(source) || SERVER.uid(source)!=uid
                || source!=SERVER.current() || closed.get())throw new SecurityException();
        // Keep the one-use invitation off argv and out of diagnostics. No dynamic
        // input other than the quoted installed APK path is part of the command.
        IRemoteProcess process=IShizukuService.Stub.asInterface(source).newProcess(
                new String[]{"/system/bin/sh","-c",command+" >/dev/null 2>&1"},null,null);
        if(process==null)throw new IOException("launcher unavailable");
        child=process;
        if(closed.get()){terminate(process);return;}
        try(OutputStream stream=new ParcelFileDescriptor.AutoCloseOutputStream(process.getOutputStream())){
            if(!closed.get())stream.write((nonce+"\n").getBytes("US-ASCII"));
        }catch(Exception | LinkageError failure){
            close(false);
            throw failure;
        }
    }

    ServerLease.Result authorize(){
        ServerLease<IBinder> current=lease;
        if(current==null || closed.get())return ServerLease.Result.CLOSED;
        // A faulty server can hang inside a single permission call. Bound the
        // caller's wait as well as the retry window. Never submit IScreen here.
        Future<ServerLease.Result> check=null;
        try{
            check=checks.submit(()->awaitGrant(current));
            return check.get(ServerLease.GRACE_MS+500,TimeUnit.MILLISECONDS);
        }catch(InterruptedException e){
            Thread.currentThread().interrupt();
        }catch(ExecutionException | TimeoutException | RuntimeException e){
            current.close();
        }finally{
            if(check!=null && !check.isDone())check.cancel(true);
        }
        return ServerLease.Result.EXPIRED;
    }
    private ServerLease.Result awaitGrant(ServerLease<IBinder> current){
        for(;;){
            ServerLease.Result result=current.check();
            if(result!=ServerLease.Result.WAIT)return result;
            // The user service has not dispatched this transaction yet.
            SystemClock.sleep(80);
        }
    }

    void close(boolean attached){
        if(!closed.compareAndSet(false,true))return;
        ServerLease<IBinder> current=lease;
        if(current!=null)current.close();
        checks.shutdownNow();
        IRemoteProcess process=child;
        child=null;
        // After handshake, graceful shutdown runs through IScreen, independent
        // of the launcher's lifetime. The service also watches the app Binder.
        if(!attached && process!=null)new Thread(()->terminate(process),"control-abort").start();
    }

    private static void terminate(IRemoteProcess process){
        try{process.destroy();}catch(Exception | LinkageError ignored){}
    }
}
