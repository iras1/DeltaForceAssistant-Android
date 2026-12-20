package local.delta.collector;

import android.content.Context;
import android.content.ComponentName;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.os.Build;
import android.os.IBinder;
import android.os.ParcelFileDescriptor;
import android.view.Surface;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.util.Arrays;
import java.util.regex.Pattern;
import java.util.concurrent.*;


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
    private boolean selectedClone;
    private String activeEntry="",activeUser="";
    private static String currentUser()throws Exception{
        String id=command("/system/bin/am","get-current-user");
        if(!id.matches("[0-9]+"))throw new IllegalStateException("无法确认当前用户");
        return id;
    }
    private String targetUser(String entry)throws Exception{
        String user=Pinky.user(entry);
        if(entry.contains("@") && (!user.matches("[1-9][0-9]{0,8}") ||
                !Arrays.asList(cloneLaunchers()).contains(entry)))
            throw new IllegalArgumentException("无法确认所选分身，请重新选择");
        return user.isEmpty()?currentUser():user;
    }
    private static String optional(String... args){
        try{return command(args);}catch(Exception unavailable){return "";}
    }
    @Override public String[] cloneLaunchers(){
        if(!ownClient())throw new SecurityException();
        String list=optional("/system/bin/pm","list","users")+"\n"+optional("/system/bin/cmd","user","list","-v");
        if(Pinky.users(list,"").isEmpty())return new String[0];
        String owners=optional("/system/bin/sh","-c","dumpsys device_policy | grep 'Profile Owner'");
        java.util.Map<String,java.util.List<String>> apps=new java.util.TreeMap<>();
        String current=optional("/system/bin/am","get-current-user");
        for(int id:Pinky.users(list,owners)){
            if(String.valueOf(id).equals(current))continue;
            String out=optional("/system/bin/cmd","package","query-activities","--components","--user",String.valueOf(id),
                "-a","android.intent.action.MAIN","-c","android.intent.category.LAUNCHER");
            Pinky.launchers(apps,id,out);
        }
        java.util.List<String> entries=new java.util.ArrayList<>();
        for(java.util.List<String> group:apps.values())entries.addAll(group);
        return entries.toArray(new String[0]);
    }
    private IPicker picker;
    private int ordinal,expectedCount;
    @Override public synchronized String launchPicker(Surface target,String entry,int position,int expected,IPicker callback){
        if(!ownClient()||callback==null||position<0||expected>99||position>expected||(position==0)!=(expected==0))throw new SecurityException();
        picker=callback;ordinal=position;expectedCount=expected;
        try{return target==null?launchNative(entry):launch(target,entry);}
        finally{picker=null;ordinal=0;expectedCount=0;}
    }

    private String startGame(ComponentName game,String user,String display,Object token)throws Exception{
        checkLaunch(token);
        if(picker==null||!GuidePolicy.GAME.equals(game.getPackageName())){
            command(Pinky.start(user,display,game.flattenToString()));return user;
        }
        if(!picker.open(Integer.parseInt(display)))throw new IllegalArgumentException(SystemPicker.UNSUPPORTED);
        // A single system entry needs no chooser observation.
        if(expectedCount==1)return user;
        long identity=android.os.Binder.clearCallingIdentity();
        try{
            SystemPicker.afterStart(display,ordinal,expectedCount,picker,()->{
                checkLaunch(token);
                if(!picker.asBinder().isBinderAlive())throw new IllegalArgumentException("选择会话已断开");
            });
            // A chooser ordinal is not an Android user ID.
            return "";
        }
        finally{android.os.Binder.restoreCallingIdentity(identity);}
    }
    private volatile Object generation=new Object();
    private void checkLaunch(Object token){
        if(generation!=token)throw new IllegalArgumentException("启动已取消");
    }
    private final long created=ScopedLogcat.startup();
    private volatile ScopedLogcat.Remote diagnostics;

    @Override public synchronized ParcelFileDescriptor beginDiagnosticLog(IBinder owner,long notBefore){
        if(!ownClient() || owner==null)throw new SecurityException("Only the assistant can read its service logs");
        endLogs();
        ParcelFileDescriptor[] endpoints=null;
        try{
            endpoints=ParcelFileDescriptor.createPipe();
            ScopedLogcat.Remote next=new ScopedLogcat.Remote(owner,endpoints[1],Math.max(created,notBefore));
            owner.linkToDeath(next,0);
            diagnostics=next;
            next.capture.start();
            android.util.Log.i("DeltaDiag","service.connect");
            return endpoints[0];
        }catch(Exception e){
            endLogs();
            if(endpoints!=null)for(ParcelFileDescriptor fd:endpoints)try{fd.close();}catch(java.io.IOException ignored){}
            return null;
        }
    }
    @Override public synchronized void endDiagnosticLog(IBinder owner){
        if(!ownClient())throw new SecurityException("Controller required");
        if(diagnostics!=null && diagnostics.owner.equals(owner))endLogs();
    }
    synchronized void endLogs(){
        ScopedLogcat.Remote prior=diagnostics;
        diagnostics=null;
        if(prior!=null){
            android.util.Log.i("DeltaDiag","service.disconnect");
            prior.capture.stop();
        }
    }

    private final PatrolTimer patrolTimer;
    public ScreenService(Context context) { this.context = context; patrolTimer=new PatrolTimer(context); }
    @Override public boolean scheduleWake(IBinder owner,String token,long elapsed,long wall){
        if(!ownClient())throw new SecurityException();
        return patrolTimer.arm(owner,token,elapsed,wall);
    }
    @Override public void cancelWake(String token){
        if(!ownClient())throw new SecurityException();
        patrolTimer.cancel(token);
    }
    private final GameAudio gameSound=new GameAudio();
    @Override public int gameAudio(IBinder owner,boolean enable){
        if(!ownClient())throw new SecurityException("Not the controller");
        long identity=android.os.Binder.clearCallingIdentity();
        try{
            if(!enable)return gameSound.stop(owner);
            String user;
            synchronized(this){
                if(activeComponent==null || !GuidePolicy.GAME.equals(activeComponent.getPackageName()))
                    return GameGain.WAIT;
                user=activeUser;
            }
            return gameSound.tick(context,owner,user);
        }finally{android.os.Binder.restoreCallingIdentity(identity);}
    }
    void shutdownTimer(){gameSound.clear();patrolTimer.cancel(null);}

    // Only the owning application may use the privileged Root binder.
    @Override public boolean onTransact(int code, android.os.Parcel data, android.os.Parcel reply,
                                        int flags) throws android.os.RemoteException {
        if (context instanceof RootScreenService && code >= FIRST_CALL_TRANSACTION
                && code <= LAST_CALL_TRANSACTION && !ownClient())
            throw new SecurityException("Caller is not the controller");
        ScopedLogcat.Remote log=diagnostics;
        boolean report=log!=null && !log.ended && code>=1 && code<=19 && (code<7 || code>12);
        long since=report?android.os.SystemClock.elapsedRealtime():0;
        boolean ok=false;
        try{ok=super.onTransact(code,data,reply,flags);return ok;}
        finally{
            if(report)android.util.Log.i("DeltaDiag","binder code="+code+" ok="+ok+
                    " ms="+(android.os.SystemClock.elapsedRealtime()-since));
        }
    }

    private static ComponentName parseComponent(String value) {
        ComponentName component = value == null ? null : ComponentName.unflattenFromString(Pinky.component(value));
        if (component == null
                || !PACKAGE_NAME.matcher(component.getPackageName()).matches()
                || !CLASS_NAME.matcher(component.getClassName()).matches()) {
            throw new IllegalArgumentException("无效启动入口");
        }
        return component;
    }

    static String command(String... args) throws Exception {
        Process p = new ProcessBuilder(args).redirectErrorStream(true).start();
        StringBuilder output = new StringBuilder();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream()))) {
            String line;
            while ((line = r.readLine()) != null) output.append(line).append('\n');
        }
        String message = output.toString().trim();
        if (p.waitFor() != 0 || (args.length>1 && "/system/bin/am".equals(args[0]) && "start".equals(args[1]) && LaunchCheck.startFailed(message)) || message.contains("Error:") || message.contains("Exception"))
            throw new IllegalStateException(message.isEmpty() ? Arrays.toString(args) : message);
        return message;
    }

    private volatile NativeScreen foreground;
    @Override public void cancelNative(){
        // This Binder entry must stay outside the synchronized launch methods.
        generation=new Object();
        cancelForeground();
    }
    private void cancelForeground(){
        NativeScreen n=foreground;
        if(n!=null)n.cancel();
    }
    @Override public synchronized String launchNative(String value){
        Object token=generation;
        try{
            ComponentName game=parseComponent(value);
            String pkg=game.getPackageName();
            String user=targetUser(value);
            if(pkg.equals("local.delta.collector") || pkg.equals("com.android.shell"))return "请选择游戏";
            closeScreen();
            user=startGame(game,user,"0",token);
            checkLaunch(token);
            activeComponent=game;activeUser=user;activeEntry=value;
            foreground=new NativeScreen();
            return "";
        }catch(IllegalArgumentException e){return e.getMessage();}
        catch(Exception e){return "无法启动原生屏，请检查授权和游戏入口";}
    }
    @Override public synchronized android.graphics.Bitmap nativeFrame(long[] stamp){
        return foreground==null?null:foreground.frame(stamp);
    }
    @Override public synchronized String nativeRecipeScroll(long token,int x,int y,int ey,int ms){
        return foreground==null?"原生屏已关闭":foreground.gesture(token,x,y,x,ey,ms,true);
    }
    @Override public synchronized String nativeGesture(long token,int x,int y,int ex,int ey,int ms){
        return foreground==null?"原生屏已关闭":foreground.gesture(token,x,y,ex,ey,ms);
    }
    @Override public synchronized String launch(Surface target, String pkg) {
        return launchInternal(target,pkg,null);
    }
    @Override public synchronized String[] launchForDebug(Surface target,String pkg){
        StringBuilder trace=new StringBuilder("remote uid=").append(android.os.Process.myUid())
                .append(" validSurface=").append(target!=null && target.isValid());
        String result=launchInternal(target,pkg,trace);
        return new String[]{result,trace.toString()};
    }
    // Only on a fresh untrusted display, before any game activity has been launched.
    private String prepareFocus(android.view.Display screen){
        int id=screen.getDisplayId();
        if(id<=0 || (screen.getFlags() & (1<<7))!=0)return "notNeeded";
        String owner=DisplayPrimer.class.getPackage().getName();
        String target=owner+"/.DisplayPrimer";
        String number=Integer.toString(id);
        try{
            String start=command("/system/bin/am","start","-W","--user","current","--display",number,
                    "-n",target,"--ei","targetDisplay",number);
            if(!start.contains("Status: ok") || !screen.isValid())return "notReady";
            // Wait for the input window, not just the activity launch acknowledgement.
            String full=owner+"/"+owner+".DisplayPrimer";
            long deadline=android.os.SystemClock.elapsedRealtime()+4500;
            Thread.sleep(450);
            for(int attempt=0;attempt<4 && screen.isValid();attempt++){
                boolean ready=false;
                String windows=command("/system/bin/dumpsys","-t","1","window","windows");
                for(String block:windows.split("Window #")){
                    String header=block.substring(0,Math.max(0,block.indexOf('\n')));
                    if(!header.contains(full) && !header.contains(target))continue;
                    if(block.contains("mDisplayId="+number+" ") && block.contains("mHasSurface=true")
                            && block.contains("isOnScreen=true")){ready=true;break;}
                }
                if(!screen.isValid() || android.os.SystemClock.elapsedRealtime()>deadline)break;
                if(ready){
                    command("/system/bin/input","-d",number,"tap","640","360");
                    Thread.sleep(160);
                    String displays=command("/system/bin/dumpsys","-t","1","window","displays");
                    for(String line:displays.split("\n")){
                        if(line.contains("mCurrentFocus=") && (line.contains(full)||line.contains(target)))
                            return "confirmed attempt="+(attempt+1);
                    }
                }
                Thread.sleep(220);
            }
            return "unconfirmed";
        }catch(Exception error){return "unavailable "+error.getClass().getSimpleName();}
    }
    private String launchInternal(Surface target,String pkg,StringBuilder trace){
        Object token=generation;
        closeScreen();
        surface = target;
        try {
            ComponentName component = parseComponent(pkg);
            String user=targetUser(pkg);
            Context shell;
            try{shell=context.createPackageContext("com.android.shell",0);}
            catch(android.content.pm.PackageManager.NameNotFoundException missing){
                if(trace!=null)trace.append("\n  shell.context=unavailable");
                throw new IllegalArgumentException(android.os.Process.myUid()==0
                    ?"Root 服务无法访问系统 Shell 组件，请切换 Shizuku 后重试"
                    :"控制服务无法访问系统 Shell 组件，请检查当前系统用户和服务授权");
            }
            DisplayManager dm = shell.getSystemService(DisplayManager.class);
            if(trace!=null)trace.append("\n  create.uid=").append(android.os.Process.myUid())
                    .append(" context=").append(shell.getPackageName());
            ScreenCompat.Result<VirtualDisplay> created = ScreenCompat.create(Build.VERSION.SDK_INT, (flags, matchRefresh) -> {
                if(trace!=null)trace.append("\n  create flags=0x").append(Integer.toHexString(flags)).append(" matchHz=").append(matchRefresh);
                try{
                if (matchRefresh && Build.VERSION.SDK_INT >= 34) {
                    android.view.Display physical = dm.getDisplay(android.view.Display.DEFAULT_DISPLAY);
                    if (physical != null) {
                        if(trace!=null)trace.append(" Hz=").append(physical.getMode().getRefreshRate());
                        android.hardware.display.VirtualDisplayConfig config =
                                new android.hardware.display.VirtualDisplayConfig.Builder("DeltaCollector", 1280, 720, 240)
                                        .setSurface(surface).setFlags(flags)
                                        .setRequestedRefreshRate(physical.getMode().getRefreshRate()).build();
                        return dm.createVirtualDisplay(config);
                    }
                }
                return dm.createVirtualDisplay("DeltaCollector", 1280, 720, 240, surface, flags);
                }catch(RuntimeException e){
                    if(trace!=null)trace.append(" rejected ").append(DebugStore.trace(e));
                    throw e;
                }
            });
            display = created.display;
            android.view.Display screen = display.getDisplay();
            if (screen == null || !screen.isValid() || screen.getDisplayId() <= 0)
                throw new IllegalStateException("系统未返回有效的虚拟屏");
            String id = String.valueOf(screen.getDisplayId());
            String mode = session.start(shell, screen, created.mode);
            if(trace!=null)trace.append("\n  display id=").append(id).append(" mode=").append(mode)
                    .append(" actualFlags=0x").append(Integer.toHexString(screen.getFlags()))
                    .append(" group=").append(session.groupId).append(" state=").append(screen.getState())
                    .append(" rotation=").append(screen.getRotation()).append(" size=").append(screen.getWidth())
                    .append("x").append(screen.getHeight()).append(" Hz=").append(screen.getRefreshRate());
            android.util.Log.i("DeltaControl", "虚拟屏 " + id + " · " + mode
                    + " flags=0x" + Integer.toHexString(screen.getFlags()));
            String focus=prepareFocus(screen);
            android.util.Log.i("DeltaControl","display focus "+focus);
            if(trace!=null)trace.append("\n  display.primer=").append(focus);
            checkLaunch(token);
            user=startGame(component,user,id,token);
            checkLaunch(token);
            activeComponent = component;activeUser=user;activeEntry=pkg;
            selectedClone=(picker!=null && expectedCount>1) || !Pinky.user(pkg).isEmpty();
            if(trace!=null)trace.append("\n  launch.accepted");
            return ScreenCompat.SUCCESS + mode;
        } catch (Exception e) {
            if(e instanceof IllegalArgumentException){closeScreen();return e.getMessage();}
            String stage = display == null ? "创建虚拟屏失败" : "虚拟屏已创建，启动游戏失败";
            if(trace!=null)trace.append("\n  ").append(stage).append(' ').append(DebugStore.trace(e));
            boolean mismatch=display==null && ScreenCompat.packageMismatch(e);
            closeScreen();
            if(mismatch)return "创建虚拟屏失败，系统拒绝了控制进程的包名校验（UID "+android.os.Process.myUid()+"）。请尝试通过无线调试或电脑 ADB 启动 Shizuku，或选择原生屏。";
            return stage + " · " + e;
        }
    }

    // Diagnostic only. Neither capture nor dispatch invokes this method.
    @Override public synchronized int virtualStartupFocus(){
        if(display==null || activeComponent==null)return StartupFocus.WRONG_USER;
        java.util.regex.Matcher f=SystemPicker.focus(String.valueOf(display.getDisplay().getDisplayId()));
        return StartupFocus.classify(activeComponent.getPackageName(),activeUser,
            f==null?null:f.group(3),f==null?null:f.group(2),selectedClone);
    }

    @Override public synchronized String gesture(int x, int y, int endX, int endY, int ms) {
        try {
            if (display == null) return "虚拟屏已关闭";
            if (Math.min(x,endX)<0 || Math.max(x,endX)>=1280 || Math.min(y,endY)<0 || Math.max(y,endY)>=720) return "坐标越界";
            String id = Integer.toString(display.getDisplay().getDisplayId());
            if(activeComponent==null)return "游戏未启动";
            Object ticket=generation;
            checkLaunch(ticket);
            if (ms == 0) command("/system/bin/input","-d",id,"tap",""+x,""+y);
            else command("/system/bin/input","-d",id,"swipe",""+x,""+y,""+endX,""+endY,""+Math.min(2000,Math.max(1,ms)));
            return "";
        } catch (Exception e) { return e.toString(); }
    }

    @Override public String gameProbe(){
        final VirtualDisplay current;
        final String pkg;
        final int id;
        synchronized(this){
            if(display==null || activeComponent==null)return "game.probe inactive";
            current=display;
            pkg=activeComponent.getPackageName();
            id=current.getDisplay().getDisplayId();
        }
        String result=new GameProbe(pkg).sample(id);
        synchronized(this){
            if(current!=display)return "game.probe displayChanged";
            return result+" displayState="+current.getDisplay().getState()+" surfaceValid="+(surface!=null && surface.isValid());
        }
    }

    @Override public synchronized void closeScreen() {
        gameSound.clear();
        cancelForeground();foreground=null;
        session.stop();
        activeComponent = null;activeEntry="";activeUser="";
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
        if (activeComponent != null && !value.equals(activeEntry)) {
            return "无效启动入口：当前虚拟屏的游戏与所选入口不一致";
        }

        try {
            String user=activeComponent!=null?activeUser:
                    GuidePolicy.GAME.equals(packageName) && Pinky.user(value).isEmpty()?"":targetUser(value);
            if(user.isEmpty()){
                // A system chooser can select a profile without providing its user ID.
                command("/system/bin/am","force-stop",packageName);
                return "";
            }
            String launchers = command("/system/bin/cmd", "package", "query-activities",
                    "--components", "--user", user, "-a", "android.intent.action.MAIN",
                    "-c", "android.intent.category.LAUNCHER", "-p", packageName);
            boolean isLauncher = Arrays.stream(launchers.split("\\R"))
                    .map(String::trim)
                    .map(ComponentName::unflattenFromString)
                    .anyMatch(component::equals);
            if (!isLauncher) return "当前用户下找不到所选游戏的桌面入口";

            command("/system/bin/am", "force-stop", "--user", user, packageName);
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
    @Override public synchronized boolean fillGameEditor(boolean primary,byte[] value){
        if(value==null)return false;
        try{
            if(!ownClient() || value.length==0 || (primary?foreground==null:display==null))return false;
            long identity=android.os.Binder.clearCallingIdentity();
            // Disconnect under the same service identity that registered UiAutomation.
            try(SystemPicker picker=new SystemPicker()){
                return picker.fillEditor(primary?0:display.getDisplay().getDisplayId(),value);
            }
            finally{android.os.Binder.restoreCallingIdentity(identity);}
        }catch(Exception unavailable){return false;}
        finally{java.util.Arrays.fill(value,(byte)0);}
    }
    private volatile boolean cancelledUnlock;
    private boolean ownClient() {
        try{return android.os.Binder.getCallingUid()==context.getPackageManager().getPackageUid("local.delta.collector",0);}
        catch(Exception e){return false;}
    }
    @Override public int configureHelpers(int requested){
        if(!ownClient())throw new SecurityException("Only the assistant can configure its own permissions");
        int uid=android.os.Binder.getCallingUid();
        long identity=android.os.Binder.clearCallingIdentity();
        try{return configureOwnHelpers(requested,uid);}
        finally{android.os.Binder.restoreCallingIdentity(identity);}
    }
    private int configureOwnHelpers(int requested,int uid){
        int user=uid/100000;
        HelperSetup.Command write=argv->helperCommand(argv)!=null;
        int basic=(requested&HelperSetup.READ_ONLY)!=0?0:HelperSetup.apply(Build.VERSION.SDK_INT,user,requested,write);
        boolean mi=false;
        HelperSetup.VendorOps ops=null;
        if((requested&HelperSetup.VENDOR)!=0 && AutoStartTargets.xiaomi(Build.MANUFACTURER,Build.BRAND)){
            mi=!optional("/system/bin/getprop","ro.mi.os.version.name").isEmpty()
                    || !optional("/system/bin/getprop","ro.miui.ui.version.name").isEmpty();
            if(mi)try{ops=new VendorAppOps(uid);}
            catch(Exception unavailable){android.util.Log.i("DeltaHelpers","AppOps command fallback");}
        }
        return basic|HelperSetup.background(user,mi,requested,ScreenService::helperCommand,write,ops);
    }
    private static String helperCommand(String... args)throws Exception{
        Process child=new ProcessBuilder(args).redirectErrorStream(true).start();
        try{
            if(!child.waitFor(2500,TimeUnit.MILLISECONDS) || child.exitValue()!=0)return null;
            try(BufferedReader r=new BufferedReader(new InputStreamReader(child.getInputStream()))){
                StringBuilder out=new StringBuilder();
                for(String row;(row=r.readLine())!=null;){
                    if(out.length()+row.length()>4096)return null;
                    out.append(row).append('\n');
                }
                return out.toString();
            }
        }finally{
            if(child.isAlive())child.destroyForcibly();
            child.getInputStream().close();
            child.getOutputStream().close();
            child.getErrorStream().close();
        }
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
    @Override public void destroy() { shutdownTimer(); endLogs(); closeScreen(); System.exit(0); }
}
