// Adapted 2026-12-21 for Delta Assistant (AGPL-3.0). MaaFwApp v0.3.0 @ 66ba63ed
// app/src/main/java/com/aliothmoon/maafw/privileged/RemoteServiceManager.kt
// One manager per controller, catalog or cold wake. UI-serialized callbacks, bounded bootstrap-only fallbacks.
package com.aliothmoon.maafw.privileged;

import java.util.function.BooleanSupplier;

/**
 * One request may own several successive bootstrap attempts but only one published Binder.
 * All events run on the owner loop. IPCs and service teardown run outside that loop.
 * The attempt object, not a process name or selected backend, identifies a callback.
 */
public final class RemoteServiceManager<B> {
    public enum ServiceState { DISCONNECTED, CONNECTING, CONNECTED, DIED, ERROR }

    public enum Stage {
        ROOT_REQUEST(32000, "等待 Root 授权超时，请检查授权后重试。"),
        ROOT_WORKER(8000, "Root 控制服务握手超时"),
        ROOT_SERVICE(15000, "已获 Root 授权，原控制服务连接超时。"),
        INDEPENDENT(8000, "独立控制服务握手超时"),
        CHECK_STANDARD(3500, "核验 Shizuku 授权超时"),
        STANDARD(15000, "连接超时"),
        CHECK_RETRY(3500, "重新核验 Shizuku 授权超时"),
        RETRY(15000, "连接超时"),
        RISH(15000, "Shizuku 兼容连接超时，请检查服务及授权。");

        public final long timeoutMs;
        final String timeoutReason;
        Stage(long timeoutMs,String reason){this.timeoutMs=timeoutMs;this.timeoutReason=reason;}
    }

    public interface Events<B> {
        boolean current();
        void authorized(B authority);
        void connected(B service);
        void disconnected(String reason);
        void error(String reason);
    }

    public interface Connector<B> {
        void connect(Events<B> events);
        void disconnect();
    }

    public interface Host<B> {
        B currentAuthority();
        boolean alive(B binder);
        boolean schedule(Runnable deadline,long delayMs);
        void cancel(Runnable deadline);
        Connector<B> create(Stage stage,B authority);
        void releaseGrant();
        void progress(Stage stage,String reason);
        void ready(B service);
        void lost(String reason);
    }

    private final Host<B> host;
    private final BooleanSupplier needed;
    private final boolean root, allowRetry;
    private ServiceState state=ServiceState.DISCONNECTED;
    private Attempt active;
    private B firstTimeout;
    private boolean used;

    public RemoteServiceManager(Host<B> host,boolean root,boolean allowRetry,BooleanSupplier needed){
        this.host=host;
        this.root=root;
        this.allowRetry=allowRetry;
        this.needed=needed;
    }

    public ServiceState state(){return state;}

    public void bind(){
        if(used)return;
        used=true;
        state=ServiceState.CONNECTING;
        enter(root?Stage.ROOT_REQUEST:Stage.INDEPENDENT,root?null:host.currentAuthority(),"");
    }

    public void unbind(){
        used=true;
        // A late unbind must not swallow a death already delivered to the owner.
        if(state!=ServiceState.DIED && state!=ServiceState.ERROR)state=ServiceState.DISCONNECTED;
        retire();
        host.releaseGrant();
    }

    private void enter(Stage stage,B authority,String reason){
        retire();
        if(state!=ServiceState.CONNECTING)return;
        if(!needed.getAsBoolean()){finish("控制连接已过期");return;}
        Attempt attempt=new Attempt(stage,authority);
        active=attempt;
        host.progress(stage,reason);
        if(!attempt.current())return;
        if(!host.schedule(attempt.deadline,stage.timeoutMs)){finish("控制连接已取消");return;}
        try{
            attempt.connector=host.create(stage,authority);
            attempt.connector.connect(attempt);
        }catch(RuntimeException | LinkageError failure){
            if(attempt.current())attempt.error("控制服务连接器不可用");
        }
    }

    private void retire(){
        Attempt previous=active;
        active=null; // Reject reentrant callbacks before closing the backend.
        if(previous==null)return;
        host.cancel(previous.deadline);
        if(previous.connector!=null)previous.connector.disconnect();
    }

    private void finish(String reason){
        state=state==ServiceState.CONNECTED?ServiceState.DIED:ServiceState.ERROR;
        retire();
        host.releaseGrant();
        host.lost(reason);
    }

    private final class Attempt implements Events<B> {
        final Stage stage;
        final B authority;
        final Runnable deadline;
        Connector<B> connector;
        Attempt(Stage stage,B authority){
            this.stage=stage;
            this.authority=authority;
            this.deadline=()->{
                if(current() && state==ServiceState.CONNECTING)failed(stage.timeoutReason,true,true);
            };
        }
        @Override public boolean current(){return active==this;}

        @Override public void authorized(B server){
            if(!current() || state!=ServiceState.CONNECTING)return;
            if(stage==Stage.ROOT_REQUEST){enter(Stage.ROOT_WORKER,null,"");return;}
            if(stage!=Stage.CHECK_STANDARD && stage!=Stage.CHECK_RETRY)return;
            if(server==null || server!=host.currentAuthority() || !host.alive(server)){
                finish("Shizuku 服务或授权已失效");
                return;
            }
            enter(stage==Stage.CHECK_STANDARD?Stage.STANDARD:Stage.RETRY,server,"");
        }

        @Override public void connected(B service){
            if(!current() || state!=ServiceState.CONNECTING)return;
            if(stage==Stage.ROOT_REQUEST || stage==Stage.CHECK_STANDARD || stage==Stage.CHECK_RETRY)return;
            if(!needed.getAsBoolean()){finish("控制连接已过期");return;}
            if(service==null || !host.alive(service)){failed("未返回有效连接",false,true);return;}
            if((stage==Stage.STANDARD || stage==Stage.RETRY || stage==Stage.RISH)
                    && authority!=host.currentAuthority()){
                failed("Shizuku 服务已切换",false,true);
                return;
            }
            host.cancel(deadline);
            state=ServiceState.CONNECTED;
            host.releaseGrant();
            host.ready(service);
        }

        @Override public void disconnected(String reason){failed(reason,false,true);}
        @Override public void error(String reason){failed(reason,false,false);}

        private void failed(String reason,boolean timeout,boolean retryable){
            if(!current())return;
            // The service may already have received input. A death is terminal even
            // if the SDK later sends another onServiceConnected for this attempt.
            if(state==ServiceState.CONNECTED || !needed.getAsBoolean()){finish(reason);return;}
            switch(stage){
                case ROOT_WORKER:
                    enter(Stage.ROOT_SERVICE,null,reason);
                    return;
                case INDEPENDENT:
                    enter(Stage.CHECK_STANDARD,null,reason);
                    return;
                case STANDARD:
                    if(allowRetry && retryable){
                        if(timeout && authority==host.currentAuthority())firstTimeout=authority;
                        enter(Stage.CHECK_RETRY,null,reason);
                        return;
                    }
                    break;
                case RETRY:
                    if(timeout && firstTimeout!=null && firstTimeout==authority
                            && firstTimeout==host.currentAuthority()){
                        enter(Stage.RISH,firstTimeout,reason);
                        return;
                    }
                    reason="Shizuku 服务重试后仍"+reason+"，请重启 Shizuku 并重新加载。";
                    break;
                default: break;
            }
            finish(reason);
        }
    }
}
