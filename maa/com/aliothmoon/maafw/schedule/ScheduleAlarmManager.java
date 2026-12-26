// Adapted 2026-12-21 for Delta Assistant (AGPL-3.0). MaaFwApp v0.3.0 @ 66ba63ed
// app/src/main/java/com/aliothmoon/maafw/schedule/ScheduleAlarmManager.kt
// Java adapter, one immutable slot for the current profile. Support elapsed and wall deadlines.
// The app owns the persisted ticket, exclusions, claim and next run, never replay a missed action.
package com.aliothmoon.maafw.schedule;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.SystemClock;

public final class ScheduleAlarmManager {
    public static final int NO_ALARM=0, NORMAL=1, EXACT=2;
    public static final String EXTRA_TOKEN="token";
    private final Context context;
    private final Class<? extends BroadcastReceiver> receiver;
    private final String action;

    public ScheduleAlarmManager(Context context,Class<? extends BroadcastReceiver> receiver,String action){
        this.context=context;
        this.receiver=receiver;
        this.action=action;
    }

    public static boolean canScheduleExact(Context context){
        if(Build.VERSION.SDK_INT<31)return true;
        try{
            AlarmManager alarms=context.getSystemService(AlarmManager.class);
            return alarms!=null && alarms.canScheduleExactAlarms();
        }catch(RuntimeException denied){return false;}
    }

    private PendingIntent trigger(String token,int flags){
        Intent intent=new Intent(context,receiver).setAction(action)
                .addFlags(Intent.FLAG_RECEIVER_FOREGROUND).putExtra(EXTRA_TOKEN,token);
        return PendingIntent.getBroadcast(context,0,intent,flags|PendingIntent.FLAG_IMMUTABLE);
    }

    public int register(String token,long elapsed,long wall){
        try{
            AlarmManager alarms=context.getSystemService(AlarmManager.class);
            PendingIntent intent=trigger(token,PendingIntent.FLAG_UPDATE_CURRENT);
            if(alarms==null || intent==null)return NO_ALARM;
            int type=wall>0 ? AlarmManager.RTC_WAKEUP : AlarmManager.ELAPSED_REALTIME_WAKEUP;
            long when=wall>0 ? wall : elapsed;
            if(canScheduleExact(context)){
                try{
                    // Prefer a user-visible alarm clock slot, which OEM alarm-alignment
                    // policies are less likely to defer or widen (e.g. ColorOS).
                    long trigger=wall>0 ? wall : System.currentTimeMillis()+(elapsed-SystemClock.elapsedRealtime());
                    alarms.setAlarmClock(new AlarmManager.AlarmClockInfo(trigger,null),intent);
                    return EXACT;
                }catch(RuntimeException refused){
                    // Fall back to the while-idle exact slot below.
                }
                try{
                    alarms.setExactAndAllowWhileIdle(type,when,intent);
                    return EXACT;
                }catch(RuntimeException denied){
                    // Access may disappear between the check and the request. Keep the same slot.
                }
            }
            alarms.setAndAllowWhileIdle(type,when,intent);
            return NORMAL;
        }catch(RuntimeException unavailable){
            // Keep the app timer and the independent privileged timer.
            return NO_ALARM;
        }
    }

    /** A missing slot on Android 15+ can indicate force-stop. Do not recreate it while checking. */
    public boolean revoked(){
        if(Build.VERSION.SDK_INT<35)return false;
        try{return trigger("",PendingIntent.FLAG_NO_CREATE)==null;}
        catch(RuntimeException unavailable){return false;}
    }

    public void cancel(){
        PendingIntent intent;
        try{intent=trigger("",PendingIntent.FLAG_NO_CREATE);}
        catch(RuntimeException unavailable){return;}
        if(intent==null)return;
        try{
            AlarmManager alarms=context.getSystemService(AlarmManager.class);
            if(alarms!=null)alarms.cancel(intent);
        }catch(RuntimeException ignored){}
        try{intent.cancel();}catch(RuntimeException ignored){}
    }
}
