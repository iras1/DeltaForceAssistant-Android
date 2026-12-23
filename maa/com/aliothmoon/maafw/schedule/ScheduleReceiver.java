// Adapted 2026-12-21 for Delta Assistant (AGPL-3.0). MaaFwApp v0.3.0 @ 66ba63ed
// app/src/main/java/com/aliothmoon/maafw/schedule/ScheduleReceiver.kt
// One local ticket, warm delivery first. Relay to the short foreground handoff only when necessary.
// Release the relay when the service takes over, on cancellation or on denied start.
package com.aliothmoon.maafw.schedule;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.PowerManager;

/** Main looper only. Broadcast, worker and Activity timers converge on the same persisted token. */
public abstract class ScheduleReceiver<T extends ScheduleReceiver.Ticket> extends BroadcastReceiver {
    public interface Ticket {
        String token();
        boolean due();
    }

    protected abstract String action();
    protected abstract T pendingTicket(Context context,String token);
    protected abstract void rearm(Context context,T ticket);
    protected abstract void deliver(Context context,T ticket);

    @Override public final void onReceive(Context context,Intent intent){
        if(intent==null || !action().equals(intent.getAction()))return;
        String token=intent.getStringExtra(ScheduleAlarmManager.EXTRA_TOKEN);
        if(token==null || token.isEmpty())return;
        T ticket=pendingTicket(context,token);
        if(ticket==null || !token.equals(ticket.token()))return;
        if(ticket.due())deliver(context,ticket);
        else rearm(context,ticket);
    }

    static final String EXTRA_PASS="pendingPass";
    private static final long HANDOFF_MS=10_000L;
    private static PowerManager.WakeLock relay;
    private static String relayed;

    public static boolean dispatch(Context context,Class<? extends ScheduleExecutionService<?>> service,String token){
        releaseRelay(null);
        relay=ScheduleWakeLock.acquire(context,HANDOFF_MS,"delta:alarmRelay");
        relayed=token;
        boolean started=false;
        try{
            started=context.startForegroundService(new Intent(context,service).putExtra(EXTRA_PASS,token))!=null;
            return started;
        }finally{
            if(!started)releaseRelay(token);
        }
    }

    static void releaseRelay(String token){
        if(token!=null && !token.equals(relayed))return;
        ScheduleWakeLock.release(relay);
        relay=null;
        relayed=null;
    }
}
