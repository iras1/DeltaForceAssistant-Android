// Adapted 2026-12-21 for Delta Assistant (AGPL-3.0). MaaFwApp v0.3.0 @ 66ba63ed
// app/src/main/java/com/aliothmoon/maafw/privileged/RemoteAccessCoordinator.kt
// One authorization owner per worker. Keep the local 5cf4d30f IndependentProcess/ServerLease grant and expiry rules.
package com.aliothmoon.maafw.privileged;

import android.os.IBinder;
import android.os.SystemClock;
import com.aliothmoon.maafw.domain.RemoteBackend;
import com.topjohnwu.superuser.Shell;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import static com.aliothmoon.maafw.privileged.ShizukuManager.SERVER;

/**
 * A saved preference is not authorization. The initial process identity is fixed
 * by a live grant. Revalidate each RPC, including after a Shizuku restart.
 */
final class RemoteAccessCoordinator {
    private final RemoteBackend backend;
    private final IBinder source;
    private final boolean independent;
    private final AtomicBoolean closed=new AtomicBoolean();
    private final ExecutorService checks=Executors.newSingleThreadExecutor(r->new Thread(r,"maa-check-access"));
    private final AtomicLong peerGeneration=new AtomicLong();
    private volatile ServerLease<IBinder> lease;
    private volatile int workerUid=-1;
    private volatile ServerLease.Result denied;

    RemoteAccessCoordinator(RemoteBackend backend,IBinder source,boolean independent){
        this.backend=backend;
        this.source=source;
        this.independent=independent;
    }

    int authorizeLaunch(Shell session)throws Exception{
        if(closed.get())throw new SecurityException();
        if(backend==RemoteBackend.ROOT){
            if(session==null || !session.isRoot() || !session.isAlive())throw new SecurityException();
            workerUid=RootBootstrap.SHELL_UID;
            return 0;
        }
        if(!ShizukuManager.granted(source))throw new SecurityException();
        int uid=SERVER.uid(source);
        if(uid!=0 && uid!=RootBootstrap.SHELL_UID)throw new SecurityException();
        if(independent)lease=new ServerLease<>(SERVER,uid,SystemClock::elapsedRealtime);
        if(source!=SERVER.current() || closed.get())throw new SecurityException();
        workerUid=RootBootstrap.workerUid(uid,independent);
        return uid;
    }

    int workerUid(){return workerUid;}

    /** 0 denied, 1 continuous grant, 2 restored during or since the preceding guarded RPC. */
    int validate(boolean peerCall){
        if(closed.get() || workerUid<0)return 0;
        if(backend==RemoteBackend.ROOT)return workerUid==RootBootstrap.SHELL_UID?1:0;
        ServerLease<IBinder> current=lease;
        long before=current==null?0:current.generation();
        Future<ServerLease.Result> check=null;
        try{
            check=checks.submit(()->{
                if(!independent)return ShizukuManager.granted(source)?ServerLease.Result.ALLOW:ServerLease.Result.REVOKED;
                if(current==null)return ServerLease.Result.CLOSED;
                while(!closed.get()){
                    ServerLease.Result result=current.check();
                    if(result!=ServerLease.Result.WAIT)return result;
                    // Authorization only. Never queue a service call or replay input on this executor.
                    Thread.sleep(80);
                }
                return ServerLease.Result.CLOSED;
            });
            ServerLease.Result result=check.get(ServerLease.GRACE_MS+500,TimeUnit.MILLISECONDS);
            if(result!=ServerLease.Result.ALLOW || closed.get()){denied=result;return 0;}
            if(peerCall && current!=null){
                long next=current.generation();
                long previous=peerGeneration.getAndAccumulate(next,Math::max);
                if(before!=next || previous!=next)return 2;
            }
            return 1;
        }catch(InterruptedException interrupted){
            Thread.currentThread().interrupt();
        }catch(ExecutionException | TimeoutException | RuntimeException unavailable){
            denied=ServerLease.Result.EXPIRED;
            if(current!=null)current.close();
        }finally{
            if(check!=null && !check.isDone())check.cancel(true);
        }
        return 0;
    }

    String failure(){
        if(backend==RemoteBackend.ROOT)return "Root 控制连接已失效";
        if(denied==ServerLease.Result.REVOKED)return "Shizuku 授权已撤回";
        if(denied==ServerLease.Result.CHANGED)return "Shizuku 运行身份已切换";
        if(denied==ServerLease.Result.EXPIRED)return "等待 Shizuku 恢复超时";
        return "Shizuku 服务或授权已失效";
    }

    void close(){
        if(!closed.compareAndSet(false,true))return;
        ServerLease<IBinder> current=lease;
        if(current!=null)current.close();
        checks.shutdownNow();
    }
}
