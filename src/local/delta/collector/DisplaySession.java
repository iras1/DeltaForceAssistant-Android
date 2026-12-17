package local.delta.collector;

import android.content.Context;
import android.os.Build;
import android.os.PowerManager;
import android.os.SystemClock;
import android.util.Log;
import android.view.Display;
import java.lang.reflect.Method;
import java.util.Timer;
import java.util.TimerTask;

/** Optional system capabilities. Never fall back to changing the physical display. */
final class DisplaySession {
    private static final String TAG="DeltaControl";
    private Timer activity;
    int groupId=-1;

    private static int group(int id) {
        try {
            Class<?> manager=Class.forName("android.hardware.display.DisplayManagerGlobal");
            Object instance=manager.getMethod("getInstance").invoke(null);
            Object info=manager.getMethod("getDisplayInfo",int.class).invoke(instance,id);
            return info.getClass().getField("displayGroupId").getInt(info);
        } catch (ReflectiveOperationException | RuntimeException e) {
            Log.d(TAG,"Display group unavailable",e);
            return -1;
        }
    }

    private static void configureWindow(Display screen) {
        int id=screen.getDisplayId();
        if(id<=0 || Build.VERSION.SDK_INT<31)return;
        try {
            Object wm=Class.forName("android.view.WindowManagerGlobal")
                    .getMethod("getWindowManagerService").invoke(null);
            Class<?> api=Class.forName("android.view.IWindowManager");
            if(screen.getRotation()!=0){
                try {
                    api.getMethod("freezeDisplayRotation",int.class,int.class,String.class)
                            .invoke(wm,id,0,"DeltaCollector");
                } catch (NoSuchMethodException older) {
                    api.getMethod("freezeDisplayRotation",int.class,int.class).invoke(wm,id,0);
                }
            }
            api.getMethod("setDisplayImePolicy",int.class,int.class).invoke(wm,id,2);
        } catch (ReflectiveOperationException | RuntimeException e) {
            Log.d(TAG,"Optional virtual display window settings unavailable",e);
        }
    }

    String start(Context shell,Display screen,String requested) {
        configureWindow(screen);
        String mode=ScreenCompat.effectiveMode(requested,screen.getFlags());
        if(!ScreenCompat.STANDARD.equals(mode))return mode;
        int id=screen.getDisplayId();
        groupId=group(id);
        Log.i(TAG,"Virtual display "+id+" group="+groupId);
        if(groupId<=0)return ScreenCompat.BASIC+"（未确认独立显示组）";
        try {
            Context scoped=shell.createDisplayContext(screen);
            PowerManager power=scoped.getSystemService(PowerManager.class);
            Method notifyActivity=PowerManager.class.getMethod("userActivity",long.class,int.class,int.class);
            activity=new Timer("DeltaDisplayActivity",true);
            activity.schedule(new TimerTask(){
                @Override public void run(){
                    try {
                        if(!screen.isValid()){cancel();return;}
                        if(screen.getState()==Display.STATE_ON)
                            notifyActivity.invoke(power,SystemClock.uptimeMillis(),0,0);
                    } catch (ReflectiveOperationException | RuntimeException e) {
                        Log.w(TAG,"Virtual display activity unavailable",e);
                        cancel();
                    }
                }
            },0L,4000L);
        } catch (ReflectiveOperationException | RuntimeException e) {
            Log.w(TAG,"Display keep-alive unavailable",e);
            stop();
        }
        return mode;
    }

    void stop(){
        groupId=-1;
        if(activity!=null){activity.cancel();activity=null;}
    }
}
