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
        return WakeUnlockController.request(wake,()->power.isInteractive(),stop,
            ()->BoundedCommand.run(new String[]{"/system/bin/input","-d","0","keyevent",
                    wake?"KEYCODE_WAKEUP":"KEYCODE_SLEEP"},timeout,16384,stop).success(),settle);
    }
    static boolean accepted(WakeUnlockController.State state){
        return state==WakeUnlockController.State.REACHED || state==WakeUnlockController.State.REQUESTED;
    }
}
