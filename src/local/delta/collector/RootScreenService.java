package local.delta.collector;

import android.content.Intent;
import android.os.IBinder;
import com.topjohnwu.superuser.ipc.RootService;

/** libsu instantiates this class in its own non-daemon process. */
public final class RootScreenService extends RootService {
    private ScreenService screen;

    @Override public IBinder onBind(Intent intent) {
        if (android.os.Process.myUid() != 0) return null;
        if (screen == null) screen = new ScreenService(this);
        return screen;
    }

    @Override public void onDestroy() {
        if (screen != null) {
            screen.shutdownTimer();
            screen.endLogs();
            screen.closeScreen();
            screen = null;
        }
    }
}
