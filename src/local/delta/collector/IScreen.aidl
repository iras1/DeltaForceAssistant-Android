package local.delta.collector;
import android.view.Surface;
import android.os.ParcelFileDescriptor;
import android.graphics.Bitmap;
interface IScreen {
    void destroy() = 16777114;
    String launch(in Surface target, String packageName) = 1;
    String gesture(int x, int y, int endX, int endY, int duration) = 2;
    void closeScreen() = 3;
    String closeScreenAndStopGame(String component) = 4;
    String wakeForPatrol(boolean dismiss) = 5;
    boolean sleepScreen() = 6;
    String submitUnlock(int method, in byte[] value) = 7;
    void cancelUnlock() = 8;
    String startGestureRecord() = 9;
    String gestureRecordStatus() = 10;
    byte[] takeGestureRecord() = 11;
    void cancelGestureRecord() = 12;
    String[] launchForDebug(in Surface target, String packageName) = 13;
    String gameProbe() = 14;
    int configureHelpers(int requested) = 15;
    String launchNative(String component) = 16;
    Bitmap nativeFrame(out long[] stamp) = 17;
    String nativeGesture(long sequence,int x,int y,int ex,int ey,int duration) = 18;
    void cancelNative() = 19;
    ParcelFileDescriptor beginDiagnosticLog(IBinder owner,long notBefore) = 20;
    void endDiagnosticLog(IBinder owner) = 21;
    boolean scheduleWake(IBinder owner, String token, long elapsed, long wall) = 22;
    void cancelWake(String token) = 23;
    String[] cloneLaunchers() = 24;
    String closeStalledLaunch(String entry) = 25;
}

