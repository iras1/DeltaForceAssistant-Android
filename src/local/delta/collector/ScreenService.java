package local.delta.collector;

import android.content.Context;
import android.content.ComponentName;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.os.Build;
import android.view.Surface;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.util.Arrays;
import java.util.regex.Pattern;

public class ScreenService extends IScreen.Stub {
    private static final Pattern PACKAGE_NAME =
            Pattern.compile("[A-Za-z][A-Za-z0-9_]*(?:\\.[A-Za-z][A-Za-z0-9_]*)+");
    private static final Pattern CLASS_NAME =
            Pattern.compile("[A-Za-z_$][A-Za-z0-9_$]*(?:\\.[A-Za-z_$][A-Za-z0-9_$]*)*");
    private final Context context;
    private VirtualDisplay display;
    private final DisplaySession session = new DisplaySession();
    private Surface surface;
    private ComponentName activeComponent;

    public ScreenService(Context context) { this.context = context; }

    // Only the owning application may use the privileged Root binder.
    @Override public boolean onTransact(int code, android.os.Parcel data, android.os.Parcel reply,
                                        int flags) throws android.os.RemoteException {
        if (context instanceof RootScreenService && code >= FIRST_CALL_TRANSACTION
                && code <= LAST_CALL_TRANSACTION && !ownClient())
            throw new SecurityException("Caller is not the controller");
        return super.onTransact(code, data, reply, flags);
    }

    private static ComponentName parseComponent(String value) {
        ComponentName component = value == null ? null : ComponentName.unflattenFromString(value);
        if (component == null
                || !PACKAGE_NAME.matcher(component.getPackageName()).matches()
                || !CLASS_NAME.matcher(component.getClassName()).matches()) {
            throw new IllegalArgumentException("无效启动入口");
        }
        return component;
    }

