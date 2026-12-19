package local.delta.collector;

import android.app.AlarmManager;
import android.content.Context;
import android.os.*;
import android.util.Log;
import java.util.concurrent.TimeUnit;

/** Lives in the shell/root process. No call back into a possibly frozen app at the deadline. */
final class PatrolTimer {
    private final Context context;
    private Plan active;
    PatrolTimer(Context context){this.context=context;}

    synchronized boolean arm(IBinder owner,String token,long elapsed,long wall){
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
            p.handler.post(p);
            return true;
        }catch(Exception e){cancel(token);return false;}
    }
    synchronized void cancel(String token){
        Plan p=active;
        if(p==null || token!=null && !p.token.equals(token))return;
        active=null;
        p.thread.quit();
        try{p.owner.unlinkToDeath(p,0);}catch(RuntimeException ignored){}
        long identity=Binder.clearCallingIdentity();
        try{
            if(p.alarm!=null)try{p.alarm.cancel(p);}catch(RuntimeException ignored){}
            if(p.lock!=null && p.lock.isHeld())p.lock.release();
        }finally{Binder.restoreCallingIdentity(identity);}
    }

    private final class Plan implements IBinder.DeathRecipient,AlarmManager.OnAlarmListener,Runnable {
        final HandlerThread thread=new HandlerThread("patrol-wake");
        final IBinder owner;
        final String token;
        final long elapsed,wall;
        Handler handler;
        PowerManager power;
        PowerManager.WakeLock lock;
        AlarmManager alarm;
        Plan(IBinder owner,String token,long elapsed,long wall){
            this.owner=owner;this.token=token;this.elapsed=elapsed;this.wall=wall;
        }
        long left(){return wall>0?wall-System.currentTimeMillis():elapsed-SystemClock.elapsedRealtime();}
        public void binderDied(){synchronized(PatrolTimer.this){if(active==this)cancel(token);}}
        public void onAlarm(){handler.removeCallbacks(this);handler.post(this);}
        public void run(){
            java.lang.Process command=null;
            try{
                synchronized(PatrolTimer.this){
                    if(active!=this)return;
                    if(power==null){
                        power=context.getSystemService(PowerManager.class);
                        if(left()>300000){
                            // A listener is independent of the app's PendingIntent. No all-night remote wake lock.
                            try{
                                Context shell=context.createPackageContext("com.android.shell",0);
                                alarm=shell.getSystemService(AlarmManager.class);
                                alarm.setExact(wall>0?AlarmManager.RTC_WAKEUP:AlarmManager.ELAPSED_REALTIME_WAKEUP,
                                        wall>0?wall:elapsed,"delta:patrol_due",this,handler);
                            }catch(Exception e){Log.w("DeltaTask","patrol.remote.listener "+e.getClass().getSimpleName());}
                        }
                    }
                    long delay=left();
                    if(delay>0){
                        if(delay<=300000 && lock==null){
                            try{
                                lock=power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"delta:remoteTimer");
                                lock.acquire(delay+4000);
                            }catch(RuntimeException e){Log.w("DeltaTask","patrol.remote.lock "+e.getClass().getSimpleName());}
                        }
                        handler.removeCallbacks(this);
                        handler.postDelayed(this,Math.min(delay,delay>300000?60000:1000));
                        return;
                    }
                    if(delay < -5000 || power.isInteractive()){
                        Log.i("DeltaTask","patrol.remote.skip late="+(-delay));
                        cancel(token);return;
                    }
                    Log.i("DeltaTask","patrol.remote.wake late="+(-delay));
                    command=new ProcessBuilder("/system/bin/input","-d","0","keyevent","KEYCODE_WAKEUP")
                        .redirectErrorStream(true).start();
                }
                boolean exited=command.waitFor(2,TimeUnit.SECONDS);
                Log.i("DeltaTask","patrol.remote.result exit="+(exited?command.exitValue():-1)+" lit="+power.isInteractive());
            }catch(Exception e){
                Log.w("DeltaTask","patrol.remote.failed "+e.getClass().getSimpleName());
            }finally{
                if(command!=null){
                    if(command.isAlive())command.destroyForcibly();
                    try{command.getInputStream().close();}catch(java.io.IOException ignored){}
                }
                synchronized(PatrolTimer.this){
                    if(active==this && !handler.hasCallbacks(this))cancel(token);
                }
            }
        }
    }
}
