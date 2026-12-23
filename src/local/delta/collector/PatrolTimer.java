package local.delta.collector;

import android.content.Context;
import android.os.IBinder;
import com.aliothmoon.maafw.remote.internal.BoundedCommand;
import com.aliothmoon.maafw.schedule.ScheduleRemoteTimer;

/** Shell/root adapter. Only the monotonic WAKEUP key is permitted. Never replay on timeout. */
final class PatrolTimer {
    private final ScheduleRemoteTimer timer;

    PatrolTimer(Context context){
        timer=new ScheduleRemoteTimer(context,cancelled->BoundedCommand.run(
                new String[]{"/system/bin/input","-d","0","keyevent","KEYCODE_WAKEUP"},
                2_000L,16_384,cancelled).success());
    }

    boolean arm(IBinder owner,String token,long elapsed,long wall){
        return timer.arm(owner,token,elapsed,wall);
    }

    void cancel(String token){timer.cancel(token);}
}
