// Adapted 2026-12-21 for Delta Assistant (AGPL-3.0). MaaFwApp v0.3.0 @ 66ba63ed
// app/src/main/java/com/aliothmoon/maafw/privileged/RemoteServiceManager.kt
// Android binding adapters for the local IScreen, libsu and rish fallbacks. A shell grant is transferred at most once.
package com.aliothmoon.maafw.privileged;

import android.content.*;
import android.os.*;
import com.topjohnwu.superuser.Shell;
import com.topjohnwu.superuser.ipc.RootService;
import rikka.shizuku.Shizuku;
import java.io.File;
import java.io.IOException;
import java.util.UUID;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.BooleanSupplier;
import static com.aliothmoon.maafw.privileged.RemoteServiceManager.*;

/** Each owner uses its own connection, pending grant and timers. Never rebind another owner's worker. */
public abstract class RemoteServiceHost implements Host<IBinder> {
    final Context app;
    final Handler ui=new Handler(Looper.getMainLooper());
    final String workerClass,descriptor;
    private final String purpose;
    private final Class<?> serviceClass,rootClass;
    private final RemoteServiceManager<IBinder> manager;
    private RootBootstrap<Shell> grant;

    protected RemoteServiceHost(Context context,String purpose,boolean root,boolean retry,BooleanSupplier needed,
                                Class<?> worker,Class<?> serviceClass,Class<?> rootClass,Class<?> api){
        this.app=context.getApplicationContext();
        this.purpose=purpose;
        this.workerClass=worker.getName();
        this.descriptor=api.getName();
        this.serviceClass=serviceClass;
        this.rootClass=rootClass;
        manager=new RemoteServiceManager<>(this,root,retry,needed);
    }

    protected abstract void probe(IBinder binder)throws Exception;
    protected abstract void loadRish(File file)throws Exception;
    protected abstract void log(String message);

    public final void start(){manager.bind();}
    public final void close(){
        if(Looper.myLooper()==ui.getLooper())manager.unbind();
        else ui.post(manager::unbind);
    }
    @Override public final IBinder currentAuthority(){return Shizuku.getBinder();}
    @Override public final boolean alive(IBinder b){return b.isBinderAlive();}
    @Override public final boolean schedule(Runnable deadline,long ms){return ui.postDelayed(deadline,ms);}
    @Override public final void cancel(Runnable deadline){ui.removeCallbacks(deadline);}
    @Override public final void releaseGrant(){
        if(grant!=null)closeShell(grant.take());
    }

    @Override public final Connector<IBinder> create(Stage stage,IBinder authority){
        switch(stage){
            case ROOT_REQUEST: return new RootRequest();
            case ROOT_SERVICE: return new StandardService(true,null);
            case CHECK_STANDARD:
            case CHECK_RETRY: return new CheckGrant();
            case STANDARD:
            case RETRY: return new StandardService(false,authority);
            case ROOT_WORKER: return new WorkerConnector(this,stage,null,grant.borrow());
            case RISH:
            case INDEPENDENT: return new WorkerConnector(this,stage,authority,null);
            default: throw new AssertionError(stage);
        }
    }

    private void closeShell(Shell shell){
        if(shell==null)return;
        Runnable close=()->{
            try{shell.close();}catch(IOException ignored){log("root.close.failed");}
        };
        try{Shell.EXECUTOR.execute(close);}
        catch(RejectedExecutionException rejected){new Thread(close,"maa-session-close").start();}
    }

    private final class RootRequest implements Connector<IBinder> {
        private volatile boolean cancelled;
        @Override public void connect(Events<IBinder> events){
            Shell.EXECUTOR.execute(()->{
                if(cancelled)return;
                Shell candidate=null;
                try{
                    candidate=Shell.Builder.create().setContext(app).setTimeout(24).build("su");
                    if(!candidate.isRoot() || !candidate.isAlive())throw new IOException();
                    Shell verified=candidate;
                    if(!ui.post(()->{
                        if(!events.current()){closeShell(verified);return;}
                        grant=new RootBootstrap<>(verified);
                        events.authorized(null);
                    }))closeShell(verified);
                }catch(Exception | LinkageError failure){
                    closeShell(candidate);
                    log("root.request "+failure.getClass().getSimpleName());
                    ui.post(()->events.error("未获得 Root，请在超级用户管理器中允许特勤处助手。"));
                }
            });
        }
        @Override public void disconnect(){cancelled=true;}
    }

