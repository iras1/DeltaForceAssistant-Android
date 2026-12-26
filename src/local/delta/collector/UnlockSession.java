package local.delta.collector;

import android.app.Instrumentation;
import com.aliothmoon.maafw.schedule.ScheduleWakeLock;
import android.app.KeyguardManager;
import android.content.Context;
import android.hardware.display.DisplayManager;
import static com.aliothmoon.maafw.constant.WakeUnlockResult.*;

import android.os.PowerManager;
import android.os.SystemClock;
import android.view.*;
import java.io.*;
import com.aliothmoon.maafw.remote.internal.BoundedCommand;
import com.aliothmoon.maafw.remote.internal.WakeUnlockController;
import java.util.function.BooleanSupplier;

/** A single, explicitly configured attempt through Android's normal lock screen. */
final class UnlockSession implements WakeUnlockController.Host {
    private final Instrumentation input=new Instrumentation();
    private final BooleanSupplier cancelled;
    private final KeyguardManager guard;
    private final PowerManager power;
    private final Context shell;
    UnlockSession(Context shell,BooleanSupplier cancelled){
        guard=shell.getSystemService(KeyguardManager.class);
        power=shell.getSystemService(PowerManager.class);
        this.shell=shell;
        this.cancelled=cancelled;
    }
    boolean locked(){return guard.isDeviceLocked() && guard.isKeyguardLocked() && guard.isDeviceSecure();}
    public boolean cancelled(){return cancelled.getAsBoolean() || Thread.currentThread().isInterrupted();}
    public boolean keyguard(){return guard.isKeyguardLocked();}
    public boolean secure(){return guard.isDeviceSecure();}
    public boolean ready(){return power.isInteractive() && !keyguard() && !guard.isDeviceLocked();}
    public long now(){return SystemClock.elapsedRealtime();}
    public void pause(long ms){
        try{
            while(ms>0 && !cancelled()){
                long part=Math.min(ms,100);
                Thread.sleep(part);
                ms-=part;
            }
        }catch(InterruptedException interrupted){Thread.currentThread().interrupt();}
    }
    public boolean waitFor(long ms, BooleanSupplier condition){
        try{return WakeUnlockController.awaitReady(ms,this::cancelled,condition);}
        catch(InterruptedException interrupted){Thread.currentThread().interrupt();return false;}
    }
    // Adapted from MaaFwApp 66ba63ed third/wrappers/WindowManager.java.
    public boolean lockNow(){
        try{
            Object wm=Class.forName("android.view.WindowManagerGlobal")
                    .getMethod("getWindowManagerService").invoke(null);
            Class<?> api=Class.forName("android.view.IWindowManager");
            try{api.getMethod("lockNow",android.os.Bundle.class).invoke(wm,new android.os.Bundle());}
            catch(NoSuchMethodException older){api.getMethod("lockNow").invoke(wm);}
            return true;
        }catch(ReflectiveOperationException | RuntimeException unavailable){return false;}
    }
    public void sleepDisplay(){
        ScreenPower.change(power,false,this::cancelled,3000,2000);
    }
    // Held through the whole attempt, or the lock screen may go dark before the input is finished.
    private boolean keepLit;
    private PowerManager.WakeLock screen;
    public boolean wakeDisplay(){
        if(cancelled())return false;
        if(keepLit)screen=ScheduleWakeLock.screen(shell,60000L,"delta:unlockScreen",true);
        if(screen==null || !waitFor(1500,power::isInteractive)){
            ScreenPower.change(power,true,this::cancelled,6000,350);
            if(!waitFor(5000,power::isInteractive))return false;
        }
        // Interactive is reported before the panel is on. Slow phones need the difference.
        Display display=shell.getSystemService(DisplayManager.class).getDisplay(Display.DEFAULT_DISPLAY);
        waitFor(2000,()->display==null || display.getState()==Display.STATE_ON || display.getState()==Display.STATE_UNKNOWN);
        return !cancelled();
    }
    private final KeyguardDismissal dismissal=new KeyguardDismissal();
    public boolean dismissInterrupted(){return dismissal.interrupted();}
    public boolean dismiss(){
        return !keyguard() || dismissal.request() ||
                BoundedCommand.run(new String[]{"/system/bin/wm","dismiss-keyguard"},
                        5000,16384,this::cancelled).success();
    }
    private boolean safe(){return !cancelled.getAsBoolean() && power.isInteractive() && locked();}
    public boolean sendDigit(int digit){
        try{
            if(!safe())return false;
            input.sendKeyDownUpSync(KeyEvent.KEYCODE_0+digit);
            return true;
        }catch(Exception failed){return false;}
    }
    public void confirm(){
        try{if(safe())input.sendKeyDownUpSync(KeyEvent.KEYCODE_ENTER);}
        catch(Exception ignored){} // Auto-submit may have closed the window. Verify below.
    }
    public int replay(byte[] data){
        if(!locked())return OK; // Never replay a saved credential on a non-secure screen.
        try{return GestureUnlock.replay(shell,data,this::cancelled);}
        catch(IOException invalid){return GESTURE_EMPTY;}
        catch(Exception failed){return CREDENTIAL_REJECTED;}
    }

    String execute(int method,byte[] data,int testDelay){
        if(method!=WakeSecret.NONE && method!=WakeSecret.PIN && method!=WakeSecret.GESTURE)
            return "请重新选择解锁方式";
        byte[] pin=method==WakeSecret.PIN?data:null;
        byte[] gesture=method==WakeSecret.GESTURE?data:null;
        PowerManager.WakeLock cpu=null;
        try{
            keepLit=true;
            if(testDelay>0)cpu=ScheduleWakeLock.acquire(shell,60000L,"delta:unlockTest");
            int code=testDelay>0 ? WakeUnlockController.testUnlock(this,testDelay,pin,gesture)
                    : WakeUnlockController.unlock(this,pin,gesture);
            switch(code){
                case OK:return "";
                case NO_KEYGUARD:return ready()?"本机未设置锁屏，无需解锁，未验证自动输入":"未确认锁屏状态，请手动检查";
                case WAKE_FAILED:return "屏幕未点亮，请检查控制服务";
                case LOCK_FAILED:return "系统未进入锁屏界面，未执行解锁";
                case UNSUPPORTED:return "系统未接受锁屏或解锁请求，请检查控制服务";
                case RECORD_CANCELLED:return "解锁已取消";
                case CREDENTIAL_REQUIRED:return "本机设有安全锁，请配置解锁方式";
                case GESTURE_EMPTY:return "录制数据无效，请重新录制";
                case GESTURE_SCREEN_MISMATCH:return "屏幕方向与录制时不同，请恢复方向后再试";
                default:return "未确认解锁，请手动验证，已停止自动输入";
            }
        }finally{
            ScheduleWakeLock.release(screen);
            screen=null;
            keepLit=false;
            ScheduleWakeLock.release(cpu);
        }
    }
}
