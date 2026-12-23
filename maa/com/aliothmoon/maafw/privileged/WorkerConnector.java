// Adapted 2026-12-21 for Delta Assistant (AGPL-3.0). MaaFwApp v0.3.0 @ 66ba63ed
// app/src/main/java/com/aliothmoon/maafw/privileged/ProcessServiceConnectorBackend.kt
// IScreen launcher and two-way confirmation for Shizuku, an existing su or the verified rish compatibility loader.
package com.aliothmoon.maafw.privileged;

import android.os.*;
import com.aliothmoon.maafw.domain.RemoteBackend;
import com.aliothmoon.maafw.root.BootstrapOwner;
import com.topjohnwu.superuser.Shell;
import moe.shizuku.server.IRemoteProcess;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import static com.aliothmoon.maafw.root.RootServiceBootstrapProvider.*;
import static com.aliothmoon.maafw.privileged.RemoteServiceManager.*;

/** A single token, launcher and guarded peer. This class never retries a screen operation. */
final class WorkerConnector implements Connector<IBinder>,RemoteServiceConnectorBackend.Callbacks {
    private final RemoteServiceHost host;
    private final IBinder source;
    private Shell session;
    private final Stage stage;
    private final String nonce=UUID.randomUUID().toString().replace("-","");
    private final AtomicBoolean closed=new AtomicBoolean(),failed=new AtomicBoolean(),registered=new AtomicBoolean();
    private final AtomicReference<IRemoteProcess> child=new AtomicReference<>();
    private final RemoteAccessCoordinator access;
    private final ProcessServiceConnectorBackend backend;
    private final long start=SystemClock.elapsedRealtime();
    private volatile java.lang.Process rish;
    private volatile IBinder peer;
    private Events<IBinder> events;
    private final IBinder.DeathRecipient stopped=()->fail("Shizuku 已停止");

    WorkerConnector(RemoteServiceHost host,Stage stage,IBinder source,Shell session){
        this.host=host;
        this.stage=stage;
        this.source=source;
        this.session=session;
        RemoteBackend kind=stage==Stage.ROOT_WORKER?RemoteBackend.ROOT:RemoteBackend.SHIZUKU;
        access=new RemoteAccessCoordinator(kind,source,stage==Stage.INDEPENDENT);
        backend=new ProcessServiceConnectorBackend(kind,nonce,stage.timeoutMs,new Owner());
    }

    private void log(String event){
        String name=stage==Stage.ROOT_WORKER?"root.shell":stage==Stage.INDEPENDENT?"direct":"compat";
        host.log("bind."+name+" "+event+" ms="+(SystemClock.elapsedRealtime()-start));
    }

    private boolean active(){return !closed.get() && !failed.get();}

    private int validate(boolean peerCall){
        if(!active())return 0;
        int grant=access.validate(peerCall);
        if(grant==0)fail(access.failure());
        return active()?grant:0;
    }

    /** Local Delta two-way lease. A missing/expired invitation cannot publish an endpoint. */
    private final class Owner extends Binder implements BootstrapOwner {
        private final AtomicBoolean claimed=new AtomicBoolean();
        private volatile int pid;

        @Override public IBinder claim(int caller,int processId,String token){
            if(caller!=access.workerUid() || processId<=0 || !nonce.equals(token) || !active()
                    || !claimed.compareAndSet(false,true))return null;
            pid=processId;
            return this;
        }

        @Override protected boolean onTransact(int code,Parcel data,Parcel reply,int flags)throws RemoteException{
            if(reply==null || Binder.getCallingUid()!=access.workerUid() || Binder.getCallingPid()!=pid || pid<=0)
                throw new SecurityException();
            data.enforceInterface(ownerDescriptor(host.app.getPackageName()));
            if(code==HEALTH){
                reply.writeNoException();
                reply.writeInt(active()?1:0);
                return true;
            }
            if(code!=REGISTER && code!=VALID)return false;
            long identity=Binder.clearCallingIdentity();
            try{
                int grant=validate(true);
                if(code==REGISTER && grant!=0){
                    IBinder remote=data.readStrongBinder();
                    if(remote==null || remote instanceof Binder || !host.descriptor.equals(remote.getInterfaceDescriptor())
                            || !registered.compareAndSet(false,true))throw new SecurityException();
                    peer=remote;
                    if(!active() || !backend.attach(remote)){
                        grant=0;
                        fail("控制服务回传已过期");
                    }else log("Maa registered");
                }
                reply.writeNoException();
                reply.writeInt(active()?grant:0);
                return true;
            }finally{Binder.restoreCallingIdentity(identity);}
        }
    }

    @Override public void connect(Events<IBinder> listener){
        events=listener;
        backend.connect(this);
        new Thread(this::launch,"maa-worker-launch").start();
    }

