// Local Delta Assistant adapter, 2026-12-21. Delegate primary and virtual display
// ownership, capture and teardown to the service's Maa ScreenManager.
package local.delta.collector;

import android.content.Context;
import android.content.ComponentName;
import com.aliothmoon.maafw.remote.internal.ActivityUtils;
import com.aliothmoon.maafw.remote.internal.PrimaryDisplayManager;
import com.aliothmoon.maafw.remote.internal.ScreenManager;
import com.aliothmoon.maafw.remote.internal.VirtualDisplayManager;
import android.hardware.display.VirtualDisplay;
import android.os.Build;
import android.os.IBinder;
import android.os.ParcelFileDescriptor;
import android.view.Surface;
import com.aliothmoon.maafw.remote.internal.BoundedCommand;
import java.util.function.BooleanSupplier;
import java.util.Arrays;
import java.util.regex.Pattern;
import java.util.concurrent.*;


public class ScreenService extends IScreen.Stub {
    private static final Pattern PACKAGE_NAME =
            Pattern.compile("[A-Za-z][A-Za-z0-9_]*(?:\\.[A-Za-z][A-Za-z0-9_]*)+");
    private static final Pattern CLASS_NAME =
            Pattern.compile("[A-Za-z_$][A-Za-z0-9_$]*(?:\\.[A-Za-z_$][A-Za-z0-9_$]*)*");
    private final Context context;
    private final MaaInput input;
    private VirtualDisplay display;
    private final ScreenManager screens = new ScreenManager();
    private final VirtualDisplayManager session = screens.getVirtual();
    private ComponentName activeComponent;
    private boolean selectedClone;
    private String activeUser="";
    private String activeEntry="";
    private IBinder launchOwner;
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
    @Override public synchronized String launchPicker(Surface target,String entry,int position,int expected,IPicker callback,IBinder owner){
        if(!ownClient()||callback==null||position<0||expected>99||position>expected||(position==0)!=(expected==0))throw new SecurityException();
        picker=callback;ordinal=position;expectedCount=expected;
        try{return target==null?launchNative(entry,owner):launch(target,entry,owner);}
        finally{picker=null;ordinal=0;expectedCount=0;}
    }