    private static String command(String... args) throws Exception {
        Process p = new ProcessBuilder(args).redirectErrorStream(true).start();
        StringBuilder output = new StringBuilder();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream()))) {
            String line;
            while ((line = r.readLine()) != null) output.append(line).append('\n');
        }
        String message = output.toString().trim();
        if (p.waitFor() != 0 || message.contains("Error:") || message.contains("Exception"))
            throw new IllegalStateException(message.isEmpty() ? Arrays.toString(args) : message);
        return message;
    }

    @Override public synchronized String launch(Surface target, String pkg) {
        closeScreen();
        surface = target;
        try {
            ComponentName component = parseComponent(pkg);
            Context shell = context.createPackageContext("com.android.shell", 0);
            DisplayManager dm = shell.getSystemService(DisplayManager.class);
            ScreenCompat.Result<VirtualDisplay> created = ScreenCompat.create(Build.VERSION.SDK_INT, (flags, matchRefresh) -> {
                if (matchRefresh && Build.VERSION.SDK_INT >= 34) {
                    android.view.Display physical = dm.getDisplay(android.view.Display.DEFAULT_DISPLAY);
                    if (physical != null) {
                        android.hardware.display.VirtualDisplayConfig config =
                                new android.hardware.display.VirtualDisplayConfig.Builder("DeltaCollector", 1280, 720, 240)
                                        .setSurface(surface).setFlags(flags)
                                        .setRequestedRefreshRate(physical.getMode().getRefreshRate()).build();
                        return dm.createVirtualDisplay(config);
                    }
                }
                return dm.createVirtualDisplay("DeltaCollector", 1280, 720, 240, surface, flags);
            });
            display = created.display;
            android.view.Display screen = display.getDisplay();
            if (screen == null || !screen.isValid() || screen.getDisplayId() <= 0)
                throw new IllegalStateException("系统未返回有效的虚拟屏");
            String id = String.valueOf(screen.getDisplayId());
            String mode = session.start(shell, screen, created.mode);
            android.util.Log.i("DeltaControl", "虚拟屏 " + id + " · " + mode
                    + " flags=0x" + Integer.toHexString(screen.getFlags()));
            command("/system/bin/am","start","--user","current","--display",id,"-a","android.intent.action.MAIN",
                    "-c","android.intent.category.LAUNCHER","-n",component.flattenToString());
            activeComponent = component;
            return ScreenCompat.SUCCESS + mode;
        } catch (Exception e) {
            String stage = display == null ? "创建虚拟屏失败" : "虚拟屏已创建，启动游戏失败";
            closeScreen();
            return stage + " · " + e;
        }
    }

    @Override public synchronized String gesture(int x, int y, int endX, int endY, int ms) {
        try {
            if (display == null) return "虚拟屏已关闭";
            if (Math.min(x,endX)<0 || Math.max(x,endX)>=1280 || Math.min(y,endY)<0 || Math.max(y,endY)>=720) return "坐标越界";
            String id = Integer.toString(display.getDisplay().getDisplayId());
            if (ms == 0) command("/system/bin/input","-d",id,"tap",""+x,""+y);
            else command("/system/bin/input","-d",id,"swipe",""+x,""+y,""+endX,""+endY,""+Math.min(2000,Math.max(1,ms)));
            return "";
        } catch (Exception e) { return e.toString(); }
    }

    @Override public synchronized void closeScreen() {
        session.stop();
        activeComponent = null;
        if (display != null) { display.release(); display = null; }
        if (surface != null) { surface.release(); surface = null; }
    }

    @Override public synchronized String closeScreenAndStopGame(String value) {
        ComponentName component;
        try {
            component = parseComponent(value);
        } catch (IllegalArgumentException e) {
            return e.getMessage();
        }

        String packageName = component.getPackageName();
        if ("local.delta.collector".equals(packageName) || "com.android.shell".equals(packageName)) {
            return "无效启动入口：请选择要结束的游戏";
        }
        if (display != null && !component.equals(activeComponent)) {
            return "无效启动入口：当前虚拟屏的游戏与所选入口不一致";
        }

        try {
            String launchers = command("/system/bin/cmd", "package", "query-activities",
                    "--components", "--user", "current", "-a", "android.intent.action.MAIN",
                    "-c", "android.intent.category.LAUNCHER", "-p", packageName);
            boolean isLauncher = Arrays.stream(launchers.split("\\R"))
                    .map(String::trim)
                    .map(ComponentName::unflattenFromString)
                    .anyMatch(component::equals);
            if (!isLauncher) return "当前用户下找不到所选游戏的桌面入口";

            command("/system/bin/am", "force-stop", "--user", "current", packageName);
            return "";
        } catch (Exception e) {
            return "结束游戏失败：" + e;
        } finally {
            try {
                closeScreen();
            } catch (Exception e) {
                return "关闭虚拟屏失败：" + e;
            }
        }
    }

    @Override public synchronized String wakeForPatrol(boolean dismiss) {
        try {
            Context shell=context.createPackageContext("com.android.shell",0);
            android.os.PowerManager power=shell.getSystemService(android.os.PowerManager.class);
            if(!power.isInteractive())command("/system/bin/input","-d","0","keyevent","KEYCODE_WAKEUP");
            if(!dismiss)return "";
            android.app.KeyguardManager guard=shell.getSystemService(android.app.KeyguardManager.class);
            if(guard==null)return "无法读取系统锁屏状态";
            if(!guard.isKeyguardLocked())return "";
            if(guard.isDeviceSecure() && guard.isDeviceLocked())return "请完成系统身份验证";
            command("/system/bin/wm","dismiss-keyguard");
            return "";
        }catch(Exception error){return "系统未解除锁屏";}
    }
    private volatile boolean cancelledUnlock;
    private boolean ownClient() {
        try{return android.os.Binder.getCallingUid()==context.getPackageManager().getPackageUid("local.delta.collector",0);}
        catch(Exception e){return false;}
    }
    @Override public boolean sleepScreen(){
        if(!ownClient())return false;
        try{
            command("/system/bin/input","-d","0","keyevent","KEYCODE_SLEEP");
            return true;
        }catch(Exception ignored){return false;}
    }
    @Override public void cancelUnlock(){ if(ownClient())cancelledUnlock=true; }

    @Override public synchronized String submitUnlock(int method,byte[] value){
        if(!ownClient() || value==null)return "解锁服务不可用";
        cancelledUnlock=false;
        try{
            Context shell=context.createPackageContext("com.android.shell",0);
            UnlockSession session=new UnlockSession(shell,()->cancelledUnlock);
            if(!session.awaitScreen())return "屏幕未点亮";
            if(!session.locked())return "";
            if(method==WakeSecret.PIN){
                command("/system/bin/wm","dismiss-keyguard");
                session.enterPin(value);
            }else if(method==WakeSecret.GESTURE){
                String problem=GestureUnlock.replay(shell,value,()->cancelledUnlock);
                if(!problem.isEmpty())return problem;
            }else return "请重新选择解锁方式";
            return session.awaitUnlocked()?"":"未确认解锁，请手动验证，已停止自动输入";
        }catch(Exception | LinkageError ignored){return "系统未接受解锁操作，请手动验证";}
        finally{Arrays.fill(value,(byte)0);}
    }
    @Override public String startGestureRecord(){
        if(!ownClient())return "解锁服务不可用";
        try{return GestureUnlock.start(context.createPackageContext("com.android.shell",0));}
        catch(Exception | LinkageError error){return "录制服务不可用";}
    }
    @Override public String gestureRecordStatus(){
        if(!ownClient())return GestureUnlock.IDLE;
        String state=GestureUnlock.status();
        if(!GestureUnlock.IDLE.equals(state) && !GestureUnlock.RECORDING.equals(state)
                && !GestureUnlock.DONE.equals(state))GestureUnlock.acknowledge();
        return state;
    }
    @Override public byte[] takeGestureRecord(){return ownClient()?GestureUnlock.take():null;}
    @Override public void cancelGestureRecord(){ if(ownClient())GestureUnlock.cancel(); }
    @Override public void destroy() { closeScreen(); System.exit(0); }
}