    private final class CheckGrant implements Connector<IBinder> {
        private volatile boolean cancelled;
        @Override public void connect(Events<IBinder> events){
            // A hung permission IPC cannot pin the main loop or resurrect a retired attempt.
            new Thread(()->{
                if(cancelled)return;
                IBinder server=currentAuthority();
                boolean allowed=ShizukuManager.granted(server);
                ui.post(()->{
                    if(allowed)events.authorized(server);
                    else events.error(server==null?"Shizuku 已停止，请重新启动。":"请在 Shizuku 中重新授权特勤处助手。");
                });
            },"maa-verify-fallback").start();
        }
        @Override public void disconnect(){cancelled=true;}
    }

    private final class StandardService implements Connector<IBinder>,ServiceConnection {
        private final boolean root;
        private final IBinder authority;
        private final Shizuku.UserServiceArgs args;
        private Events<IBinder> events;
        private volatile boolean closed,bindReturned;
        private final java.util.concurrent.atomic.AtomicBoolean unbound=new java.util.concurrent.atomic.AtomicBoolean();
        private IBinder peer;
        private final IBinder.DeathRecipient death=()->ui.post(()->events.disconnected("控制服务已断开，可重新加载。"));

        StandardService(boolean root,IBinder authority){
            this.root=root;
            this.authority=authority;
            // Both tag and version are unique. Some SDK providers reuse the previous
            // callback even after remove=true when only the tag has changed.
            args=root?null:new Shizuku.UserServiceArgs(new ComponentName(app,serviceClass))
                    .daemon(false).processNameSuffix(purpose)
                    .version(ThreadLocalRandom.current().nextInt(1,Integer.MAX_VALUE))
                    .tag(purpose+"-"+UUID.randomUUID());
        }

        @Override public void connect(Events<IBinder> listener){
            events=listener;
            if(root){bindRoot();return;}
            new Thread(()->{
                if(closed)return;
                try{
                    if(authority!=currentAuthority())throw new SecurityException();
                    Shizuku.bindUserService(args,this);
                }catch(RuntimeException | LinkageError unavailable){
                    ui.post(()->events.error("Shizuku 服务启动失败"));
                }finally{
                    bindReturned=true;
                    if(closed)unbindShizuku();
                }
            },"maa-bind-standard").start();
        }

        private void bindRoot(){
            Shell shell=grant.take();
            try{
                if(shell==null || !shell.isRoot() || !shell.isAlive()){
                    closeShell(shell);
                    events.error("Root 会话已结束，请重新授权。");
                    return;
                }
                Shell.Task task=RootService.bindOrTask(new Intent(app,rootClass),app.getMainExecutor(),this);
                Shell.EXECUTOR.execute(()->{
                    try(Shell session=shell){
                        if(!closed && task!=null){
                            session.execTask(task);
                            session.newJob().add("true").exec();
                        }
                    }catch(Exception | LinkageError failure){
                        ui.post(()->{if(peer==null)events.error("Root 服务启动失败。");});
                    }
                });
            }catch(RuntimeException | LinkageError failure){
                closeShell(shell);
                events.error("Root 服务初始化失败。");
            }
        }

        @Override public void onServiceConnected(ComponentName name,IBinder service){
            ui.post(()->{
                if(!events.current() || closed){
                    if(root)unbindRoot();
                    else new Thread(this::unbindShizuku,"maa-unbind-late").start();
                    return;
                }
                if(peer!=null)return;
                if(service==null || !service.isBinderAlive()){events.connected(null);return;}
                try{service.linkToDeath(death,0);}
                catch(RemoteException dead){events.disconnected("服务返回时已断开");return;}
                peer=service;
                events.connected(service);
            });
        }
        @Override public void onServiceDisconnected(ComponentName name){
            ui.post(()->events.disconnected("控制服务已断开，可重新加载。"));
        }
        @Override public void disconnect(){
            closed=true;
            if(peer!=null)try{peer.unlinkToDeath(death,0);}catch(RuntimeException ignored){}
            if(root)unbindRoot();
            else if(bindReturned || peer!=null)new Thread(this::unbindShizuku,"maa-unbind-standard").start();
        }
        private void unbindRoot(){
            try{RootService.unbind(this);}catch(RuntimeException ignored){}
        }
        private void unbindShizuku(){
            if(!unbound.compareAndSet(false,true))return;
            // remove=true stops the remote. remove=false clears the SDK's local callback set.
            try{Shizuku.unbindUserService(args,this,true);}catch(RuntimeException ignored){}
            try{Shizuku.unbindUserService(args,this,false);}catch(RuntimeException ignored){}
        }
    }
}
