package local.delta.collector;

import android.app.Notification;
import android.content.*;
import android.os.*;
import com.aliothmoon.maafw.schedule.ScheduleExecutionService;
import com.aliothmoon.maafw.schedule.ScheduleReceiver;
import java.util.Arrays;
import rikka.shizuku.Shizuku;

/**
 * Cold alarm adapter. Main remains the sole claimant of a round. The Maa service owns foreground
 * promotion, handoff deadlines, cancellation and CPU locks. No game operations or permission requests.
 */
public final class PatrolHandoff extends ScheduleExecutionService<PatrolAlarmReceiver.Pass> {
    private SharedPreferences prefs;
    private TransientControl link;
    private boolean started;

    static boolean dispatch(Context context,PatrolAlarmReceiver.Pass pass){
        if(PatrolWake.isReady(context) || context.getSharedPreferences("Main",0).getBoolean("useRoot",false))return false;
        try{return ScheduleReceiver.dispatch(context,PatrolHandoff.class,pass.token);}
        catch(RuntimeException denied){
            Diagnostics.event("patrol.handoff.denied "+denied.getClass().getSimpleName());
            return false;
        }
    }

    static boolean owns(PatrolAlarmReceiver.Pass p){return p!=null && ownsToken(p.token);}
    static void cancelPending(){cancelExecution();}

    @Override protected void event(String message){Diagnostics.event(message);}
    @Override protected Notification notification(){
        return PatrolService.notification(this,"patrol","循环巡检")
                .setContentTitle("特勤处助手").setContentText("定时任务已到时，正在检查控制服务").build();
    }
    @Override protected PatrolAlarmReceiver.Pass resolve(String token){
        if(!PatrolAlarmReceiver.matches(this,token))return null;
        PatrolAlarmReceiver.Pass due=PatrolAlarmReceiver.pending(this);
        return due!=null && token.equals(due.token) && due.due()?due:null;
    }
    @Override protected boolean deliverWarm(PatrolAlarmReceiver.Pass ticket){
        return Main.deliverPatrolAlarm(ticket);
    }
    @Override protected void begin(PatrolAlarmReceiver.Pass ticket){
        prefs=getSharedPreferences("Main",0);
        started=false;
        connect(ticket,SystemClock.elapsedRealtime()+4000);
    }

    private boolean eligible(PatrolAlarmReceiver.Pass ticket){
        return isCurrent(ticket) && !prefs.getBoolean("useRoot",false)
                && prefs.getBoolean(GuidePolicy.COMPLETE,false)
                && !ticket.exclusions(this).blockedNow() && ticket.due()
                && PatrolAlarmReceiver.current(this,ticket);
    }

    private void connect(PatrolAlarmReceiver.Pass ticket,long until){
        try{connectIfReady(ticket,until);}
        catch(RuntimeException | LinkageError unavailable){finish(ticket,"unavailable");}
    }

    private void connectIfReady(PatrolAlarmReceiver.Pass ticket,long until){
        if(!eligible(ticket) || PatrolWake.isReady(this)){finish(ticket,"ready");return;}
        IBinder server=Shizuku.getBinder();
        if(server==null || !server.isBinderAlive()){
            if(SystemClock.elapsedRealtime()<until)ui.postDelayed(()->connect(ticket,until),150);
            else finish(ticket,"offline");
            return;
        }
        link=new TransientControl(this,"patrol",()->eligible(ticket),new CompatLink.Listener(){
            public void ready(IBinder binder){
                if(!isCurrent(ticket) || started)return;
                started=true;
                if(!eligible(ticket)){finish(ticket,"expired");return;}
                new Thread(()->wake(ticket,IScreen.Stub.asInterface(binder)),"patrol-handoff").start();
            }
            public void lost(String reason){finish(ticket,"disconnected");}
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
            ui.post(()->waitForScreen(ticket,SystemClock.elapsedRealtime()+1500,attempted));
        }
    }

    private void waitForScreen(PatrolAlarmReceiver.Pass ticket,long limit,boolean attempted){
        boolean ready=PatrolWake.isReady(this);
        if(attempted && ready)WakeSecret.outcome(prefs,true);
        if(!eligible(ticket) || ready){finish(ticket,"wake");return;}
        if(SystemClock.elapsedRealtime()>=limit){
            if(attempted)WakeSecret.outcome(prefs,false);
            finish(ticket,"locked");
        }else ui.postDelayed(()->waitForScreen(ticket,limit,attempted),150);
    }

    @Override protected void release(PatrolAlarmReceiver.Pass ticket){
        TransientControl previous=link;
        link=null;
        if(previous!=null)previous.close();
    }

    @Override protected void completed(PatrolAlarmReceiver.Pass ticket){
        PatrolAlarmReceiver.Pass current=resolve(ticket.token);
        if(current==null || deliverWarm(current))return;
        if(PatrolAlarmReceiver.deferExcluded(this,current))return;
        PatrolWake.notifyDue(this,current);
        PatrolWake.openDue(this,current);
    }
}
