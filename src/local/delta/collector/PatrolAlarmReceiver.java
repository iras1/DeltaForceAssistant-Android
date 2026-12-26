package local.delta.collector;

import com.aliothmoon.maafw.schedule.ScheduleAlarmManager;
import com.aliothmoon.maafw.schedule.ScheduleReceiver;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.SystemClock;
import android.provider.Settings;

/** The system alarm and the in-process timer both deliver the same pending pass. */
public final class PatrolAlarmReceiver extends ScheduleReceiver<PatrolAlarmReceiver.Pass> {
    private static final String ACTION = "local.delta.collector.PATROL_DUE";
    private static final String RECORD = "patrol_alarm";
    static final String INTERRUPTION="patrolInterruption";
    private static final String TOKEN = ScheduleAlarmManager.EXTRA_TOKEN;

    static final class Pass implements ScheduleReceiver.Ticket {
        final String token, entry;
        final long elapsed, wall;
        final boolean test, flowTest, wallTimer, deferred;

        Pass(String token, String entry, long elapsed, long wall, boolean test, boolean flowTest, boolean wallTimer, boolean deferred) {
            this.token = token;
            this.entry = entry;
            this.elapsed = elapsed;
            this.wall = wall;
            this.test = test;
            this.flowTest = flowTest;
            this.wallTimer = wallTimer;
            this.deferred = deferred;
        }

        DailyExclusions exclusions(Context context){
            if(test || flowTest)return DailyExclusions.OFF;
            return TaskPlan.autoSchedule(Profiles.current(context));
        }
        @Override public String token() { return token; }
        @Override public boolean due() { return remaining() == 0; }
        long remaining() { return Math.max(0, wallTimer ? wall - System.currentTimeMillis() : elapsed - SystemClock.elapsedRealtime()); }
    }

    static Pass createAt(Context context, String entry, long when, boolean test, boolean flowTest, boolean wallTimer, boolean deferred) {
        long delay=Math.max(0,when-System.currentTimeMillis());
        SharedPreferences prefs=Profiles.current(context);
        Pass pass = new Pass(java.util.UUID.randomUUID().toString(), entry,
                SystemClock.elapsedRealtime() + delay, when, test, flowTest, wallTimer, deferred);
        context.getSharedPreferences(RECORD, Context.MODE_PRIVATE).edit()
                .putString("profile",Profiles.id(context)).putString(TOKEN, pass.token).putString("entry", pass.entry)
                .putLong("elapsed", pass.elapsed).putLong("wall", pass.wall)
                .putBoolean("unlockTried",false).putBoolean("wallTimer",wallTimer).putBoolean("flowTest", flowTest).putBoolean("test", pass.test).putBoolean("wakeDispatched", false)
                .putBoolean("deferred",deferred).putInt("mode",TaskPlan.mode(prefs))
                .putBoolean("nativeMode","native".equals(context.getSharedPreferences("Main",0).getString("runDisplay","")))
                .putInt("boot", bootCount(context)).apply();
        return pass;
    }

    static boolean recorded(Context context){
        return context.getSharedPreferences(RECORD,Context.MODE_PRIVATE).contains(TOKEN);
    }

    static boolean current(Context context,Pass pass){
        return matches(context,pass.token);
    }

    static boolean matches(Context context,String token){
        return token!=null && !token.isEmpty()
                && token.equals(context.getSharedPreferences(RECORD,Context.MODE_PRIVATE).getString(TOKEN,""));
    }

    // Main thread only. One pending ticket; the callback owns only its idle service lease.
    private static Runnable finishWaitService;
    static boolean retainWaitService(Context context,Pass pass,Runnable finish){
        if(pass==null || pass.test || pass.flowTest || !current(context,pass) || finishWaitService!=null)return false;
        finishWaitService=finish;
        return true;
    }
    static void releaseWaitService(){
        Runnable finish=finishWaitService;
        finishWaitService=null;
        if(finish!=null)finish.run();
        else PatrolService.stopUnowned();
    }

