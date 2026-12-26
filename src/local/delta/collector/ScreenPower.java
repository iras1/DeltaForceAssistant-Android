package local.delta.collector;

import android.os.PowerManager;
import com.aliothmoon.maafw.remote.internal.BoundedCommand;
import com.aliothmoon.maafw.remote.internal.WakeUnlockController;
import java.util.function.BooleanSupplier;

/** Display-0 power transport for previously authorized features. Never carries credentials. */
final class ScreenPower {
    private ScreenPower(){}
    static WakeUnlockController.State change(PowerManager power,boolean wake,BooleanSupplier stop,
                                             long timeout,long settle) {
        if(wake){
            WakeUnlockController.State lit=WakeUnlockController.request(true,()->power.isInteractive(),stop,
                    ()->wakeUp(power),1000);
            if(lit==WakeUnlockController.State.REACHED || lit==WakeUnlockController.State.CANCELLED)return lit;
        }
        return WakeUnlockController.request(wake,()->power.isInteractive(),stop,
            ()->BoundedCommand.run(new String[]{"/system/bin/input","-d","0","keyevent",
                    wake?"KEYCODE_WAKEUP":"KEYCODE_SLEEP"},timeout,16384,stop).success(),settle);
    }
    // MaaFwApp 41c6c014 third/wrappers/PowerManager.java. Xiaomi keeps the screen off while the
    // proximity sensor is covered, except for this wake reason. The key below remains the fallback.
    private static boolean wakeUp(PowerManager power){
        try{
            PowerManager.class.getMethod("wakeUp",long.class,int.class,String.class).invoke(power,
                    android.os.SystemClock.uptimeMillis(),2, // WAKE_REASON_APPLICATION
                    AutoStartTargets.xiaomi(android.os.Build.MANUFACTURER,android.os.Build.BRAND)
                            ?"android.policy:FINGERPRINT":"delta:wake");
            return true;
        }catch(ReflectiveOperationException | RuntimeException unavailable){return false;}
    }
    static boolean accepted(WakeUnlockController.State state){
        return state==WakeUnlockController.State.REACHED || state==WakeUnlockController.State.REQUESTED;
    }
}
