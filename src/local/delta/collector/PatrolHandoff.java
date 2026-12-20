package local.delta.collector;

import android.app.*;
import android.content.*;
import android.os.*;
import java.util.Arrays;
import rikka.shizuku.Shizuku;

/**
 * Cold alarm bootstrap. A locked phone may refuse to create Main altogether.
 * Only this short-lived service owns the wake step; Main remains the sole
 * claimant of a round. No game operations or new permission requests here.
 */
public final class PatrolHandoff extends Service {
    private static final String EXTRA="pendingPass";
    private static PatrolHandoff active; // main thread only
    private final Handler ui=new Handler(Looper.getMainLooper());
    private final Runnable deadline=()->finish("timeout");
    private PowerManager.WakeLock lock;
    private SharedPreferences prefs;
    private volatile PatrolAlarmReceiver.Pass pass;
    private TransientControl link;
    private volatile boolean stopped;
    private boolean started;
    private long until;

    static boolean dispatch(Context context,PatrolAlarmReceiver.Pass pass){
        if(PatrolWake.isReady(context) || context.getSharedPreferences("Main",0).getBoolean("useRoot",false))return false;
        try{
            return context.startForegroundService(new Intent(context,PatrolHandoff.class)
                    .putExtra(EXTRA,pass.token))!=null;
        }catch(RuntimeException denied){
            Diagnostics.event("patrol.handoff.denied "+denied.getClass().getSimpleName());
            return false;
        }
    }

    static boolean owns(PatrolAlarmReceiver.Pass p){
        return active!=null && p!=null && active.pass.token.equals(p.token);
    }
    static void cancelPending(){
        if(active!=null)active.finish("cancel");
    }

    @Override public IBinder onBind(Intent intent){return null;}
    @Override public int onStartCommand(Intent intent,int flags,int id){
        boolean foreground=false;
        try{
            startForeground(38,PatrolService.notification(this,"patrol","循环巡检")
                    .setContentTitle("特勤处助手").setContentText("定时任务已到时，正在检查控制服务").build());
            foreground=true;
        }catch(RuntimeException denied){Diagnostics.event("patrol.handoff.foreground.denied");}
        PatrolAlarmReceiver.Pass due=PatrolAlarmReceiver.pending(this);
        if(due==null || intent==null || !due.token.equals(intent.getStringExtra(EXTRA)) || !due.due()){
            if(active==null)stopSelf(id);
            return START_NOT_STICKY;
        }
        if(owns(due))return START_NOT_STICKY;
        if(active!=null)active.release();
        if(Main.deliverPatrolAlarm(due)){stopSelf(id);return START_NOT_STICKY;}
        prefs=getSharedPreferences("Main",0);
        pass=due;
        active=this;
        stopped=false;
        started=false;
        if(!foreground || !eligible() || PatrolWake.isReady(this)){
            finish("initial");
            return START_NOT_STICKY;
        }
        try{
            lock=getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"delta:handoff");
            lock.acquire(31000);
        }catch(RuntimeException denied){Diagnostics.event("patrol.handoff.lock.denied");}
        until=SystemClock.elapsedRealtime()+4000;
        ui.postDelayed(deadline,30000);
        connect();
        return START_NOT_STICKY;
    }

    private boolean eligible(){return eligible(pass);}
    private boolean eligible(PatrolAlarmReceiver.Pass ticket){
        return !stopped && ticket==pass && !prefs.getBoolean("useRoot",false)
                && prefs.getBoolean(GuidePolicy.COMPLETE,false)
                && !ticket.exclusions(this).blockedNow() && ticket.due()
                && PatrolAlarmReceiver.current(this,ticket);
    }

    private void connect(){
        if(!eligible() || PatrolWake.isReady(this)){finish("ready");return;}
        IBinder server=Shizuku.getBinder();
        if(server==null || !server.isBinderAlive()){
            if(SystemClock.elapsedRealtime()<until)ui.postDelayed(this::connect,150);
            else finish("offline");
            return;
        }
        final PatrolAlarmReceiver.Pass ticket=pass;
        link=new TransientControl(this,"patrol",()->eligible(ticket),new CompatLink.Listener(){
            public void ready(IBinder binder){
                if(stopped || ticket!=pass || started)return;
                started=true;
                if(!eligible()){finish("expired");return;}
                new Thread(()->wake(ticket,IScreen.Stub.asInterface(binder)),"patrol-handoff").start();
            }
            public void lost(String reason){
                if(ticket==pass)finish("disconnected");
            }
        });
        link.start();
    }

    private void wake(PatrolAlarmReceiver.Pass ticket,IScreen remote){
        byte[] value=null;
        boolean submitted=false;
        try{
            if(!eligible(ticket))return;
            boolean automatic=WakeSecret.automatic(prefs);
            remote.wakeForPatrol(!automatic && WakeSecret.enabled(prefs));
            if(!eligible(ticket) || PatrolWake.isReady(this) || !automatic)return;
            int method=WakeSecret.mode(prefs);
            if(!WakeSecret.automatic(prefs) || !PatrolAlarmReceiver.reserveUnlock(this,ticket))return;
            value=WakeSecret.read(prefs,method);
            if(!eligible(ticket) || method!=WakeSecret.mode(prefs)
                    || !WakeSecret.automatic(prefs) || PatrolWake.isReady(this))return;
            submitted=true;
            remote.submitUnlock(method,value);
        }catch(Exception | LinkageError error){
            Diagnostics.event("patrol.handoff.wake.failed "+error.getClass().getSimpleName());
        }finally{
            if(value!=null)Arrays.fill(value,(byte)0);
            boolean attempted=submitted;
            ui.post(()->{
                if(ticket!=pass || stopped)return;
                waitForScreen(SystemClock.elapsedRealtime()+1500,attempted);
            });
        }
    }

    private void waitForScreen(long limit,boolean attempted){
        if(!eligible() || PatrolWake.isReady(this)){finish("wake");return;}
        if(SystemClock.elapsedRealtime()>=limit){
            if(attempted)prefs.edit().putBoolean("patrolUnlock",false).apply();
            finish("locked");
        }else ui.postDelayed(()->waitForScreen(limit,attempted),150);
    }

    private void release(){
        stopped=true;
        if(active==this)active=null;
        ui.removeCallbacksAndMessages(null);
        if(link!=null){link.close();link=null;}
        if(lock!=null && lock.isHeld())lock.release();
        lock=null;
    }
    private void finish(String reason){
        if(stopped || active!=this)return;
        release();
        stopSelf();
        Diagnostics.event("patrol.handoff."+reason);
        if("cancel".equals(reason))return;
        PatrolAlarmReceiver.Pass current=PatrolAlarmReceiver.pending(this);
        if(current==null || !current.token.equals(pass.token) || !current.due())return;
        if(Main.deliverPatrolAlarm(current))return;
        if(PatrolAlarmReceiver.deferExcluded(this,current))return;
        PatrolWake.notifyDue(this,current);
        PatrolWake.openDue(this,current);
    }

    @Override public void onDestroy(){release();super.onDestroy();}
}