    static boolean deferExcluded(Context context,Pass pass){
        long now=System.currentTimeMillis();
        long allowed=pass.exclusions(context).next(now);
        if(!pass.test && !pass.flowTest && Profiles.index(context).getBoolean("running",false)){
            SharedPreferences p=Profiles.current(context);
            if(Profiles.ready(p) && Profiles.allowed(p,now)<=now)return false;
            if(current(context,pass)){
                clearAlarm(context);
                Profiles.Next next=Profiles.next(context,Profiles.id(context));
                if(next==null){releaseWaitService();Profiles.index(context).edit().remove("running").apply();return true;}
                if(!Profiles.index(context).edit().putString("active",next.id).commit()){releaseWaitService();return true;}
                String entry=Profiles.current(context).getString("entry","");
                arm(context,createAt(context,entry,next.time,false,false,true,true));
                PatrolService.rescheduleUnowned();
            }
            return true;
        }
        if(allowed<=now)return false;
        if(current(context,pass)){
            clearAlarm(context);
            if(allowed!=Long.MAX_VALUE){
                arm(context,createAt(context,pass.entry,allowed,false,false,true,true));
                PatrolService.rescheduleUnowned();
            }else releaseWaitService();
        }
        return true;
    }

    // Called on the main thread before any game operation. A process death must
    // not leave the same deadline available to a second activity or alarm.
    static boolean claim(Context context,Pass pass){
        SharedPreferences record=context.getSharedPreferences(RECORD,Context.MODE_PRIVATE);
        return pass.due() && pass.token.equals(record.getString(TOKEN,""))
                && record.edit().remove(TOKEN).commit();
    }

    static Pass pending(Context context) {
        SharedPreferences record = context.getSharedPreferences(RECORD, Context.MODE_PRIVATE);
        String token = record.getString(TOKEN, "");
        if (token.isEmpty()) return null;
        SharedPreferences prefs=Profiles.current(context);
        boolean test=record.getBoolean("test",false);
        int boot=bootCount(context);
        // Android 15 removes pending intents on force-stop. Never revive a stale
        // stored plan just because the launcher opened our activity again.
        boolean revoked=alarms(context).revoked();
        String invalid=null;
        if(!Profiles.id(context).equals(record.getString("profile","legacy")))invalid="托管分身已切换";
        else if(boot<0)invalid="无法确认设备启动记录";
        else if(record.getInt("boot",-1)!=boot)invalid="设备已重启，原预约失效";
        else if(revoked)invalid="系统预约已失效";
        else if(record.getLong("wall",0)<=0 || record.getLong("elapsed",0)<=0)invalid="预约时间记录不完整";
        else if(!test){
            if(!record.getString("entry","").equals(prefs.getString("entry","")))invalid="游戏入口已变化";
            else if(record.getInt("mode",-1)!=TaskPlan.mode(prefs))invalid="任务模式已变化";
            else if(record.getBoolean("nativeMode",false)!="native".equals(context.getSharedPreferences("Main",0).getString("runDisplay","")))
                invalid="运行屏幕模式已变化";
        }
        if(invalid!=null){
            if(!test && !record.getBoolean("flowTest",false))
                prefs.edit().putBoolean(PatrolState.TRACKED,true).putString(INTERRUPTION,invalid).apply();
            cancel(context);
            return null;
        }
        return new Pass(token, record.getString("entry", ""),
                record.getLong("elapsed", 0), record.getLong("wall", 0),
                record.getBoolean("test", false), record.getBoolean("flowTest", false),record.getBoolean("wallTimer",false),
                record.getBoolean("deferred",false));
    }

    private static ScheduleAlarmManager alarms(Context context){
        return new ScheduleAlarmManager(context,PatrolAlarmReceiver.class,ACTION);
    }

    static boolean exactAllowed(Context context){return ScheduleAlarmManager.canScheduleExact(context);}

    static int arm(Context context, Pass pass) {
        if(!current(context,pass))return PatrolState.NO_ALARM;
        if(!pass.test)WakeGuard.waiting(context,pass.token);
        int result=alarms(context).register(pass.token,pass.elapsed,pass.wallTimer?pass.wall:0);
        if(result==ScheduleAlarmManager.NO_ALARM)Diagnostics.event("patrol.alarm.unavailable");
        return result;
    }