    @Override public void onConnected(RemoteBackend ignored,IBinder service){
        if(!active() || service!=peer)return;
        // Never block the owner loop. A late probe cannot publish a retired service.
        try{
            if(validate(false)==0)return;
            host.probe(service);
            if(validate(false)==0)return;
            log("confirmed");
            host.ui.post(()->{
                if(!active() || service!=peer)return;
                if(stage!=Stage.ROOT_WORKER)
                    backend.watchAccess(3000,()->access.validate(false)!=0,()->fail(access.failure()));
                events.connected(service);
            });
        }catch(Exception | LinkageError unavailable){fail("控制服务双向校验失败");}
    }
    @Override public void onDisconnected(RemoteBackend ignored){fail("控制服务进程已退出");}
    @Override public void onError(RemoteBackend ignored,Throwable failure){
        if(failure instanceof ProcessExitedException){
            fail("控制进程在握手前已退出 · "+failure.getMessage());
        }else if(failure instanceof kotlinx.coroutines.TimeoutCancellationException){
            fail(stage.timeoutReason);
        }else{
            log("connect "+failure.getClass().getSimpleName());
            fail("控制服务未完成连接");
        }
    }

    private String launcher(boolean detach){
        return RootBootstrap.launcher(host.app.getApplicationInfo().nativeLibraryDir,
                host.app.getPackageCodePath(),host.workerClass,detach);
    }

    private void launch(){
        try{
            if(!active())return;
            Shell verified=session;
            session=null;
            int uid=access.authorizeLaunch(verified);
            if(!active())return;
            log("start server="+uid+" worker="+access.workerUid());
            if(stage==Stage.ROOT_WORKER){
                int status=SuSpawner.spawn(verified,RootBootstrap.job(launcher(true),nonce));
                log("launcher exit="+status);
                if(status!=0 && !registered.get())fail("Shell 工作进程启动失败 · "+status);
                return;
            }
            String path=host.app.getPackageCodePath();
            String command="exec /system/bin/env CLASSPATH='"+path.replace("'","'\\''")+
                    "' /system/bin/app_process /system/bin --nice-name=delta_compat "+host.workerClass;
            if(stage==Stage.RISH)runRish(command);
            else spawn(uid==0?"exec "+launcher(false):command);
        }catch(Exception | LinkageError failure){
            log("launcher "+failure.getClass().getSimpleName());
            if(stage==Stage.ROOT_WORKER && registered.get())return;
            fail(stage==Stage.RISH?"无法启动兼容通道":stage==Stage.ROOT_WORKER?
                    "Shell 工作进程未启动":"独立进程启动不可用");
        }
    }

    private void spawn(String command)throws Exception{
        if(!active() || !ShizukuManager.granted(source))throw new SecurityException();
        IRemoteProcess created=ShizukuSpawner.spawn(source,command);
        child.set(created);
        if(!active()){abortLaunch();return;}
        backend.observe(ShizukuSpawner.handle(created));
        try(OutputStream out=new ParcelFileDescriptor.AutoCloseOutputStream(created.getOutputStream())){
            if(active())out.write((nonce+"\n").getBytes(StandardCharsets.US_ASCII));
        }
    }

    private void runRish(String command)throws Exception{
        File dex=null;
        source.linkToDeath(stopped,0);
        try{
            dex=File.createTempFile("control-",".dex",host.app.getCodeCacheDir());
            host.loadRish(dex);
            ProcessBuilder builder=new ProcessBuilder("/system/bin/app_process","-Djava.class.path="+dex.getAbsolutePath(),
                    "/system/bin","--nice-name=delta_compat_client","rikka.shizuku.shell.ShizukuShellLoader","-c",command);
            builder.environment().put("RISH_APPLICATION_ID",host.app.getPackageName());
            builder.redirectErrorStream(true);
            if(validate(false)==0)return;
            java.lang.Process client=builder.start();
            rish=client;
            if(!active())return;
            try(OutputStream out=client.getOutputStream()){out.write((nonce+"\n").getBytes(StandardCharsets.US_ASCII));}
            try(InputStream pipe=client.getInputStream()){
                byte[] buffer=new byte[2048];while(pipe.read(buffer)!=-1){}
            }
            log("exit="+client.waitFor());
            fail(registered.get()?"兼容服务已退出":"兼容进程未完成连接");
        }finally{
            try{source.unlinkToDeath(stopped,0);}catch(RuntimeException ignored){}
            terminateRish();
            if(dex!=null && dex.exists() && !dex.delete())log("cache.cleanup.failed");
        }
    }

    private void fail(String reason){
        if(closed.get() || !failed.compareAndSet(false,true))return;
        log("failed "+reason);
        host.ui.post(()->events.error(reason));
    }

    private void abortLaunch(){
        IRemoteProcess process=child.getAndSet(null);
        if(process!=null)new Thread(()->{
            try{process.destroy();}catch(Exception | LinkageError ignored){}
        },"maa-abort-launch").start();
    }
    private void terminateRish(){
        java.lang.Process client=rish;
        if(client!=null && client.isAlive())client.destroyForcibly();
    }
    @Override public void disconnect(){
        if(!closed.compareAndSet(false,true))return;
        access.close();
        IBinder service=peer;
        backend.disconnect(service);
        log("release");
        if(service==null){abortLaunch();terminateRish();return;}
        // After handshake the worker owns graceful shutdown, independent of Shizuku.
        child.set(null);
        new Thread(()->{
            Parcel data=Parcel.obtain(),reply=Parcel.obtain();
            try{service.transact(STOP,data,reply,0);}catch(Exception ignored){}
            finally{data.recycle();reply.recycle();}
        },"maa-service-stop").start();
        if(stage==Stage.RISH)host.ui.postDelayed(this::terminateRish,1500);
    }
}
