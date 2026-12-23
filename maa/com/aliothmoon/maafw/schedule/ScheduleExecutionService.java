// Adapted 2026-12-21 for Delta Assistant (AGPL-3.0). MaaFwApp v0.3.0 @ 66ba63ed
// app/src/main/java/com/aliothmoon/maafw/schedule/ScheduleExecutionService.kt
// One pending ticket at a time. Main-looper callbacks replace coroutines, local host validates the
// ticket and owns all unlock decisions. A short CPU lease spans the relay to warm/cold delivery.
package com.aliothmoon.maafw.schedule;

import android.app.Notification;
import android.app.Service;
import android.content.Intent;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;

public abstract class ScheduleExecutionService<T extends ScheduleReceiver.Ticket> extends Service {
    private static final long TIMEOUT_MS=30_000L;
    private static ScheduleExecutionService<?> active; // main looper only
    protected final Handler ui=new Handler(Looper.getMainLooper());
    private volatile T current;
    private int latestStartId;
    private PowerManager.WakeLock wake;

    protected abstract Notification notification();
    protected abstract void event(String message);
    protected abstract T resolve(String token);
    protected abstract boolean deliverWarm(T ticket);
    protected abstract void begin(T ticket);
    protected abstract void release(T ticket);
    protected abstract void completed(T ticket);

    protected static boolean ownsToken(String token){
        ScheduleReceiver.Ticket ticket=active==null?null:active.current;
        return ticket!=null && ticket.token().equals(token);
    }

    protected static void cancelExecution(){
        ScheduleReceiver.releaseRelay(null);
        if(active!=null)active.cancel();
    }

    /** Use identity, not just token equality, for queued callbacks and in-flight worker replies. */
    protected final boolean isCurrent(T ticket){return ticket!=null && current==ticket;}

    @Override public final IBinder onBind(Intent intent){return null;}

    @Override public final int onStartCommand(Intent intent,int flags,int startId){
        latestStartId=startId;
        boolean foreground=false;
        try{
            startForeground(38,notification());
            foreground=true;
        }catch(RuntimeException denied){event("patrol.handoff.foreground.denied");}

        String token=intent==null?null:intent.getStringExtra(ScheduleReceiver.EXTRA_PASS);
        try{
            if(token==null || token.isEmpty())return START_NOT_STICKY;
            T due=resolve(token);
            if(due==null || !token.equals(due.token()) || !due.due() || ownsToken(token))
                return START_NOT_STICKY;
            // Replacing work on this instance must not stop the startId currently being delivered.
            if(current!=null)ScheduleWakeLock.release(detach(current));
            else if(active!=null)active.cancel();
            if(deliverWarm(due))return START_NOT_STICKY;

            current=due;
            active=this;
            if(!foreground){
                finish(due,"initial");
                return START_NOT_STICKY;
            }
            wake=ScheduleWakeLock.acquire(this,TIMEOUT_MS+1_000L,"delta:handoff");
            if(wake==null)event("patrol.handoff.lock.denied");
            if(!ui.postDelayed(()->finish(due,"timeout"),TIMEOUT_MS)){
                finish(due,"timeout");
                return START_NOT_STICKY;
            }
            try{begin(due);}
            catch(RuntimeException | LinkageError unavailable){
                event("patrol.handoff.setup.failed");
                finish(due,"unavailable");
            }
            return START_NOT_STICKY;
        }finally{
            if(token!=null)ScheduleReceiver.releaseRelay(token);
            stopIfIdle();
        }
    }

    private void cancel(){
        if(current!=null)finish(current,"cancel");
    }

    protected final void finish(T ticket,String reason){
        if(!isCurrent(ticket))return;
        PowerManager.WakeLock held=detach(ticket);
        try{
            event("patrol.handoff."+reason);
            if(!"cancel".equals(reason))completed(ticket);
        }finally{
            ScheduleWakeLock.release(held);
            stopIfIdle();
        }
    }

    private PowerManager.WakeLock detach(T ticket){
        current=null;
        if(active==this)active=null;
        ui.removeCallbacksAndMessages(null);
        PowerManager.WakeLock held=wake;
        wake=null;
        try{release(ticket);}
        catch(RuntimeException | LinkageError unavailable){event("patrol.handoff.release.failed");}
        return held;
    }

    private void stopIfIdle(){
        if(current!=null || latestStartId==0)return;
        // A new foreground request can already be queued but not yet delivered to onStartCommand.
        if(stopSelfResult(latestStartId)){
            latestStartId=0;
            stopForeground(STOP_FOREGROUND_REMOVE);
        }
    }

    @Override public final void onDestroy(){
        if(current!=null)ScheduleWakeLock.release(detach(current));
        super.onDestroy();
    }
}