    static void cancel(Context context) {
        releaseWaitService();
        clearAlarm(context);
    }

    // Replacing a wait during an exclusion keeps the same foreground service.
    private static void clearAlarm(Context context) {
        // A stopped ticket must not survive process teardown and be restored by a later launch.
        SharedPreferences record=context.getSharedPreferences(RECORD,Context.MODE_PRIVATE);
        if(!record.edit().clear().commit())Diagnostics.event("patrol.cancel.persist.failed");
        WakeGuard.taken(context);
        PatrolHandoff.cancelPending();
        alarms(context).cancel();
        PatrolWake.releaseWake();
        PatrolWake.clearNotice(context);
    }

    static boolean reserveUnlock(Context context, Pass pass) {
        SharedPreferences record=context.getSharedPreferences(RECORD,Context.MODE_PRIVATE);
        return WakeSecret.reserveAttempt(record,pass.token);
    }

    static boolean alreadyInUse(Context context,Pass pass){
        SharedPreferences p=context.getSharedPreferences(RECORD,Context.MODE_PRIVATE);
        return !pass.token.equals(p.getString(TOKEN,"")) || p.getBoolean("alreadyInUse",true);
    }

    static boolean wakeOnce(Context context, Pass pass) {
        SharedPreferences record = context.getSharedPreferences(RECORD, Context.MODE_PRIVATE);
        if (!pass.token.equals(record.getString(TOKEN, "")) || record.getBoolean("wakeDispatched", false)) return false;
        record.edit().putBoolean("wakeDispatched", true).putBoolean("alreadyInUse",PatrolWake.isReady(context)).apply();
        WakeGuard.taken(context);
        PatrolWake.wake(context);
        return true;
    }

    /**
     * The guard found this pass still waiting after its deadline. A forced stop has dropped the alarm,
     * so register it again before the usual checks. That alarm then arrives as a duplicate.
     */
    static void redeliver(Context context,String token){
        SharedPreferences record=context.getSharedPreferences(RECORD,Context.MODE_PRIVATE);
        if(!matches(context,token) || record.getBoolean("wakeDispatched",false))return;
        android.util.Log.i("DeltaTask","到点未收到闹钟，由控制服务叫起");
        alarms(context).register(token,record.getLong("elapsed",0),
                record.getBoolean("wallTimer",false)?record.getLong("wall",0):0);
        PatrolAlarmReceiver receiver=new PatrolAlarmReceiver();
        Pass pass=receiver.pendingTicket(context,token);
        if(pass!=null && pass.due())receiver.deliver(context,pass);
    }

    @Override protected String action(){return ACTION;}
    @Override protected Pass pendingTicket(Context context,String token){
        Diagnostics.event("patrol.alarm.received");
        if(!context.getSharedPreferences(Main.class.getSimpleName(),Context.MODE_PRIVATE)
                .getBoolean(GuidePolicy.COMPLETE,false))return null;
        if(!matches(context,token))return null;
        return pending(context);
    }

    @Override protected void rearm(Context context,Pass pass){arm(context,pass);}

    @Override protected void deliver(Context context,Pass pass){
        android.util.Log.i("DeltaTask","系统已投递巡检闹钟");
        if (!Main.deliverPatrolAlarm(pass)) {
            // A late alarm can arrive during a blocked window while the activity is gone.
            // Replace its token before waking the phone or offering an unlock notification.
            if(deferExcluded(context,pass))return;
            boolean firstDelivery = wakeOnce(context, pass);
            PatrolWake.notifyDue(context, pass);
            if (firstDelivery && !PatrolHandoff.dispatch(context,pass)) PatrolWake.openDue(context, pass);
        }
    }

    private static int bootCount(Context context) {
        return Settings.Global.getInt(context.getContentResolver(), Settings.Global.BOOT_COUNT, -1);
    }
}
