package local.delta.collector;

import android.app.Instrumentation;
import android.app.KeyguardManager;
import android.content.Context;
import android.graphics.Point;
import android.hardware.display.DisplayManager;
import android.os.PowerManager;
import android.os.SystemClock;
import android.view.*;
import java.io.*;
import java.util.function.BooleanSupplier;

/** A single, explicitly configured attempt through Android's normal lock screen. */
final class UnlockSession {
    private final Instrumentation input=new Instrumentation();
    private final BooleanSupplier cancelled;
    private final KeyguardManager guard;
    private final PowerManager power;
    private final Display screen;
    UnlockSession(Context shell,BooleanSupplier cancelled){
        guard=shell.getSystemService(KeyguardManager.class);
        power=shell.getSystemService(PowerManager.class);
        screen=shell.getSystemService(DisplayManager.class).getDisplay(Display.DEFAULT_DISPLAY);
        this.cancelled=cancelled;
    }
    boolean locked(){return guard.isDeviceLocked() && guard.isKeyguardLocked() && guard.isDeviceSecure();}
    boolean awaitScreen()throws Exception{
        for(int i=0;i<50 && !power.isInteractive();i++)Thread.sleep(100);
        return power.isInteractive();
    }
    boolean awaitUnlocked()throws Exception{
        for(int i=0;i<50 && !cancelled.getAsBoolean();i++){
            if(power.isInteractive() && !guard.isDeviceLocked() && !guard.isKeyguardLocked())return true;
            Thread.sleep(100);
        }
        return false;
    }
    private boolean safe(){return !cancelled.getAsBoolean() && power.isInteractive() && locked();}
    private boolean lockScreenFocused()throws Exception{
        if(!safe())return false;
        Process process=new ProcessBuilder("/system/bin/dumpsys","-t","2","window","displays").start();
        try(BufferedReader in=new BufferedReader(new InputStreamReader(process.getInputStream()))){
            String line;
            while((line=in.readLine())!=null){
                if(!line.contains("mCurrentFocus="))continue;
                return (line.contains("NotificationShade") || line.contains("StatusBar")
                        || line.contains("Keyguard") || line.contains("Bouncer")) && safe();
            }
            return false;
        }finally{process.destroy();}
    }
    void enterPin(byte[] digits)throws Exception{
        if(digits.length<4 || digits.length>16)throw new IOException();
        for(byte digit:digits)if(digit<0 || digit>9)throw new IOException();
        Thread.sleep(1300);
        for(byte digit:digits){
            if(!lockScreenFocused())return;
            input.sendKeyDownUpSync(KeyEvent.KEYCODE_0+digit);
            Thread.sleep(85);
        }
        Thread.sleep(480);
        if(lockScreenFocused())input.sendKeyDownUpSync(KeyEvent.KEYCODE_ENTER);
    }
}
