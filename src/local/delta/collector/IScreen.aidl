package local.delta.collector;
import android.view.Surface;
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
}
