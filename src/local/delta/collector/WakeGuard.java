// Delta Assistant (AGPL-3.0), 2026-12-25. The idea follows MaaFwApp @ 41c6c014, a detached shell process
// that opens the app when its own alarm did not arrive (ScheduleWakeDaemon, ScheduleDaemonHost).
// Written for a single pending pass, no upstream code. See assets/THIRD-PARTY.md.
package local.delta.collector;

import android.content.Context;
import android.net.LocalServerSocket;
import android.os.*;
import android.util.Log;
import com.aliothmoon.maafw.remote.internal.BoundedCommand;
import com.aliothmoon.maafw.schedule.ScheduleRemoteTimer;
import com.aliothmoon.maafw.schedule.ScheduleWakeLock;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

/**
 * A forced stop, which is what swiping the card away means on some phones, removes the alarm and
 * every timer of this app. One small shell process per pass outlives that. If nothing has taken the
 * pass shortly after its deadline, it opens {@link WakeEntry}. It never unlocks or touches the game.
 *
 * The app leaves the token of the waiting pass in a file of its own. Without that file, with another
 * token in it or without this APK the process ends, so stopping needs no connection to it.
 */
public final class WakeGuard {
    // Longer than Main waits for the Shizuku server, so a slow start is not disturbed.
    static final long GRACE_MS=20_000L;
    private static final long CHECK_MS=5_000L;
    private static final String PACKAGE="local.delta.collector",FILE="patrol.wait";

    private WakeGuard(){}

    static void waiting(Context context,String token){
        File folder=context.getExternalFilesDir(null);
        if(folder==null)return;
        File next=new File(folder,FILE+".new");
        try{
            Files.write(next.toPath(),token.getBytes(StandardCharsets.US_ASCII));
            if(!next.renameTo(new File(folder,FILE)))throw new IOException();
        }catch(IOException | RuntimeException unavailable){Diagnostics.event("patrol.guard.mark.failed");}
    }

    static void taken(Context context){
        File folder=context.getExternalFilesDir(null);
        if(folder!=null)new File(folder,FILE).delete();
    }

    static boolean waits(File mark,String token){
        try{return token.equals(new String(Files.readAllBytes(mark.toPath()),StandardCharsets.US_ASCII));}
        catch(IOException | RuntimeException gone){return false;}
    }

    // The rest runs in the shell or root process.
    private static java.lang.Process child;
    private static String guarded;

    static synchronized void start(Context context,int user,String token,long elapsed,long wall){
        if(token.equals(guarded) && child.isAlive())return;
        try{
            // Its own session, or closing the control service would end it as well.
            ProcessBuilder job=new ProcessBuilder("/system/bin/setsid","/system/bin/app_process","/system/bin",
                    "--nice-name=delta_wake_guard",WakeGuard.class.getName(),
                    Integer.toString(user),token,Long.toString(elapsed),Long.toString(wall));
            job.environment().put("CLASSPATH",context.getPackageCodePath());
            job.environment().remove("LD_LIBRARY_PATH");
            job.environment().remove("LD_PRELOAD");
            File none=new File("/dev/null");
            child=job.redirectInput(none).redirectOutput(none).redirectError(none).start();
            guarded=token;
        }catch(IOException | RuntimeException unavailable){
            Log.w("DeltaTask","patrol.guard.start "+unavailable.getClass().getSimpleName());
        }
    }

    public static void main(String[] args){
        try{run(Integer.parseInt(args[0]),args[1],Long.parseLong(args[2]),Long.parseLong(args[3]));}
        catch(Throwable failure){Log.w("DeltaTask","patrol.guard.failed "+failure.getClass().getSimpleName());}
        finally{Runtime.getRuntime().halt(0);}
    }

    private static void run(int user,String token,long elapsed,long wall)throws Exception{
        int uid=android.os.Process.myUid();
        if(uid!=2000 && uid!=0)return;
        // The name exists once and goes away with the process.
        LocalServerSocket only;
        try{only=new LocalServerSocket("delta_wake_"+token);}
        catch(IOException alreadyGuarded){return;}
        try{
            if(Looper.getMainLooper()==null)Looper.prepareMainLooper();
            Class<?> type=Class.forName("android.app.ActivityThread");
            Context system=(Context)type.getMethod("getSystemContext").invoke(type.getMethod("systemMain").invoke(null));
            Context app=system.createPackageContext(PACKAGE,0);
            File apk=new File(app.getPackageCodePath());
            File mark=new File("/storage/emulated/"+user+"/Android/data/"+PACKAGE+"/files",FILE);
            BooleanSupplier waiting=()->waits(mark,token) && apk.exists();
            CountDownLatch done=new CountDownLatch(1);
            ScheduleRemoteTimer timer=new ScheduleRemoteTimer(app,cancelled->{
                try{return open(app,user,token,waiting);}finally{done.countDown();}
            },true);
            if(!waiting.getAsBoolean()
                    || !timer.arm(new Binder(),token,elapsed+GRACE_MS,wall>0?wall+GRACE_MS:0)){
                Log.i("DeltaTask","patrol.guard.unavailable");
                return;
            }
            Log.i("DeltaTask","patrol.guard.ready");
            while(!done.await(CHECK_MS,TimeUnit.MILLISECONDS) && waiting.getAsBoolean()){}
            Log.i("DeltaTask","patrol.guard.end");
        }finally{only.close();}
    }

    private static boolean open(Context context,int user,String token,BooleanSupplier waiting){
        PowerManager.WakeLock awake=ScheduleWakeLock.acquire(context,60_000L,"delta:wakeGuard");
        try{
            for(int attempt=1;attempt<=2 && waiting.getAsBoolean();attempt++){
                // Some systems create no activity until the screen is on.
                if(attempt==2)command("/system/bin/input","-d","0","keyevent","KEYCODE_WAKEUP");
                BoundedCommand.Result result=command("/system/bin/am","start","--user",Integer.toString(user),
                        "-n",PACKAGE+"/"+PACKAGE+".WakeEntry","--es",WakeEntry.TOKEN,token);
                Log.i("DeltaTask","patrol.guard.open attempt="+attempt
                        +" ok="+(result.success() && !result.output.contains("Error")));
                for(int i=0;i<20 && waiting.getAsBoolean();i++)SystemClock.sleep(500);
            }
            return !waiting.getAsBoolean();
        }finally{ScheduleWakeLock.release(awake);}
    }

    private static BoundedCommand.Result command(String... argv){
        return BoundedCommand.run(argv,10_000L,16_384,null);
    }
}