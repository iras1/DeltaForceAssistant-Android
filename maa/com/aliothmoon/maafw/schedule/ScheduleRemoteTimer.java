// Local Delta Assistant adapter, 2026-12-21 (AGPL-3.0). Migrated from PatrolTimer.java, not upstream.
// The privileged owner keeps a separate listener. It may request WAKEUP once, never unlock or
// dispatch application work. All deadlines are bounded and death or replacement cancels the plan.
// A caller that decides for itself also gets late deadlines and those with the screen on (2026-12-25).
package com.aliothmoon.maafw.schedule;

import android.app.AlarmManager;
import android.content.Context;
import android.os.*;
import android.util.Log;
import java.util.function.BooleanSupplier;

public final class ScheduleRemoteTimer {
    public interface Wake {
        boolean run(BooleanSupplier cancelled);
    }

    private static final long FALLBACK_MS=300_000L;
    private static final long NEAR_MS=60_000L;
    private static final long LATE_MS=5_000L;
    private final Context context;
    private final Wake wake;
    private final boolean always;
    private volatile Plan active;

    public ScheduleRemoteTimer(Context context,Wake wake){this(context,wake,false);}
    public ScheduleRemoteTimer(Context context,Wake wake,boolean always){
        this.context=context;
        this.wake=wake;
        this.always=always;
    }

    public synchronized boolean arm(IBinder owner,String token,long elapsed,long wall){
        if(owner==null || token==null || token.isEmpty())return false;
        if(active!=null && active.owner.equals(owner) && active.token.equals(token)
                && active.elapsed==elapsed && active.wall==wall && active.thread.isAlive()
                && active.left()>0)return true;
        cancel(null);
        Plan p=new Plan(owner,token,elapsed,wall);
        if(p.left()<=0)return false;
        active=p;
        try{
            owner.linkToDeath(p,0);
            p.thread.start();
            p.handler=new Handler(p.thread.getLooper());
            if(p.handler.post(p))return true;
        }catch(Exception ignored){}
        cancel(token);
        return false;
    }

    public synchronized void cancel(String token){
        Plan p=active;
        if(p==null || token!=null && !p.token.equals(token))return;
        active=null;
        p.thread.quit();
        try{p.owner.unlinkToDeath(p,0);}catch(RuntimeException ignored){}
        long identity=Binder.clearCallingIdentity();
        try{
            if(p.alarm!=null)try{p.alarm.cancel(p);}catch(RuntimeException ignored){}
            ScheduleWakeLock.release(p.lock);
            p.lock=null;
        }finally{Binder.restoreCallingIdentity(identity);}
    }

    private final class Plan implements IBinder.DeathRecipient,AlarmManager.OnAlarmListener,Runnable {
        final HandlerThread thread=new HandlerThread("patrol-wake");
        final IBinder owner;
        final String token;
        final long elapsed,wall;
        Handler handler;
        PowerManager.WakeLock lock;
        AlarmManager alarm;
        boolean attempted,listenerChecked,lockDenied;

        Plan(IBinder owner,String token,long elapsed,long wall){
            this.owner=owner;this.token=token;this.elapsed=elapsed;this.wall=wall;
        }
        long left(){return wall>0?wall-System.currentTimeMillis():elapsed-SystemClock.elapsedRealtime();}
        @Override public void binderDied(){synchronized(ScheduleRemoteTimer.this){if(active==this)cancel(token);}}
        @Override public void onAlarm(){
            if(active!=this)return;
            handler.removeCallbacks(this);
            handler.post(this);
        }

        private boolean waitUntilDue(long delay){
            if(!listenerChecked && delay>NEAR_MS){
                listenerChecked=true;
                try{
                    Context shell=context.createPackageContext("com.android.shell",0);
                    AlarmManager candidate=shell.getSystemService(AlarmManager.class);
                    candidate.setExact(wall>0?AlarmManager.RTC_WAKEUP:AlarmManager.ELAPSED_REALTIME_WAKEUP,
                            wall>0?wall:elapsed,"delta:patrol_due",this,handler);
                    alarm=candidate;
                }catch(Exception e){Log.w("DeltaTask","patrol.remote.listener "+e.getClass().getSimpleName());}
            }
            long window=alarm!=null?NEAR_MS:FALLBACK_MS;
            if(delay>window){
                // A manual wall-clock change may move a near deadline back into a long wait.
                ScheduleWakeLock.release(lock);
                lock=null;
            }else if(!lockDenied && !ScheduleWakeLock.held(lock)){
                lock=ScheduleWakeLock.acquire(context,delay+4_000L,"delta:remoteTimer");
                lockDenied=lock==null;
                if(lockDenied)Log.w("DeltaTask","patrol.remote.lock.unavailable");
            }
            handler.removeCallbacks(this);
            return handler.postDelayed(this,Math.min(delay,delay>window?NEAR_MS:1_000L));
        }

        @Override public void run(){
            boolean waiting=false;
            try{
                synchronized(ScheduleRemoteTimer.this){
                    if(active!=this || attempted)return;
                    long delay=left();
                    if(delay>0){
                        waiting=waitUntilDue(delay);
                        return;
                    }
                    if(!always && (delay < -LATE_MS || context.getSystemService(PowerManager.class).isInteractive())){
                        Log.i("DeltaTask","patrol.remote.skip late="+(-delay));
                        return;
                    }
                    attempted=true;
                }
                // Starting or waiting for a command must never block arm, cancellation or Binder death.
                boolean ok=wake.run(()->{
                    long remaining=left();
                    return active!=this || remaining>0L || !always && remaining < -LATE_MS;
                });
                Log.i("DeltaTask","patrol.remote.wake completed="+ok);
            }catch(RuntimeException | LinkageError e){
                Log.w("DeltaTask","patrol.remote.failed "+e.getClass().getSimpleName());
            }finally{
                if(!waiting)synchronized(ScheduleRemoteTimer.this){
                    if(active==this)cancel(token);
                }
            }
        }
    }
}
