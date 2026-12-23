package local.delta.collector;

import android.app.Instrumentation;
import com.aliothmoon.maafw.schedule.ScheduleWakeLock;
import android.app.KeyguardManager;
import android.content.Context;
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
    // Only the standalone test lacks the alarm receiver's screen wake lease.
    private boolean testing;
    private PowerManager.WakeLock testScreen;
    public boolean wakeDisplay(){
        if(testing){
            if(cancelled())return false;
            boolean lit=power.isInteractive();
            if(cancelled())return false;
            if(lit)return true;
            testScreen=ScheduleWakeLock.screen(shell,15000L,"delta:unlockTestScreen",true);
            if(testScreen!=null && waitFor(1500,power::isInteractive))return !cancelled();
            if(cancelled())return false;
        }
        ScreenPower.change(power,true,this::cancelled,6000,350);
        return waitFor(5000,power::isInteractive);
    }
    public boolean dismiss(){
        return !keyguard() || BoundedCommand.run(new String[]{"/system/bin/wm","dismiss-keyguard"},
                5000,16384,this::cancelled).success();
    }
    private boolean safe(){return !cancelled.getAsBoolean() && power.isInteractive() && locked();}
    private boolean lockScreenFocused()throws Exception{
        if(!safe())return false;
        BoundedCommand.Result window=BoundedCommand.run(
                new String[]{"/system/bin/dumpsys","-t","2","window","displays"},
                3000,8*1024*1024,cancelled);
        if(!window.success())return false;
        for(String line:window.output.split("\n")){
            if(!line.contains("mCurrentFocus="))continue;
            return (line.contains("NotificationShade") || line.contains("StatusBar")
                    || line.contains("Keyguard") || line.contains("Bouncer")) && safe();
        }
        return false;
    }
    public boolean sendDigit(int digit){
        try{
            if(!lockScreenFocused())return false;
            input.sendKeyDownUpSync(KeyEvent.KEYCODE_0+digit);
            return true;
        }catch(Exception failed){return false;}
    }
    public void confirm(){
        try{if(lockScreenFocused())input.sendKeyDownUpSync(KeyEvent.KEYCODE_ENTER);}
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
            testing=testDelay>0;
            if(testing){
                try{
                    cpu=power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"delta:unlockTest");
                    cpu.setReferenceCounted(false);
                    cpu.acquire(60000L);
                }catch(RuntimeException denied){cpu=null;}
            }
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
            ScheduleWakeLock.release(testScreen);
            testScreen=null;
            testing=false;
            if(cpu!=null)try{if(cpu.isHeld())cpu.release();}catch(RuntimeException ignored){}
        }
    }
}
