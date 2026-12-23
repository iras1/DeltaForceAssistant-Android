package local.delta.collector;
import android.view.Surface;
import android.os.ParcelFileDescriptor;
import android.graphics.Bitmap;
import local.delta.collector.IPicker;
interface IScreen {
    // epoch 0 reads the current session, later updates only apply to that exact display.
    long displayUse(long epoch, boolean running, boolean preview) = 34;
    // Wake key only. The caller must provide the active virtual display generation.
    void wakeVirtualHost(long epoch) = 35;
    void virtualHostActive(long epoch, long untilElapsed) = 36;
    boolean fillGameEditor(boolean primary,in byte[] value) = 33;
    int gameAudio(IBinder owner,boolean enable) = 32;
    // Older workers must never decode a session-bound stop as the old unscoped transaction.
    String launchPicker(in Surface target,String component,int ordinal,int expected,IPicker callback, IBinder launchOwner) = 37;
    void destroy() = 16777114;
    String launch(in Surface target, String packageName, IBinder launchOwner) = 38;
    String gesture(int x, int y, int endX, int endY, int duration) = 2;
    void closeScreen() = 3;
    String closeScreenAndStopGame(String component, IBinder launchOwner) = 41;
    String stopSelectedGame(String entry, boolean byPicker) = 42;
    String wakeForPatrol(boolean dismiss) = 5;
    boolean sleepScreen() = 6;
    String submitUnlock(int method, in byte[] value) = 7;
    String testUnlock(int method, in byte[] value, int delayMs) = 43;
    void cancelUnlock() = 8;
    String startGestureRecord() = 9;
    String gestureRecordStatus() = 10;
    byte[] takeGestureRecord() = 11;
    void cancelGestureRecord() = 12;
    String[] launchForDebug(in Surface target, String packageName, IBinder launchOwner) = 39;
    String gameProbe() = 14;
    int configureHelpers(int requested) = 15;
    String launchNative(String component, IBinder launchOwner) = 40;
    Bitmap nativeFrame(out long[] stamp) = 17;
    String nativeGesture(long sequence,int x,int y,int ex,int ey,int duration) = 18;
    void cancelNative() = 19;
    ParcelFileDescriptor beginDiagnosticLog(IBinder owner,long notBefore) = 20;
    void endDiagnosticLog(IBinder owner) = 21;
    boolean scheduleWake(IBinder owner, String token, long elapsed, long wall) = 22;
    void cancelWake(String token) = 23;
    String[] cloneLaunchers() = 28;
    int virtualStartupFocus() = 30;
    String nativeRecipeScroll(long sequence,int x,int y,int ey,int duration) = 31;
    String warehouseDoubleTap(boolean primary,long sequence,int x,int y) = 44;
}
