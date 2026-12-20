package local.delta.collector;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.SystemClock;
import android.provider.Settings;

/** The system alarm and the in-process timer both deliver the same pending pass. */
public final class PatrolAlarmReceiver extends BroadcastReceiver {
    private static final String ACTION = "local.delta.collector.PATROL_DUE";
    private static final String RECORD = "patrol_alarm";
    private static final String TOKEN = "token";

    static final class Pass {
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
        boolean due() { return remaining() == 0; }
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
        return pass.token.equals(context.getSharedPreferences(RECORD,Context.MODE_PRIVATE).getString(TOKEN,""));
    }

    static boolean deferExcluded(Context context,Pass pass){
        long now=System.currentTimeMillis();
        long allowed=pass.exclusions(context).next(now);
        if(!pass.test && !pass.flowTest && Profiles.index(context).getBoolean("running",false)){
            SharedPreferences p=Profiles.current(context);
            if(Profiles.ready(p) && Profiles.allowed(p,now)<=now)return false;
            if(current(context,pass)){
                cancel(context);
                Profiles.Next next=Profiles.next(context,Profiles.id(context));
                if(next==null){Profiles.index(context).edit().remove("running").apply();return true;}
                if(!Profiles.index(context).edit().putString("active",next.id).commit())return true;
                String entry=Profiles.current(context).getString("entry","");
                arm(context,createAt(context,entry,next.time,false,false,true,true));
            }
            return true;
        }
        if(allowed<=now)return false;
        if(current(context,pass)){
            cancel(context);
            if(allowed!=Long.MAX_VALUE)arm(context,createAt(context,pass.entry,allowed,false,false,true,true));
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
        boolean revoked=Build.VERSION.SDK_INT>=35 && trigger(context,"",PendingIntent.FLAG_NO_CREATE)==null;
        if (!Profiles.id(context).equals(record.getString("profile","legacy")) || revoked || boot<0 || record.getInt("boot", -1) != boot ||
                record.getLong("wall",0)<=0 || record.getLong("elapsed",0)<=0 ||
                (!test && (!record.getString("entry","").equals(prefs.getString("entry",""))
                        || record.getInt("mode",-1)!=TaskPlan.mode(prefs)
                        || record.getBoolean("nativeMode",false)!="native".equals(context.getSharedPreferences("Main",0).getString("runDisplay",""))))) {
            if(!test && !record.getBoolean("flowTest",false))
                prefs.edit().putBoolean(PatrolState.TRACKED,true).apply();
            cancel(context);
            return null;
        }
        return new Pass(token, record.getString("entry", ""),
                record.getLong("elapsed", 0), record.getLong("wall", 0),
                record.getBoolean("test", false), record.getBoolean("flowTest", false),record.getBoolean("wallTimer",false),
                record.getBoolean("deferred",false));
    }

    static boolean exactAllowed(Context context) {
        AlarmManager alarms = context.getSystemService(AlarmManager.class);
        return Build.VERSION.SDK_INT < 31 || alarms.canScheduleExactAlarms();
    }

    static int arm(Context context, Pass pass) {
        AlarmManager alarms = context.getSystemService(AlarmManager.class);
        PendingIntent trigger = trigger(context, pass.token, PendingIntent.FLAG_UPDATE_CURRENT);
        int type=pass.wallTimer ? AlarmManager.RTC_WAKEUP : AlarmManager.ELAPSED_REALTIME_WAKEUP;
        long when=pass.wallTimer ? pass.wall : pass.elapsed;
        if (exactAllowed(context)) {
            try {
                alarms.setExactAndAllowWhileIdle(type, when, trigger);
                return PatrolState.EXACT;
            } catch (RuntimeException ignored) {
                // Access can be revoked between checking and scheduling.
            }
        }
        try {
            alarms.setAndAllowWhileIdle(type, when, trigger);
            return PatrolState.NORMAL;
        } catch (RuntimeException error) {
            android.util.Log.w("DeltaTask", "Unable to schedule patrol alarm; retaining the app timer", error);
        }
        return PatrolState.NO_ALARM;
    }

    static void cancel(Context context) {
        context.getSharedPreferences(RECORD, Context.MODE_PRIVATE).edit().clear().apply();
        PatrolHandoff.cancelPending();
        PendingIntent trigger = trigger(context, "", PendingIntent.FLAG_NO_CREATE);
        if (trigger != null) {
            context.getSystemService(AlarmManager.class).cancel(trigger);
            trigger.cancel();
        }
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
        PatrolWake.wake(context);
        return true;
    }

    @Override public void onReceive(Context context, Intent intent) {
        if (!ACTION.equals(intent.getAction())) return;
        Diagnostics.event("patrol.alarm.received");
        if(!context.getSharedPreferences(Main.class.getSimpleName(),Context.MODE_PRIVATE)
                .getBoolean(GuidePolicy.COMPLETE,false))return;
        Pass pass = pending(context);
        if (pass == null || !pass.token.equals(intent.getStringExtra(TOKEN))) return;
        if(!pass.due()){arm(context,pass);return;}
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

    private static PendingIntent trigger(Context context, String token, int flags) {
        return PendingIntent.getBroadcast(context, 0,
                new Intent(context, PatrolAlarmReceiver.class).setAction(ACTION)
                        .addFlags(Intent.FLAG_RECEIVER_FOREGROUND).putExtra(TOKEN, token),
                flags | PendingIntent.FLAG_IMMUTABLE);
    }

    private static int bootCount(Context context) {
        return Settings.Global.getInt(context.getContentResolver(), Settings.Global.BOOT_COUNT, -1);
    }
}