    private void startGame(ComponentName game,String entry,String user,int display,Object token,IBinder owner)throws Exception{
        checkLaunch(token);
        if(owner==null)throw new IllegalArgumentException("无效启动入口");
        boolean choose=picker!=null && GuidePolicy.GAME.equals(game.getPackageName());
        long identity=android.os.Binder.clearCallingIdentity();
        try{
            if(choose){
                checkLaunch(token);
                if(!picker.open(display))throw new IllegalArgumentException(SystemPicker.UNSUPPORTED);
                if(expectedCount!=1){
                    SystemPicker.afterStart(String.valueOf(display),ordinal,expectedCount,picker,()->{
                        checkLaunch(token);
                        if(!picker.asBinder().isBinderAlive())throw new IllegalArgumentException("选择会话已断开");
                    });
                    // Only a system choice with no numeric profile keeps the package-wide exit.
                    user="";
                }
            }else{
                int selected=Integer.parseInt(user);
                if(GuidePolicy.GAME.equals(game.getPackageName()) &&
                        ActivityUtils.changesDisplay(context,game,selected,display)){
                    checkLaunch(token);
                    String stopped=ActivityUtils.stopApp(game,selected,ScreenService::runCommand);
                    if(!stopped.isEmpty())throw new IllegalArgumentException(stopped);
                    checkLaunch(token);
                }
                ActivityUtils.startApp(context,game,selected,display,
                        ()->generation!=token,ScreenService::runCommand);
            }
            checkLaunch(token);
            activeComponent=game;activeUser=user;activeEntry=entry;launchOwner=owner;
            selectedClone=(choose && expectedCount>1) || !Pinky.user(entry).isEmpty();
        }finally{android.os.Binder.restoreCallingIdentity(identity);}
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
    public ScreenService(Context context) { this.context = context; input=new MaaInput(context); patrolTimer=new PatrolTimer(context); }
    @Override public boolean scheduleWake(IBinder owner,String token,long elapsed,long wall){
        if(!ownClient())throw new SecurityException();
        boolean armed=patrolTimer.arm(owner,token,elapsed,wall);
        if(armed)WakeGuard.start(context,android.os.Binder.getCallingUid()/100000,token,elapsed,wall);
        return armed;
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
        boolean report=log!=null && !log.ended && ((code>=1 && code<=19 && (code<7 || code>12))
                || (code>=TRANSACTION_launchPicker && code<=TRANSACTION_stopSelectedGame));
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
        return runCommand(null,args);
    }

    // Both display modes use this only if Maa did not submit an input event.
    static void inputCommand(BooleanSupplier current,String... args) throws Exception {
        runCommand(()->!current.getAsBoolean(),args);
    }

    private static String runCommand(BooleanSupplier cancelled,String... args) throws Exception {
        boolean launch=args.length>1 && "/system/bin/am".equals(args[0]) && "start".equals(args[1]);
        boolean input=args.length>0 && "/system/bin/input".equals(args[0]);
        long ms=launch?20_000L:input?6_000L:8_000L;
        BoundedCommand.Result r=BoundedCommand.run(args,ms,input?16*1024:8*1024*1024,cancelled);
        if(r.status!=BoundedCommand.Status.EXITED){
            if(input && !r.dispatched)throw new IllegalStateException("系统输入未发送");
            throw new IllegalStateException("系统命令"+(r.dispatched?"结果不明":"未启动")+" ("+r.status+")");
        }
        String message=r.output.trim();
        if(!r.success() || (launch && LaunchCheck.startFailed(message))
                || message.contains("Error:") || message.contains("Exception") || (input && message.contains("Permission Denial"))){
            // Keep the established permission classifier, never disclose argv, diagnostics or user data.
            if(message.contains("INJECT_EVENTS") && (message.contains("SecurityException") || message.contains("Permission Denial")))
                throw new SecurityException("SecurityException: INJECT_EVENTS permission denied");
            throw new IllegalStateException((launch?"启动应用失败":"系统命令失败")+" (exit="+r.exitCode+")");
        }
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
    @Override public synchronized String launchNative(String value,IBinder owner){
        Object token=generation;
        try{
            ComponentName game=parseComponent(value);
            String pkg=game.getPackageName();
            String user=targetUser(value);
            if(pkg.equals("local.delta.collector") || pkg.equals("com.android.shell"))return "请选择游戏";
            closeScreen();
            startGame(game,value,user,0,token,owner);
            PrimaryDisplayManager primary=screens.startPrimary(context);
            foreground=new NativeScreen(input,new NativeCapture(primary::capture,primary::stop));
            if(generation!=token){closeScreen();return "启动已取消";}
            return "";
        }catch(IllegalArgumentException e){closeScreen();return e.getMessage();}
        catch(Exception e){closeScreen();return "无法启动原生屏，请检查授权和游戏入口";}
    }
    @Override public synchronized android.graphics.Bitmap nativeFrame(long[] stamp){
        return foreground==null?null:foreground.frame(stamp);
    }
    @Override public synchronized String nativeRecipeScroll(long token,int x,int y,int ey,int ms){
        return foreground==null?"原生屏已关闭":foreground.gesture(token,x,y,x,ey,ms,true);
    }
    @Override public synchronized String warehouseDoubleTap(boolean primary,long token,int x,int y){
        if(primary)return foreground==null?"原生屏已关闭":foreground.doubleTap(token,x,y);
        Object ticket=generation;
        long started=android.os.SystemClock.elapsedRealtime();
        String first=gesture(x,y,x,y,0);
        if(!first.isEmpty())return first;
        NativeScreen.spaceTaps(started);
        if(ticket!=generation)return "整理手势中断，结果待核对";
        long next=android.os.SystemClock.elapsedRealtime();
        String second=gesture(x,y,x,y,0);
        NativeScreen.traceTaps("virtual",started,next);
        return second.isEmpty()?"":"整理手势中断，结果待核对";
    }
    @Override public synchronized String nativeGesture(long token,int x,int y,int ex,int ey,int ms){
        return foreground==null?"原生屏已关闭":foreground.gesture(token,x,y,ex,ey,ms);
    }
    @Override public synchronized String launch(Surface target, String pkg, IBinder owner) {
        return launchInternal(target,pkg,null,owner);
    }
    @Override public synchronized String[] launchForDebug(Surface target,String pkg,IBinder owner){
        StringBuilder trace=new StringBuilder("remote uid=").append(android.os.Process.myUid())
                .append(" validSurface=").append(target!=null && target.isValid());
        String result=launchInternal(target,pkg,trace,owner);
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
    private String launchInternal(Surface target,String pkg,StringBuilder trace,IBinder owner){
        Object token=generation;
        closeScreen();
        screens.prepareVirtual(target);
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
            display = screens.startVirtual(shell);
            if(trace!=null)trace.append("\n  MaaFwApp display tier=").append(session.getFlagTier())
                    .append(" flags=0x").append(Integer.toHexString(session.getRequested()));
            android.view.Display screen = display.getDisplay();
            if (screen == null || !screen.isValid() || screen.getDisplayId() <= 0)
                throw new IllegalStateException("系统未返回有效的虚拟屏");
            int id=screen.getDisplayId();
            String mode=ScreenCompat.mode(Build.VERSION.SDK_INT,session.getFlagTier(),
                    screen.getFlags(),session.getGroupId());
            if(trace!=null)trace.append("\n  display id=").append(id).append(" mode=").append(mode)
                    .append(" actualFlags=0x").append(Integer.toHexString(screen.getFlags()))
                    .append(" group=").append(session.getGroupId()).append(" state=").append(screen.getState())
                    .append(" rotation=").append(screen.getRotation()).append(" size=").append(screen.getWidth())
                    .append("x").append(screen.getHeight()).append(" Hz=").append(screen.getRefreshRate());
            android.util.Log.i("DeltaControl", "虚拟屏 " + id + " · " + mode
                    + " flags=0x" + Integer.toHexString(screen.getFlags()));
            String focus=prepareFocus(screen);
            android.util.Log.i("DeltaControl","display focus "+focus);
            if(trace!=null)trace.append("\n  display.primer=").append(focus);
            checkLaunch(token);
            startGame(component,pkg,user,id,token,owner);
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

    @Override public long displayUse(long epoch,boolean running,boolean preview){
        return session.updateUse(epoch,running,preview);
    }

    @Override public void virtualHostActive(long epoch,long untilElapsed){
        if(ownClient())session.holdHostWhileInteractive(epoch,untilElapsed);
    }

    @Override public synchronized void wakeVirtualHost(long epoch){
        if(!ownClient() || epoch<=0 || display==null || activeComponent==null
                || !GuidePolicy.GAME.equals(activeComponent.getPackageName())
                || epoch!=session.updateUse(0L,false,false))return;
        long identity=android.os.Binder.clearCallingIdentity();
        Object ticket=generation;
        try{
            Context shell=context.createPackageContext("com.android.shell",0);
            android.os.PowerManager power=shell.getSystemService(android.os.PowerManager.class);
            if(power==null || power.isInteractive())return;
            ScreenPower.change(power,true,()->ticket!=generation,1200,0);
        }catch(Exception ignored){
            // Optional wake. Let the client check the actual state before the next capture.
        }finally{android.os.Binder.restoreCallingIdentity(identity);}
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
            int id = display.getDisplay().getDisplayId();
            if(id<=0)return "虚拟屏已关闭，手势未发送";
            if(activeComponent==null)return "游戏未启动";
            Object ticket=generation;
            checkLaunch(ticket);
            return input.send(id,x,y,endX,endY,ms,()->ticket==generation);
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
            return result+" displayState="+current.getDisplay().getState()+" surfaceValid="+screens.surfaceValid();
        }
    }

    @Override public synchronized void closeScreen() {
        launchOwner=null;activeEntry="";
        activeComponent=null;activeUser="";selectedClone=false;
        display=null;
        gameSound.clear();
        cancelForeground();foreground=null;
        screens.destroy();
    }

    @Override public synchronized String closeScreenAndStopGame(String value,IBinder owner) {
        if(!ownClient())throw new SecurityException("Controller required");
        if(owner==null || launchOwner!=owner || !activeEntry.equals(value) || activeComponent==null)
            return ActivityUtils.STALE;
        launchOwner=null; // consume once, even if the remote result is lost
        long identity=android.os.Binder.clearCallingIdentity();
        String result;
        try{
            result=activeUser.isEmpty()
                    ?ActivityUtils.stopPickerGame(activeComponent,GuidePolicy.GAME,ScreenService::runCommand)
                    :ActivityUtils.stopApp(activeComponent,Integer.parseInt(activeUser),ScreenService::runCommand);
        }catch(Exception e){
            result="结束游戏失败，请检查服务权限和所选入口";
        }finally{
            android.os.Binder.restoreCallingIdentity(identity);
        }
        try{closeScreen();}
        catch(Exception e){return "关闭虚拟屏失败，请重新加载控制服务";}
        return result;
    }

    // Manual button only, never the automatic continuation of a lost/expired session.
    @Override public synchronized String stopSelectedGame(String value,boolean byPicker){
        if(!ownClient())throw new SecurityException("Controller required");
        if(launchOwner!=null || activeComponent!=null || display!=null || foreground!=null)
            return ActivityUtils.STALE;
        try{
            ComponentName game=parseComponent(value);
            String name=game.getPackageName();
            if("local.delta.collector".equals(name) || "com.android.shell".equals(name))
                return "无效启动入口：请选择要结束的游戏";
            if(byPicker && (!GuidePolicy.GAME.equals(name) || value.contains("@")))
                return "无效启动入口：请重新选择游戏";
            String user=byPicker?"":targetUser(value);
            long identity=android.os.Binder.clearCallingIdentity();
            try{
                return byPicker?ActivityUtils.stopPickerGame(game,GuidePolicy.GAME,ScreenService::runCommand)
                        :ActivityUtils.stopApp(game,Integer.parseInt(user),ScreenService::runCommand);
            }finally{android.os.Binder.restoreCallingIdentity(identity);}
        }catch(Exception e){return "未能停止所选游戏，请检查授权和游戏入口";}
    }

    @Override public synchronized String wakeForPatrol(boolean dismiss) {
        if(!ownClient())return "唤醒服务不可用";
        if(dismiss)return runUnlock(WakeSecret.NONE,new byte[0],0);
        try{
            Object ticket=generation;
            Context shell=context.createPackageContext("com.android.shell",0);
            return new UnlockSession(shell,()->ticket!=generation).wakeDisplay()?"":"未确认屏幕点亮";
        }catch(Exception error){return "未确认屏幕点亮";}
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
        int basic=HelperSetup.apply(Build.VERSION.SDK_INT,user,requested,write,
                bit->HelperSetup.verify(context,user,bit,ScreenService::helperCommand));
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
    private static String helperCommand(String... args){
        BoundedCommand.Result r=BoundedCommand.run(args,2500,16*1024,null);
        return r.success() && r.output.length()<=4096?r.output:null;
    }
    @Override public boolean sleepScreen(){
        if(!ownClient())return false;
        try{
            android.os.PowerManager power=context.getSystemService(android.os.PowerManager.class);
            return ScreenPower.accepted(ScreenPower.change(power,false,()->false,6000,0));
        }catch(Exception ignored){return false;}
    }
    @Override public void cancelUnlock(){ if(ownClient())cancelledUnlock=true; }

    @Override public synchronized String submitUnlock(int method,byte[] value){
        return runUnlock(method,value,0);
    }
    @Override public synchronized String testUnlock(int method,byte[] value,int delayMs){
        return runUnlock(method,value,delayMs==15000?15000:500);
    }
    private UnlockSession prepareUnlock(Object ticket) throws Exception {
        Context shell=context.createPackageContext("com.android.shell",0);
        return new UnlockSession(shell,()->cancelledUnlock || ticket!=generation);
    }
    private String runUnlock(int method,byte[] value,int delay){
        if(value==null)return "解锁服务不可用";
        try{
            if(!ownClient())return "解锁服务不可用";
            cancelledUnlock=false;
            Object ticket=generation;
            long identity=android.os.Binder.clearCallingIdentity();
            try{
                UnlockSession session;
                try{
                    session=prepareUnlock(ticket);
                }catch(IllegalStateException cold){
                    // Retry only service initialization. Never repeat a lock, wake or input.
                    if(delay<=0 || cancelledUnlock || ticket!=generation ||
                            Thread.currentThread().isInterrupted())throw cold;
                    android.util.Log.i("DeltaWake","Retrying standalone test initialization");
                    session=prepareUnlock(ticket);
                }
                return session.execute(method,value,delay);
            }finally{android.os.Binder.restoreCallingIdentity(identity);}
        }catch(Exception | LinkageError failure){
            if(delay>0){
                // No exception messages, stack arguments or user data.
                StackTraceElement[] trace=failure.getStackTrace();
                android.util.Log.w("DeltaWake",failure.getClass().getSimpleName()+
                    (trace.length==0?"":" at "+trace[0].getClassName()+"."+trace[0].getMethodName()));
            }
            return "系统未接受解锁操作，请手动验证";
        }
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
