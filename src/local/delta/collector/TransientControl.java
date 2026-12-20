package local.delta.collector;

import android.content.ComponentName;
import android.content.Context;
import android.content.ServiceConnection;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.BooleanSupplier;
import rikka.shizuku.Shizuku;

/** Short-lived requests (catalog and cold wake) must never commandeer the game session. */
final class TransientControl implements ServiceConnection,CompatLink.Listener {
    private final Context app;
    private final Handler ui=new Handler(Looper.getMainLooper());
    private final String purpose;
    private final BooleanSupplier needed;
    private final CompatLink.Listener listener;
    private CompatLink direct;
    private Shizuku.UserServiceArgs args;
    private boolean closed,delivered;

    TransientControl(Context context,String purpose,BooleanSupplier needed,CompatLink.Listener listener){
        this.app=context.getApplicationContext();
        this.purpose=purpose;
        this.needed=needed;
        this.listener=listener;
    }
    void start(){
        direct=CompatLink.independent(app,this);
        direct.start();
    }
    @Override public void ready(IBinder binder){
        if(closed || delivered)return;
        if(!needed.getAsBoolean() || binder==null || !binder.isBinderAlive()){
            fail("控制连接已过期");return;
        }
        delivered=true;
        listener.ready(binder);
    }
    @Override public void lost(String reason){
        if(closed || args!=null)return;
        if(delivered || !needed.getAsBoolean() || !direct.canFallback()){
            fail(reason);return;
        }
        try{
            args=new Shizuku.UserServiceArgs(new ComponentName(app,ScreenService.class))
                    .daemon(false).processNameSuffix(purpose)
                    .version(ThreadLocalRandom.current().nextInt(1,Integer.MAX_VALUE))
                    .tag(purpose+"-"+UUID.randomUUID());
            Diagnostics.event("bind."+purpose+".standard");
            Shizuku.bindUserService(args,this);
        }catch(RuntimeException unavailable){fail("标准连接不可用");}
    }
    @Override public void onServiceConnected(ComponentName name,IBinder binder){
        ui.post(()->ready(binder));
    }
    @Override public void onServiceDisconnected(ComponentName name){
        ui.post(()->fail("控制进程断开"));
    }
    private void fail(String reason){
        if(closed)return;
        close();
        listener.lost(reason);
    }
    void close(){
        if(closed)return;
        closed=true;
        if(direct!=null)direct.close();
        if(args!=null){
            try{Shizuku.unbindUserService(args,this,true);}catch(RuntimeException ignored){}
            try{Shizuku.unbindUserService(args,this,false);}catch(RuntimeException ignored){}
        }
    }
}
