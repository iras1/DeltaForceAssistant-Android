package local.delta.collector;

import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.*;
import android.os.*;
import android.view.*;
import android.widget.*;
import rikka.shizuku.Shizuku;
import com.topjohnwu.superuser.Shell;
import com.topjohnwu.superuser.ipc.RootService;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;

public class Main extends Activity implements TextureView.SurfaceTextureListener {
    static final int W=1280, H=720;
    final ExecutorService worker=Executors.newSingleThreadExecutor();
    LinearLayout page; FrameLayout frame; TextureView preview;
    TextView status; String entry; FeedbackPanel feedback;
    volatile IScreen service;
    boolean live, busy, bound; String activePackage="", activeEntry="";
    String displayMode="";
    final Handler timer=new Handler(Looper.getMainLooper());
    boolean repeat;
    private TaskRun task;
    private final ThreadLocal<TaskRun> workerTask=new ThreadLocal<>();
    private static final class TaskRun {
        final TaskTrace trace=new TaskTrace();
        TaskRun(){Diagnostics.beginTask(trace.id);}
        volatile IScreen roundService;
        volatile boolean cancelled;
        boolean flowTest, inspectOnly;
        int singleMode=-1;
        volatile VirtualStart opening;
        TaskPlan timerPlan;
        DailyExclusions exclusions=DailyExclusions.OFF;
        long plannedStart=System.currentTimeMillis();
        private Thread thread;
        synchronized void attach(){thread=Thread.currentThread();}
        synchronized void detach(){thread=null;}
        synchronized void cancel(){
            cancelled=true;
            if(thread!=null)thread.interrupt();
        }
    }
    private volatile String activeProfile;
    String profileId(){
        if(activeProfile==null)activeProfile=Profiles.id(this);
        return activeProfile;
    }
    SharedPreferences devicePrefs(){return getSharedPreferences("Main",0);}
    String notificationPrefix(){
        return Profiles.visible(this).size()>1?Profiles.name(this)+" · ":"";
    }
    boolean hasWork(String id){
        return taskActive() && (profileId().equals(id) || rotating && Profiles.prefs(this,id).contains("rotationDue"));
    }
    void withProfile(String id,Runnable action){
        if(!profileId().equals(id)){
            if(!canChangeEntry()){msg("请先停止当前任务并关闭游戏，再切换分身");return;}
            if(!Profiles.visible(this).contains(id))return;
            int tab=desk.active,section=desk.section;
            switchProfile(id);
            desk.section=section;
            desk.tab(tab);
        }
        action.run();
    }
    SharedPreferences profileFile(String name){return getSharedPreferences(ProfileQueue.file(name,profileId()),0);}
    String secretAlias(){return ProfileQueue.file(GameSecret.ALIAS,profileId());}
    @Override public SharedPreferences getPreferences(int mode){return profileFile("Main");}

    private boolean rotating, rotatingClose;
    void selectProfile(String id){
        if(!canChangeEntry() || !Profiles.ids(this).contains(id))return;
        switchProfile(id);
    }
    private void switchProfile(String id){
        if(profileId().equals(id))return;
        if(!Profiles.index(this).edit().putString("active",id).commit())
            throw new IllegalStateException("切换计划失败");
        desk.timer.removeCallbacks(desk.tick);
        feedback.destroy();
        activeProfile=id;
        entry=getPreferences(0).getString("entry","");
        desk=new Console(this);page=desk.body;
        mountProfile(null);
    }
    private void stopRotation(){
        rotating=false;rotatingClose=false;
        Profiles.index(this).edit().remove("running").apply();
    }
    void advanceProfiles(){
        if(destroying)return;
        if(live || busy || closingGame){stopRotation();finishTask();msg("请先确认上一分身已关闭");return;}
        if(task!=null)finishTask();
        Profiles.Next selection=Profiles.next(this,rotating?profileId():null);
        String next=selection==null?null:selection.id;
        if(next==null){stopRotation();msg("托管结束，请查看各计划状态");return;}
        try{
            int tab=desk.active,section=desk.section;
            boolean changed=!profileId().equals(next);
            switchProfile(next);
            if(changed){
                desk.section=section;
                desk.tab(tab);
            }
            rotating=true;
            Profiles.index(this).edit().putBoolean("running",true).apply();
            TaskPlan plan=new TaskPlan(getPreferences(0));
            task=new TaskRun();
            task.exclusions=plan.schedule();
            if(plan.mode==TaskPlan.TIMER)task.timerPlan=plan;
            sleeping=true;repeat=true;trackPlan(true);
            armPatrol();
            schedulePatrolWait(Math.max(0,selection.time-System.currentTimeMillis()),false);
            desk.log("轮转 · "+Profiles.name(this));
            desk.refreshRunControl();
        }catch(RuntimeException error){
            stopRotation();finishTask();msg("无法安排分身轮转");
        }
    }
    private boolean recheckProfile(){
        SharedPreferences p=getPreferences(0);
        if(!Profiles.ready(p) || !profileId().equals(Profiles.id(this))){
            launchFailed("入口已变化，请检查游戏入口");return false;
        }
        long now=System.currentTimeMillis();
        long allowed=Profiles.allowed(p,now);
        if(allowed>now){
            if(allowed==Long.MAX_VALUE)p.edit().remove("rotationDue").apply();
            advanceProfiles();return false;
        }
        return true;
    }
    private void recordNext(long delay){
        if(!rotating){schedulePatrolWait(delay,false);return;}
        long at=System.currentTimeMillis()+delay;
        getPreferences(0).edit().putLong("rotationDue",at)
                .putString("rotationStatus","下次 "+Console.stamp(at)).apply();
    }

    private void mountProfile(Bundle b){
        frame=new FrameLayout(this);page.addView(frame,-1,dp(196));
        frame.addOnLayoutChangeListener((v,l,t,r,bot,ol,ot,or,ob)->{int h=(r-l)*H/W;if(h>0 && frame.getLayoutParams().height!=h){ViewGroup.LayoutParams lp=frame.getLayoutParams();lp.height=h;frame.setLayoutParams(lp);}});
        preview=new TextureView(this);preview.setOpaque(true);frame.addView(preview,-1,-1);preview.setSurfaceTextureListener(this);
        expanded=new ExpandedPreview(this);
        preview.setContentDescription("放大虚拟屏");
        preview.setOnClickListener(v->{if(live && !nativeMode())expanded.show();});
        desk.buildTaskPanels();
        status=desk.label(page,"",13,desk.muted);
        status.setPadding(dp(2),dp(5),dp(2),dp(5));
        HomePermissions.retireSampleTree(this);
        feedback=new FeedbackPanel(this,desk);
        feedback.restore(b);
        desk.finish();
    }
    final CloneCatalog catalog=new CloneCatalog(this);
    boolean catalogVisible(){
        return !usePicker(GuidePolicy.GAME) && !destroying && guideFinished && resumed && desk!=null && desk.active==0;
    }
    boolean canChangeEntry(){
        return !live && !busy && !serviceTransitioning() && !taskActive() && !testWaiting()
                && !choosingApp && !restoringPlan && !UnlockRecorder.recording();
    }
    void chooseDirect(String value,String label){
        if(!canChangeEntry()||value.isEmpty())return;
        cancelPendingGameClose();
        if(getPreferences(0).contains("boundTarget") || Profiles.ids(this).size()>1){
            String key=ProfileEntries.direct(value);
            Profiles.select(this,new ProfileEntries.Entry(value,key,label,0,0,""),
                    Math.max(1,catalog.rows(Pinky.component(value)).indexOf(value)+1),true,true);
            return;
        }
        entry=value;
        getPreferences(0).edit().putString("entry",entry).putString("entryLabel",label).remove("confirmDirect").apply();
        desk.home.refresh();
    }
    boolean taskActive(){return task!=null;}
    private boolean restoringPlan;
    private int alarmState=PatrolState.NO_ALARM;
    private boolean unfinished(){return getPreferences(0).getBoolean(PatrolState.TRACKED,false);}
    private void trackPlan(boolean value){
        if(unfinished()!=value)getPreferences(0).edit().putBoolean(PatrolState.TRACKED,value).apply();
    }
    String planLabel(){
        // A missing clone can reappear in the stored selection while a task is active.
        if(task!=null && task.singleMode>=0)return TaskPlan.MODES[task.singleMode];
        return Profiles.planLabel(this,Profiles.visible(this));
    }
    PatrolState patrolState(){
        if(task==null)return PatrolState.idle(restoringPlan,unfinished(),busy || testWaiting());
        if(task.inspectOnly)return PatrolState.running("正在同步四站");
        PatrolAlarmReceiver.Pass pass=waitingPass;
        if(pass==null)return PatrolState.running(task.flowTest?"流程测试中":startOnLaunch?"正在启动游戏":"正在自动收菜");
        long left=pass.remaining();
        if(left==0 && (unlockInFlight || waitingForUnlock || checkingPatrolWake))
            return PatrolState.running("已到点，等待解锁");
        boolean connected=service!=null && service.asBinder().isBinderAlive();
        return PatrolState.waiting(System.currentTimeMillis(),left,java.time.ZoneId.systemDefault(),
                task.timerPlan!=null || task.flowTest,pass.deferred || task.exclusions.blockedNow(),
                alarmState,connected && pass.token.equals(armedWake),!connected && binding==null);
    }
    private long previewUpdatesTotal;
    void diagnosticState(){
        Diagnostics.event("state visible="+visible+" resumed="+resumed+" tab="+desk.active+" section="+desk.section
                +" root="+rootSelected+" binding="+(binding!=null)+" connected="+(service!=null)
                +" binderAlive="+(service!=null && service.asBinder().isBinderAlive())
                +" live="+live+" busy="+busy+" closing="+closingGame+" task="+taskActive()
                +" inspect="+(task!=null && task.inspectOnly)+" repeat="+repeat+" sleeping="+sleeping
                +" waiting="+(waitingPass!=null)+" previewTarget="+(previewTarget!=null)
                +" previewUpdates="+previewUpdatesTotal+" "+(gameFrames==null?"noRenderer":gameFrames.diagnosticState()));
        if(feedback!=null)feedback.refreshDebugStatus();
    }
    private boolean lockingForTest,unlockInFlight;
    boolean testWaiting(){return lockingForTest || (waitingPass!=null && waitingPass.test);}
    private GuideDialog guideDialog;
    final AppUpdates updates=new AppUpdates(this);
    private boolean guideFinished;
    boolean canStartTask(){return guideFinished && !restoringPlan && !testWaiting() && !taskActive() && !busy && !serviceTransitioning() && !choosingApp;}
    private void executeTaskWork(TaskRun run,Runnable work){
        worker.execute(()->{
            if(run!=null){run.attach();workerTask.set(run);Diagnostics.attachWorker(run.trace.id);}
            try{work.run();}
            finally{
                if(run!=null){run.detach();workerTask.remove();Diagnostics.detachWorker();Thread.interrupted();}
            }
        });
    }
    void checkTaskCancellation() throws InterruptedException {
        TaskRun run=workerTask.get();
        if((run!=null && run.cancelled) || Thread.currentThread().isInterrupted())
            throw new InterruptedException("任务已停止");
    }
    private static java.lang.ref.WeakReference<Main> patrolActivity=new java.lang.ref.WeakReference<>(null);
    private volatile PatrolAlarmReceiver.Pass waitingPass;
    private final IBinder wakeOwner=new Binder();
    private final ExecutorService wakeCalls=Executors.newSingleThreadExecutor();
    private IScreen wakeRemote;
    private volatile String armedWake;
    private void planRemoteWake(){planRemoteWake(false);}
    private void planRemoteWake(boolean recheck){
        PatrolAlarmReceiver.Pass pass=waitingPass;
        if(pass==null || pass.due() || destroying)return;
        IScreen remote=service;
        if(remote==null){
            if(!bound && !busy && !closingService && !closingGame && controlAvailable())
                connectService(ServiceAction.WAKE);
            return;
        }
        if(wakeRemote==remote && !recheck)return;
        if(wakeRemote!=remote)cancelRemoteWake();
        wakeRemote=remote;
        wakeCalls.execute(()->{
            if(waitingPass!=pass || service!=remote)return;
            boolean ok=false;
            try{
                ok=remote.scheduleWake(wakeOwner,pass.token,pass.elapsed,pass.wallTimer?pass.wall:0);
                Diagnostics.event("patrol.remote.arm="+ok+" delay="+pass.remaining()+" accessibility="+WakeSupport.connected);
            }catch(Exception e){Diagnostics.error("patrol.remote.fallback",e);}
            if(waitingPass==pass && service==remote)armedWake=ok?pass.token:null;
        });
    }
    private void cancelRemoteWake(){
        IScreen remote=wakeRemote;
        PatrolAlarmReceiver.Pass pass=waitingPass;
        wakeRemote=null;armedWake=null;
        if(remote!=null && pass!=null)wakeCalls.execute(()->{
            try{remote.cancelWake(pass.token);}catch(Exception ignored){}
        });
    }
    private boolean resumed, checkingPatrolWake, waitingForUnlock, requestedTrustedDismissal, openedPatrolWindow;
    private long serverWaitUntil;
    private final Shizuku.OnBinderReceivedListener serverReady=()->runOnUiThread(()->{
        if(this.destroying || this.rootSelected || service!=null || bound || waitingPass==null)return;
        if(waitingPass.due())retryPatrolWait();
        else planRemoteWake();
    });
    private final BroadcastReceiver patrolUserPresent=new BroadcastReceiver(){
        @Override public void onReceive(Context context,Intent intent){
            if(waitingPass!=null && waitingPass.due())
                handlePatrolAlarm(waitingPass);
        }
    };
    private final Runnable scheduledPass=()->{
        if(waitingPass!=null)handlePatrolAlarm(waitingPass);
    };
    static boolean deliverPatrolAlarm(PatrolAlarmReceiver.Pass pass){
        Main activity=patrolActivity.get();
        if(activity==null || activity.destroying || activity.waitingPass==null
                || !activity.waitingPass.token.equals(pass.token))return false;
        activity.handlePatrolAlarm(activity.waitingPass);
        return true;
    }
    int downX,downY; long downTime;
    View gestureOwner;
    private boolean pickAfterBind,searchAfterBind,initialCatalog=true;
    boolean searching;
    private enum ServiceAction { AUTHORIZE, LOAD, PICK, SEARCH, OPEN, CLOSE_GAME, WAKE }
    private ServiceAction permissionAction;
    private int permissionRequest=20;
    private ScreenConnection connection, binding;
    private boolean rootSelected;
    boolean rootVerified;
    boolean usingRoot(){return rootSelected;}
    boolean controlAvailable(){return rootSelected || shizukuGranted();}
    private Runnable bindTimeout;
    private Runnable pendingGameClose;
    private String closeAfterBind;
    private AlertDialog appChooser;
    private boolean openAfterBind, choosingApp, closingService, closingGame, destroying;
    final Shizuku.OnRequestPermissionResultListener permission=(code,result)->runOnUiThread(()->{
        if(Diagnostics.enabled())Diagnostics.event("shizuku.permission result="+result);
        if(code!=permissionRequest || permissionAction==null || destroying)return;
        ServiceAction action=permissionAction;
        permissionAction=null;
        if(result==PackageManager.PERMISSION_GRANTED) {
            if(action==ServiceAction.AUTHORIZE)authorizeService();
            else connectService(action,false);
        } else {
            closeAfterBind=null;
            launchFailed("Shizuku 授权未获得。");
        }
    });
    private static final MarketGate.Launch marketLaunch=new MarketGate.Launch();
    private static MarketGate<ProfitPlan> sharedMarket;
    MarketGate<ProfitPlan> market;
    private boolean returning, patrolLaunch;
    private static boolean launcher(Intent intent){
        return intent!=null && Intent.ACTION_MAIN.equals(intent.getAction()) && intent.hasCategory(Intent.CATEGORY_LAUNCHER);
    }
    @Override public void onCreate(Bundle b){
        super.onCreate(b);
        Diagnostics.attach(this);
        PushStore.upgrade(this);
        guideFinished=devicePrefs().getBoolean(GuidePolicy.COMPLETE,false);
        getPreferences(0).edit().remove("taskScreenSaver").remove("keepAwake").apply();
        WakeSecret.retireWakeSwitch(devicePrefs());
        RecipeAccess.migrateAmmo(getPreferences(0));
        rootSelected=devicePrefs().getBoolean("useRoot",false);
        updateKeepAwake();
        if(sharedMarket==null){
            MarketFiles<ProfitPlan> files=new MarketFiles<>(getNoBackupFilesDir().toPath(),plan->plan.payload,ProfitPlan::new);
            sharedMarket=new MarketGate<>(files,System::currentTimeMillis,ProfitPlan::download,
                    Executors.newSingleThreadExecutor(r->new Thread(r,"market")));
        }
        market=sharedMarket;
        restoringPlan=guideFinished && (unfinished() || PatrolAlarmReceiver.recorded(this));
        desk=new Console(this);page=desk.body;
        entry=getPreferences(0).getString("entry","");
        if(entry.contains("|")){
            GameChoice old=GameChoice.parse(entry);
            android.content.SharedPreferences.Editor migration=getPreferences(0).edit()
                    .putString("previousGameEntry",entry);
            entry=AppProfile.base(entry);
            migration.putString("entry",entry).putInt("pickerCount",old.count>1?old.count:-1)
                    .putInt("pickerOrdinal",old.count>1?old.selected:0)
                    .putString("pickerSignature",old.signature).apply();
        }
        patrolLaunch=PatrolWake.ACTION_OPEN_DUE.equals(getIntent().getAction());
        if(nativeMode() && "local.delta.collector.STOP_NATIVE".equals(getIntent().getAction())){
            PatrolAlarmReceiver.cancel(this);
            trackPlan(false);
        }

        mountProfile(b);
        if(guideFinished && Diagnostics.started())feedback.show();
        if(!guideFinished){
            guideDialog=new GuideDialog(this,true,b);
            guideDialog.show();
        }
        Shizuku.addRequestPermissionResultListener(permission);
        Shizuku.addBinderReceivedListener(serverReady);
        catalog.start();
        patrolActivity=new java.lang.ref.WeakReference<>(this);
        IntentFilter userPresent=new IntentFilter(Intent.ACTION_USER_PRESENT);
        userPresent.addAction(Intent.ACTION_SCREEN_ON);
        if(Build.VERSION.SDK_INT>=33)registerReceiver(patrolUserPresent,userPresent,Context.RECEIVER_NOT_EXPORTED);
        else registerReceiver(patrolUserPresent,userPresent);
        desk.requestMarket(marketLaunch.created(launcher(getIntent()),b!=null));
        if(guideFinished)primePatrolUnlock(getIntent());
    }
    @Override protected void onSaveInstanceState(Bundle state){
        if(guideDialog!=null && !guideFinished)guideDialog.save(state);
        if(feedback!=null)feedback.save(state);
        super.onSaveInstanceState(state);
    }
    void reviewGuide(){
        if(!guideFinished || (guideDialog!=null && guideDialog.isShowing()))return;
        GuideDialog review=new GuideDialog(this,false,null);
        guideDialog=review;
        review.setOnDismissListener(d->{if(guideDialog==review)guideDialog=null;});
        review.show();
    }
    boolean canShowInstaller(){return resumed && !destroying && guideFinished;}
    boolean completeGuide(){
        if(!resumed || destroying || isFinishing())return false;
        if(!devicePrefs().edit().putBoolean(GuidePolicy.COMPLETE,true).remove("seenGuide").commit()){
            Toast.makeText(this,"无法保存首次设置，请重试",Toast.LENGTH_SHORT).show();
            return false;
        }
        guideFinished=true;
        catalog.refresh(true);
        guideDialog=null;
        desk.refreshRunControl();
        resumePatrol();
        return true;
    }
    GameFrames gameFrames;
    ReconnectPrompt reconnect;
    ExpandedPreview expanded;
    private SurfaceTexture previewTarget;
    TextureView.SurfaceTextureListener previewListener(){return this;}
    void updatePreviewTarget(){
        TextureView view=expanded!=null && expanded.isShowing()?expanded.texture:preview;
        SurfaceTexture target=live && visible && desk.active==1 && view!=null && view.isAvailable()?view.getSurfaceTexture():null;
        if(gameFrames!=null && target!=previewTarget){gameFrames.setPreview(target);previewTarget=target;previewSampleStart=0;}
    }
    void confirmReconnect(int x,int y) throws Exception {
        TaskRun run=workerTask.get();
        confirmReconnect(x,y,run==null?null:run.roundService);
    }
    private void confirmReconnect(int x,int y,IScreen original) throws Exception {
        checkTaskCancellation();
        TaskRun current=workerTask.get();
        if(current!=null && current.exclusions.blockedNow())return;
        android.net.ConnectivityManager network=getSystemService(android.net.ConnectivityManager.class);
        if(network.getActiveNetwork()==null)return;
        requireRoundService(original,service);
        if(reconnect.reserveTap()){
            taskGesture(x,y,x,y,0,original,false);
            android.util.Log.i("DeltaTask","检测到游戏网络断开，已点确认重连");
            TaskRun run=workerTask.get();
            runOnUiThread(()->{if(!destroying && task==run)desk.log("检测到游戏网络断开，已点确认重连");});
        }
    }
    boolean visible;
    private boolean probing;
    private boolean canCheckReconnect(){
        return !destroying && gameFrames!=null && live && visible && preview.isAvailable() && desk.active==1
                && !busy && !closingGame && pendingGameClose==null && (!taskActive() || nextPass>0 && !task.exclusions.blockedNow());
    }
    // Keep the full-frame search off the UI thread. Re-check the live frame before touching it.
    private void checkReconnect(GameFrames frames,TaskRun run){
        IScreen original=service;
        if(original==null)return;
        probing=true;
        if(reconnect==null)reconnect=new ReconnectPrompt(this);
        frames.incidentFrame().thenApplyAsync(reconnect::findAndRelease,worker).whenComplete((first,error)->
            timer.post(()->{
                probing=false;
                if(original!=service || error!=null || !first.found() || !canCheckReconnect() || task!=run || gameFrames!=frames)return;
                busy=true;
                executeTaskWork(run,()->{
                    try{
                        ImageSearch.Hit next=reconnect.findAndRelease(taskFrame());
                        if(next.found() && next.near(first))confirmReconnect(next.x,next.y,original);
                    }catch(InterruptedException ignored){}
                    catch(Exception failure){
                        runOnUiThread(()->{
                            if(!destroying && original==service && task==run)launchFailed("重连失败 · "+failure.getMessage());
                        });
                    }finally{
                        runOnUiThread(()->{busy=false;if(!destroying)desk.refreshRunControl();});
                    }
                });
            }));
    }
    final Runnable render=new Runnable(){public void run(){
        if(!probing && canCheckReconnect())checkReconnect(gameFrames,task);
        timer.postDelayed(this,2000);
    }};
    private void stopPatrol(){stopService(new Intent(this,PatrolService.class));}
    private void armPatrol(){startForegroundService(new Intent(this,PatrolService.class));}
    @Override protected void onStart(){super.onStart();visible=true;updatePreviewTarget();timer.removeCallbacks(render);timer.post(render);}
    @Override protected void onStop(){returning=true;visible=false;updatePreviewTarget();timer.removeCallbacks(render);super.onStop();}
    @Override public void onConfigurationChanged(android.content.res.Configuration config){
        super.onConfigurationChanged(config);
        if(desk!=null && desk.theme==0)desk.changeTheme();
    }
    @Override public void onWindowFocusChanged(boolean focus){
        super.onWindowFocusChanged(focus);
        if(focus && resumed && guideFinished){
            if(feedback!=null)feedback.refreshDebugStatus();
            if(feedback==null || !feedback.showing())updates.onFocus();
        }
    }
    @Override protected void onResume(){
        super.onResume();
        Diagnostics.event("activity.resume");
        if(returning && !patrolLaunch)desk.requestMarket(marketLaunch.foreground(false));
        returning=false;
        if(guideFinished && !patrolLaunch)updates.check(false);
        patrolLaunch=false;
        resumed=true;
        if(guideDialog!=null)guideDialog.foreground(true);
        if(guideFinished){
            resumePatrol();
            desk.home.permissions.readStatus(service);
            if(initialCatalog){initialCatalog=false;catalog.refresh(false);}
        }
        if(feedback!=null)feedback.refreshDebugStatus();
    }
    boolean canShowFeedback(){
        return guideFinished && resumed && hasWindowFocus() && !destroying && !isFinishing() && !isDestroyed();
    }
    void finishForDebugRestart(){
        if(!Diagnostics.armed())return;
        if(taskActive())stopFromConsole();
        cancelPendingGameClose();
        finish();
    }
    private void resumePatrol(){
        try{
            if(waitingPass!=null && !waitingPass.due()){
                PatrolAlarmReceiver.Pass saved=PatrolAlarmReceiver.pending(this);
                if(saved==null || !waitingPass.token.equals(saved.token)){
                    boolean lost=repeat && task!=null && !task.flowTest;
                    finishTask();
                    if(lost)trackPlan(true);
                    return;
                }
            }
            restorePatrolWait();
            PatrolAlarmReceiver.Pass pass=waitingPass;
            if(pass!=null && !pass.due()){
                // Reuse the same PendingIntent and deadline, even on inexact-only devices.
                alarmState=PatrolAlarmReceiver.arm(this,pass);
                if(!pass.test)nextPass=System.currentTimeMillis()+pass.remaining();
                planRemoteWake(true);
                if(service==null && !bound)timer.postDelayed(()->{
                    if(!destroying && waitingPass==pass && service==null && !bound)planRemoteWake();
                },1500);
            }
            retryPatrolWait();
        }finally{
            restoringPlan=false;
            desk.refreshRunControl();
        }
        UnlockRecorder.resumed(this);
    }
    @Override protected void onPause(){
        Diagnostics.event("activity.pause");
        resumed=false;
        if(guideDialog!=null)guideDialog.foreground(false);
        super.onPause();
    }
    @Override protected void onNewIntent(Intent intent){
        super.onNewIntent(intent);
        patrolLaunch=PatrolWake.ACTION_OPEN_DUE.equals(intent.getAction());
        if(nativeMode() && "local.delta.collector.STOP_NATIVE".equals(intent.getAction())){
            if(taskActive())stopFromConsole();else {cancelPatrolWait();trackPlan(false);}
            return;
        }
        if(launcher(intent)){
            returning=false;
            desk.requestMarket(marketLaunch.foreground(true));
        }
        if(!guideFinished)return;
        if(resumed)resumePatrol();
        else primePatrolUnlock(intent);
    }
    Console desk; boolean startOnLaunch, sleeping; volatile boolean waitForGame;
    long nextPass;
    private PowerManager.WakeLock roundLock;
    private final RoundLockPolicy lockPolicy=new RoundLockPolicy();
    @Override public void onUserInteraction(){
        super.onUserInteraction();
        if(roundLock!=null)lockPolicy.interacted();
    }
    private final Runnable renewScreenLock=new Runnable(){
        public void run(){
            if(roundLock==null)return;
            roundLock.acquire(120_000);
            timer.postDelayed(this,60_000);
        }
    };
    void updateKeepAwake(){
        boolean keep=roundLock!=null;
        if(keep)getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }
    private final RoundSound roundSound=new RoundSound(this);
    void refreshGameAudio(){
        if(!destroying && roundLock!=null && task!=null && live && service!=null
                && GuidePolicy.GAME.equals(activePackage) && entry.equals(activeEntry)
                && devicePrefs().getBoolean(RoundAudio.KEY,true))roundSound.start(service);
        else roundSound.stop();
    }
    private void beginRound(){beginRound(false);}
    @SuppressWarnings("deprecation")
    private void beginRound(boolean alreadyInUse){
        if(roundLock!=null)return;
        lockPolicy.start(alreadyInUse);
        roundLock=getSystemService(PowerManager.class).newWakeLock(PowerManager.SCREEN_BRIGHT_WAKE_LOCK,"delta:activeRound");
        roundLock.setReferenceCounted(false);
        renewScreenLock.run();
        updateKeepAwake();
        if(task!=null && !task.inspectOnly && !task.flowTest)PatrolService.starting(this);
        progress("开始执行本轮任务 · 保持设备唤醒");
    }
    private final NativeStop nativeStop=new NativeStop();
    private void endRound(){
        roundSound.stop();
        if(task!=null)task.opening=null;
        nativeStop.hide();
        timer.removeCallbacks(renewScreenLock);
        if(roundLock!=null && roundLock.isHeld())roundLock.release();
        if(roundLock!=null && !destroying)progress("本轮结束 · 已释放任务常亮锁");
        roundLock=null;
        updateKeepAwake();
    }
    void progress(String message){
        TaskRun source=workerTask.get();
        runOnUiThread(()->{
            if(destroying || (source!=null && task!=source))return;
            android.util.Log.i("DeltaTask",message);
            desk.log(message);
        });
    }
    private void schedulePatrolWait(long delay,boolean test){
        long target=System.currentTimeMillis()+delay;
        long allowed=test || task==null?target:task.exclusions.next(target);
        if(allowed==Long.MAX_VALUE)throw new IllegalStateException("请检查排除时段");
        boolean shifted=allowed>target;
        if(shifted)progress("防顶号 · 已避开排除时段，顺延至 "+Console.stamp(allowed));
        cancelPatrolWait();
        boolean fixed=shifted || !test && task!=null && task.timerPlan!=null && !task.timerPlan.interval;
        waitingPass=PatrolAlarmReceiver.createAt(this,test?"":entry,allowed,test,!test && task!=null && task.flowTest,fixed,shifted);
        if(!test)nextPass=waitingPass.wall;
        updateKeepAwake();
        alarmState=PatrolAlarmReceiver.arm(this,waitingPass);
        boolean exact=alarmState==PatrolState.EXACT;
        planRemoteWake();
        if(!test)progress((exact?"已安排精确闹钟":alarmState==PatrolState.NORMAL?"已安排普通闹钟":"系统闹钟未设置成功，请保持助手运行")+" · 下次上线时间 "+Console.stamp(nextPass));
        if(alarmState==PatrolState.NORMAL && !patrolFallbackReported){
            patrolFallbackReported=true;
            desk.log("系统精确闹钟不可用 · 息屏待机时可能延迟");
        }
        retryPatrolWait();
    }
    // Only the unattended plan has exclusions. Test, timer and explicit single runs use OFF.
    private boolean deferAutoLogin(){
        if(task==null || !task.exclusions.blockedNow())return false;
        if(rotating){
            recordNext(0);
            if(live)closeGameAfterRound(0);else advanceProfiles();
            return true;
        }
        if(!task.exclusions.error.isEmpty() || entry.isEmpty()){
            String problem=entry.isEmpty()?"请先在「设置」中选择游戏启动入口":task.exclusions.error;
            finishTask();msg(problem);return true;
        }
        if(waitingPass==null && roundLock!=null)endRound();
        startOnLaunch=false;waitForGame=false;
        sleeping=!live || !entry.equals(activeEntry);
        try{
            schedulePatrolWait(0,false);
            desk.runLog.save();desk.refresh();
            msg("防顶号 · 下次上线时间 "+Console.stamp(nextPass));
        }catch(RuntimeException e){launchFailed("无法安排下一轮 · "+e.getMessage());}
        return true;
    }
    private boolean patrolFallbackReported;
    private void restorePatrolWait(){
        if(!guideFinished || waitingPass!=null || taskActive())return;
        PatrolAlarmReceiver.Pass pass=PatrolAlarmReceiver.pending(this);
        if(pass==null)return;
        if(!pass.test && !pass.flowTest){
            rotating=Profiles.index(this).getBoolean("running",false) && getPreferences(0).contains("rotationDue");
            trackPlan(true);
        }
        TaskPlan restored=null;
        if(!pass.test){
            try{
                if(entry.isEmpty() || !entry.equals(pass.entry))throw new IllegalArgumentException();
                if(!pass.flowTest){
                    restored=new TaskPlan(getPreferences(0));
                    if((!rotating && restored.mode!=TaskPlan.TIMER && restored.mode!=TaskPlan.AUTO)
                            || !restored.error().isEmpty())throw new IllegalArgumentException();
                }
            }catch(RuntimeException invalid){
                PatrolAlarmReceiver.cancel(this);
                return;
            }
        }
        waitingPass=pass;
        if(!pass.test){
            task=new TaskRun();
            task.flowTest=pass.flowTest;
            if(restored!=null && !rotating)task.singleMode=restored.mode;
            task.exclusions=pass.exclusions(this);
            if(restored!=null && restored.mode==TaskPlan.TIMER)task.timerPlan=restored;
            repeat=true;sleeping=true;nextPass=pass.wall;
            updateKeepAwake();
            try{armPatrol();}
            catch(RuntimeException error){launchFailed("无法恢复循环巡检 · "+error);return;}
            desk.log("已恢复等待中的定时巡检");
            desk.refreshRunControl();
        }
    }
    private void retryPatrolWait(){
        timer.removeCallbacks(scheduledPass);
        waitingForUnlock=false;
        if(waitingPass!=null)timer.postDelayed(scheduledPass,waitingPass.remaining());
    }
    private void handlePatrolAlarm(PatrolAlarmReceiver.Pass pass){
        if(!guideFinished || destroying || waitingPass==null || !waitingPass.token.equals(pass.token))return;
        if(PatrolHandoff.owns(pass))return;
        if(unlockInFlight)return;
        if(!pass.due()){retryPatrolWait();return;}
        if(!pass.test && (!repeat || !taskActive())){cancelPatrolWait();return;}
        if(rotating && !recheckProfile())return;
        if(!pass.test && deferAutoLogin())return;
        // A cold process can receive the alarm before the SDK receives its
        // server Binder. Keep the ticket unclaimed during this bounded wait.
        if(!rootSelected && !pass.test && service==null && !bound && !shizukuRunning()){
            long now=SystemClock.elapsedRealtime();
            if(serverWaitUntil==0){
                serverWaitUntil=now+15000;
                progress("定时任务已到时，等待 Shizuku 连接");
            }
            if(now<serverWaitUntil){
                timer.removeCallbacks(scheduledPass);
                timer.postDelayed(scheduledPass,500);
                return;
            }
            wakeFailure("等待 Shizuku 连接超时，请检查服务是否运行");
            return;
        }
        serverWaitUntil=0;
        long late=pass.wallTimer?System.currentTimeMillis()-pass.wall:SystemClock.elapsedRealtime()-pass.elapsed;
        if(pass.token.equals(armedWake) && late<500 && !getSystemService(PowerManager.class).isInteractive()){
            timer.removeCallbacks(scheduledPass);
            timer.postDelayed(scheduledPass,500-late);
            return;
        }
        if(wakeRemote!=null){
            Diagnostics.event("patrol.due remote="+pass.token.equals(armedWake)+" late="+late
                    +" lit="+getSystemService(PowerManager.class).isInteractive());
            cancelRemoteWake();
        }
        boolean firstDelivery=PatrolAlarmReceiver.wakeOnce(this,pass);
        if(firstDelivery && !pass.test){
            progress((pass.flowTest?"流程测试":"定时任务")+"已到时 · 检查唤醒与解锁状态");
        }
        if(firstDelivery)android.util.Log.i("DeltaTask","定时触发 · 屏幕就绪="+PatrolWake.isReady(this));
        if(PatrolWake.isReady(this)){
            if(!pass.test && (pendingGameClose!=null || closingGame || busy || serviceTransitioning())){
                timer.removeCallbacks(scheduledPass);
                timer.postDelayed(scheduledPass,5000);
                return;
            }
            if(!pass.test){
                if(service==null && controlAvailable()){
                    connectService(ServiceAction.WAKE);
                    return;
                }
                if(rotating && !recheckProfile())return;
                task.plannedStart=rotating?getPreferences(0).getLong("rotationDue",pass.wall):pass.wall;
                progress("屏幕已亮，系统已解锁");
                boolean inUse=PatrolAlarmReceiver.alreadyInUse(this,pass);
                if(!PatrolAlarmReceiver.claim(this,pass)){
                    launchFailed("无法确认本次预约仍有效，已停止以避免重复执行");
                    return;
                }
                if(rotating){
                    if(!getPreferences(0).edit().remove("rotationDue").putString("rotationStatus","执行中").commit()){
                        launchFailed("无法保存轮转进度");return;
                    }
                    repeat=TaskPlan.mode(getPreferences(0))!=TaskPlan.ONCE;
                }
                beginRound(inUse);
            }
            cancelPatrolWait();
            if(pass.test){
                String result="唤醒测试完成 · 屏幕可用，系统已解锁";
                reportWakeTest(result);
                return;
            }
            if(sleeping || nativeMode()){sleeping=false;startOnLaunch=true;open();}
            else if(live)collect();
            else launchFailed("虚拟屏已断开，巡检停止");
            return;
        }
        if(checkingPatrolWake || waitingForUnlock)return;
        if(WakeSecret.automatic(devicePrefs())){
            unlockScheduled(pass);
            return;
        }
        waitingForUnlock=true;
        IScreen remote=service;
        if(!requestedTrustedDismissal && remote!=null){
            requestedTrustedDismissal=true;
            progress("正在检查系统锁屏状态");
            worker.execute(()->{
                PatrolAlarmReceiver.Pass current=waitingPass;
                if(current!=null && current.token.equals(pass.token) && remote==service){
                    try{remote.wakeForPatrol(WakeSecret.enabled(devicePrefs()));}
                    catch(Exception error){android.util.Log.d("DeltaTask","Trusted keyguard dismissal unavailable",error);}
                }
                timer.postDelayed(()->{
                    if(destroying || waitingPass==null || !waitingPass.token.equals(pass.token))return;
                    waitingForUnlock=false;
                    handlePatrolAlarm(pass);
                },400);
            });
            return;
        }
        if(!resumed){
            PatrolWake.notifyDue(this,pass);
            if(!openedPatrolWindow && (firstDelivery || requestedTrustedDismissal)){
                openedPatrolWindow=true;
                PatrolWake.openIfLocked(this,pass);
            }
            return;
        }
        requestPatrolUnlock(pass);
    }
    private void primePatrolUnlock(Intent intent){
        if(WakeSecret.automatic(devicePrefs()))return;
        if(intent==null || !PatrolWake.ACTION_OPEN_DUE.equals(intent.getAction()) || checkingPatrolWake ||
                PatrolWake.isReady(this))return;
        PatrolAlarmReceiver.Pass pass=PatrolAlarmReceiver.pending(this);
        if(pass!=null && !PatrolHandoff.owns(pass) && pass.due() && pass.token.equals(intent.getStringExtra(PatrolWake.EXTRA_PASS))
                && !pass.exclusions(this).blockedNow())
            requestPatrolUnlock(pass);
    }
    private void requestPatrolUnlock(PatrolAlarmReceiver.Pass pass){
        checkingPatrolWake=true;
        PatrolWake.ensureReady(this,pass,()->{
            checkingPatrolWake=false;waitingForUnlock=false;
            if(waitingPass!=null && waitingPass.token.equals(pass.token))handlePatrolAlarm(waitingPass);
        },()->{
            checkingPatrolWake=false;
            String message=pass.test?"唤醒测试已到时 · 请完成系统解锁":"巡检已到时 · 请完成系统解锁";
            desk.log(message);msg(message);
        });
    }
    private void reportWakeTest(String result){
        devicePrefs().edit().putString("wakeResult",result).apply();
        android.util.Log.i("DeltaTask",result);
        msg(result);
        desk.home.refresh();
    }
    private void wakeFailure(String message){
        boolean test=testWaiting();
        lockingForTest=false;
        if(test){
            cancelPatrolWait();
            stopPatrol();
            reportWakeTest(message);
            Diagnostics.failure(message,"","定时唤醒测试");
        }else launchFailed(message);
    }
    private void unlockScheduled(PatrolAlarmReceiver.Pass pass){
        if(service==null){
            if(!controlAvailable()){wakeFailure("请先在首页授权 Shizuku 或 Root");return;}
            if(!bound)connectService(ServiceAction.WAKE);
            return;
        }
        if(!PatrolAlarmReceiver.reserveUnlock(this,pass)){
            wakeFailure("本轮解锁已尝试，已取消重复输入");return;
        }
        IScreen remote=service;
        SharedPreferences prefs=devicePrefs();
        int method=WakeSecret.mode(prefs);
        unlockInFlight=true;
        progress("正在唤醒并确认系统锁屏");
        worker.execute(()->{
            byte[] value=null;
            String result="未确认解锁";
            boolean submitted=false;
            try{
                remote.wakeForPatrol(false);
                if(waitingPass!=pass || remote!=service)return;
                if(!PatrolWake.isReady(this)){
                    value=WakeSecret.read(prefs,method);
                    if(waitingPass!=pass || remote!=service || !WakeSecret.automatic(prefs))return;
                    submitted=true;
                    result=remote.submitUnlock(method,value);
                }
            }catch(Exception | LinkageError ignored){result="解锁配置或服务不可用，请重新设置"; }
            finally{
                if(value!=null)Arrays.fill(value,(byte)0);
                final String failure=result;
                final boolean attempted=submitted;
                runOnUiThread(()->{
                    if(destroying || waitingPass!=pass)return;
                    unlockInFlight=false;
                    if(PatrolWake.isReady(this)){
                        handlePatrolAlarm(pass);
                    }else{
                        if(attempted)prefs.edit().putBoolean("patrolUnlock",false).apply();
                        wakeFailure(failure.isEmpty()?"手机仍锁定，请手动解锁":failure);
                    }
                });
            }
        });
    }
    private void cancelPatrolWait(){
        serverWaitUntil=0;
        cancelRemoteWake();
        if(unlockInFlight && service!=null){
            try{service.cancelUnlock();}catch(Exception ignored){}
        }
        unlockInFlight=false;
        if(waitingPass!=null && waitingPass.test)stopPatrol();
        timer.removeCallbacks(scheduledPass);
        PatrolWake.cancel(this);
        PatrolAlarmReceiver.cancel(this);
        waitingPass=null;nextPass=0;
        checkingPatrolWake=false;waitingForUnlock=false;requestedTrustedDismissal=false;openedPatrolWindow=false;
    }
    void patrolWakeSettingsChanged(){
        if(waitingPass==null)return;
        PatrolWake.cancel(this);
        checkingPatrolWake=false;
        retryPatrolWait();
    }
    void scheduleFlowTest(int minutes){
        if(!canStartTask() || waitingPass!=null){msg("请先结束当前任务或定时测试");return;}
        if(entry.isEmpty()){msg("请先在「设置」中选择游戏启动入口");return;}
        desk.clearRunLog();
        task=new TaskRun();
        task.flowTest=true;
        repeat=true;
        sleeping=!live || !entry.equals(activeEntry);
        try{
            armPatrol();
            schedulePatrolWait(minutes*60000L,false);
        }catch(RuntimeException error){launchFailed("无法安排流程测试 · "+error);return;}
        String message="流程测试已安排 · "+minutes+" 分钟后上线";
        desk.tab(1);desk.refreshRunControl();desk.log(message);msg(message);
    }
    private int wakeTestDelay;
    void testPatrolWake(){
        if(!canStartTask() || waitingPass!=null){msg("请先停止任务并完成当前操作");return;}
        if(!WakeSecret.enabled(devicePrefs())){msg("请先开启自动解锁");return;}
        if(!WakeSecret.automatic(devicePrefs()) && getSystemService(KeyguardManager.class).isDeviceSecure()){
            msg("本机设有安全锁，请先配置解锁方式");return;
        }
        new AlertDialog.Builder(this).setTitle("测试唤醒解锁")
                .setMessage("手机将自动锁屏并在所选时间后唤醒。排查后台冻结建议选 15 秒。期间请勿操作手机，若未成功请手动解锁。不会打开游戏。")
                .setNegativeButton("取消",null)
                .setNeutralButton("0.5 秒",(dialog,which)->startWakeTest(500))
                .setPositiveButton("15 秒",(dialog,which)->startWakeTest(15000)).show();
    }
    private void startWakeTest(int delay){
        if(!canStartTask() || waitingPass!=null)return;
        if(!controlAvailable()){msg("请先在首页授权 Shizuku 或 Root");return;}
        wakeTestDelay=delay;
        lockingForTest=true;
        if(service==null)connectService(ServiceAction.WAKE);
        else lockAndTest();
    }
    private void lockAndTest(){
        IScreen remote=service;
        try{startForegroundService(new Intent(this,PatrolService.class).setAction("test_wake"));}
        catch(RuntimeException e){wakeFailure("无法启动唤醒测试服务");return;}
        devicePrefs().edit().putString("wakeResult","正在测试唤醒解锁…").apply();
        worker.execute(()->{
            boolean off=false;
            try{
                if(remote==null || remote!=service || !remote.sleepScreen())throw new IOException();
                PowerManager pm=getSystemService(PowerManager.class);
                KeyguardManager km=getSystemService(KeyguardManager.class);
                for(int i=0;i<40;i++){
                    if(!pm.isInteractive() && (!km.isDeviceSecure() || km.isDeviceLocked())){off=true;break;}
                    Thread.sleep(75);
                }
            }catch(Exception ignored){}
            boolean locked=off;
            runOnUiThread(()->{
                if(destroying || !lockingForTest)return;
                if(!locked){
                    PatrolWake.wake(this);
                    wakeFailure("未确认锁屏，请检查 Shizuku 或 Root 服务及系统锁屏延时");return;
                }
                schedulePatrolWait(wakeTestDelay,true);
                lockingForTest=false;
            });
        });
    }
    void syncStations(){
        if(!canStartTask()){msg("请等待当前操作结束后同步");return;}
        if(entry.isEmpty()){msg("请先在「设置」中选择游戏启动入口");return;}
        cancelPendingGameClose();
        desk.clearRunLog();
        task=new TaskRun();
        task.inspectOnly=true;
        Diagnostics.event("task.sync");
        repeat=false;
        desk.refreshRunControl();
        beginRound();
        if(nativeMode() || !live || !entry.equals(activeEntry)){startOnLaunch=true;open();}
        else collect();
    }
    void startFromConsole(){
        if(taskActive()){stopFromConsole();return;}
        if(!canStartTask()){msg("请等待当前操作结束");return;}
        stopRotation();
        cancelPatrolWait();
        cancelPendingGameClose();
        List<String> selected=Profiles.visible(this);
        if(selected.size()>1){
            if(!canChangeEntry()){msg("请先关闭当前游戏，再开始多分身任务");return;}
            try{Profiles.prepare(this,selected);}
            catch(RuntimeException error){msg(error.getMessage());return;}
            advanceProfiles();
            return;
        }
        TaskPlan plan=new TaskPlan(getPreferences(0));
        if(!plan.error().isEmpty()){msg(plan.error());return;}
        if(plan.mode==TaskPlan.TIMER && entry.isEmpty()){msg("请先在「设置」中选择游戏启动入口");return;}
        desk.clearRunLog();
        task=new TaskRun();repeat=plan.mode!=TaskPlan.ONCE;
        task.singleMode=plan.mode;
        trackPlan(repeat);
        task.exclusions=plan.schedule();
        if(Diagnostics.enabled())Diagnostics.event("task.start mode="+plan.mode);
        desk.refreshRunControl();
        try{
            if(repeat)armPatrol();
            if(deferAutoLogin())return;
            if(plan.mode==TaskPlan.TIMER){
                task.timerPlan=plan;
                sleeping=!live || !entry.equals(activeEntry);
                long now=System.currentTimeMillis();
                long target=plan.next(now,0,java.time.ZoneId.systemDefault());
                schedulePatrolWait(target-now,false);
                updateKeepAwake();
                desk.refresh();
                msg("定时任务 · 下次上线时间 "+Console.stamp(nextPass));
                return;
            }
        }catch(RuntimeException e){launchFailed("无法安排任务 · "+e);return;}
        beginRound();
        if(nativeMode() || !live || !entry.equals(activeEntry)){startOnLaunch=true;open();}else collect();
    }
    // Only normal completion enters here. Stop, failure and activity teardown never lock.
    private void completeRound(){
        Diagnostics.event("task.round.completed");
        if(task==null || roundLock==null)return;
        if(!task.inspectOnly && !task.flowTest)Diagnostics.complete();
        long remaining=repeat && waitingPass!=null?waitingPass.remaining():Long.MAX_VALUE;
        boolean lock=lockPolicy.shouldLock(devicePrefs().getBoolean(RoundLockPolicy.KEY,false),
                task.inspectOnly,task.flowTest,remaining);
        if(repeat){
            endRound();
            desk.runLog.save();
            desk.refreshRunControl();
        }else{
            desk.log(task.inspectOnly?"四站状态已同步":task.flowTest?"流程测试已结束":"任务已完成");
            finishTask();
        }
        lockAfterRound(lock);
    }
    private void lockAfterRound(boolean lock){
        if(!lock || destroying || !PatrolWake.isReady(this))return;
        IScreen remote=service;
        worker.execute(()->{
            boolean confirmed=false;
            try{
                if(remote==null || remote!=service || !remote.sleepScreen())throw new IOException();
                PowerManager pm=getSystemService(PowerManager.class);
                KeyguardManager km=getSystemService(KeyguardManager.class);
                for(int i=0;i<40;i++){
                    if(!pm.isInteractive() && (!km.isDeviceSecure() || km.isDeviceLocked())){
                        confirmed=true;break;
                    }
                    Thread.sleep(75);
                }
            }catch(Exception ignored){}
            if(!confirmed)runOnUiThread(()->{
                if(!destroying && roundLock==null)msg("未确认自动锁屏，请检查 Shizuku 或 Root 服务及系统锁屏延时");
            });
        });
    }
    private String captureState(String step){
        return step+"\n控制器="+(usingRoot()?"Root":"Shizuku")+" 模式="+(live?displayMode:"未连接")
                +"\n"+(gameFrames==null?"无渲染器":gameFrames.diagnosticState());
    }
    void reportStall(TaskTrace trace,int epoch,Bitmap frame,String state){
        runOnUiThread(()->{
            if(destroying || task==null || task.trace!=trace || task.cancelled || epoch!=Diagnostics.recording()){
                Diagnostics.release(frame);return;
            }
            desk.log("持续未识别到游戏画面 · 已记录诊断步骤，继续等待");
            Diagnostics.observation(trace.id,IncidentPolicy.Kind.STUCK,captureState(state),frame);
        });
    }
    private void stopFromConsole(){
        TaskRun run=task;
        if(run==null)return;
        String state=null;
        // Stop the run before recording the final state. Game frames belong to the debug session.
        synchronized(run.trace){
            run.cancel();
            if(run.trace.policy.finish(Diagnostics.recording())){
                state=run.trace.state();
            }
        }
        stopRotation();
        desk.log("任务已停止");
        if(state!=null)Diagnostics.observation(run.trace.id,IncidentPolicy.Kind.STOP,captureState(state),null);
        finishTask();
        msg("任务已停止");
    }
    private void finishTask(){finishTask(false);}
    private void finishTask(boolean preservingWait){
        cancelStartup();
        if(service!=null)try{service.cancelNative();}catch(Exception ignored){}
        if(Diagnostics.enabled())Diagnostics.event("task.finish preserve="+preservingWait);
        cancelPendingGameClose();
        if(task!=null){
            if(!destroying && !task.flowTest && !task.inspectOnly)trackPlan(false);
            task.cancel();
            task.trace.policy.finish(-1);
            Diagnostics.endTask(task.trace.id);
            task=null;desk.runLog.save();
        }
        if(startOnLaunch){
            if(permissionAction==ServiceAction.OPEN)permissionAction=null;
            if(openAfterBind && binding!=null)cancelBinding();
            openAfterBind=false;
            startOnLaunch=false;
            if(appChooser!=null)appChooser.dismiss();
        }
        repeat=false;startOnLaunch=false;sleeping=false;waitForGame=false;nextPass=0;
        if(preservingWait){
            timer.removeCallbacks(scheduledPass);
            PatrolWake.cancel(this);
        }else cancelPatrolWait();
        endRound();
        stopPatrol();
        if(!destroying)desk.refreshRunControl();
    }
    private boolean scheduleNext(LoginTiming timing){
        long now=System.currentTimeMillis(),first=Long.MAX_VALUE;
        SharedPreferences prefs=getPreferences(0);
        if(task.timerPlan!=null){
            long next=task.timerPlan.next(now,task.plannedStart,java.time.ZoneId.systemDefault());
            recordNext(next-now);
            return true;
        }
        boolean online="联机最高时薪".equals(prefs.getString("manufacturingPreset",""));
        boolean unknown=false;
        for(int i=0;i<DEPT.length;i++){
            long end=prefs.getLong("end"+i,0);
            if(end>0){
                first=Math.min(first,end);
                continue;
            }
            String recipe=prefs.getString("recipe"+i,"");
            String state=prefs.getString("state"+i,"");
            if(LoginTiming.needsRecheck(online,recipe,state))unknown=true;
        }
        if(!unknown && first==Long.MAX_VALUE){
            String message="四站均已空闲且不再制造，巡检已结束";
            desk.log(message);msg(message);
            return false;
        }
        long delay=first==Long.MAX_VALUE?300000L:LoginTiming.delay(first-now,timing.seconds,timing.late);
        if(unknown)delay=Math.min(delay,300000L);
        recordNext(delay);
        return true;
    }
    private void cancelPendingGameClose(){
        if(pendingGameClose!=null){
            timer.removeCallbacks(pendingGameClose);
            pendingGameClose=null;
        }
    }
    private void closeGameAfterRound(int seconds){
        IScreen remote=service;
        GameFrames frames=gameFrames;
        String component=activeEntry;
        if(remote==null || component.isEmpty()){launchFailed("控制服务已断开，无法关闭游戏。");return;}
        pendingGameClose=()->{
            pendingGameClose=null;
            if(!destroying && remote==service && frames==gameFrames && component.equals(activeEntry)){
                closeGame(remote,component);
            }
        };
        timer.postDelayed(pendingGameClose,seconds*1000L);
        String message=seconds==0?"本轮已完成，正在关闭游戏":"流程完毕，游戏将在"+seconds+"秒后自动关闭";
        desk.log(message);msg(message);
        desk.refreshRunControl();
    }
    void closeGameNow(){
        if(binding!=null && connection!=null)return;
        if(destroying || closingService || closingGame || closeAfterBind!=null)return;
        stopRotation();
        String component=live?activeEntry:entry;
        if(component.isEmpty()){msg("请先选择要关闭的游戏。");return;}
        finishTask();
        if(service!=null){
            closeGame(service,component);
            return;
        }
        closeAfterBind=component;
        if(permissionAction!=null)permissionAction=ServiceAction.CLOSE_GAME;
        else connectService(ServiceAction.CLOSE_GAME);
    }
    private void closeGame(IScreen remote,String component){
        closingGame=true;
        msg("正在关闭游戏…");
        desk.refreshRunControl();
        worker.execute(()->{
            String error;
            boolean screenClosed;
            try{
                if(remote!=service)throw new IOException("控制服务已断开");
                String target=usePicker(GuidePolicy.GAME) && component.startsWith(GuidePolicy.GAME+"/")
                        ?Pinky.component(component):component;
                error=remote.closeScreenAndStopGame(target);
                screenClosed=!error.startsWith("关闭虚拟屏失败") && !error.startsWith("无效启动入口");
            }catch(Exception e){
                error=e.toString();
                screenClosed=false;
            }
            String failure=error;
            boolean clearPreview=screenClosed;
            runOnUiThread(()->{
                closingGame=false;
                if(destroying || remote!=service)return;
                if(clearPreview)clearScreen();
                if(failure.isEmpty()){
                    desk.serviceAdvice("游戏已关闭");
                    msg("游戏已关闭");
                    if(rotating){
                        boolean success=!rotatingClose;
                        rotatingClose=false;
                        advanceProfiles();
                        long remaining=waitingPass==null?Long.MAX_VALUE:waitingPass.remaining();
                        if(success)lockAfterRound(lockPolicy.shouldLock(devicePrefs().getBoolean(
                                RoundLockPolicy.KEY,false),false,false,remaining));
                        return;
                    }
                    if(taskActive()){
                        sleeping=repeat;
                        completeRound();
                        if(repeat)retryPatrolWait();
                    }
                }else{
                    if(rotating)stopRotation();
                    String report="关闭游戏失败 · "+failure;
                    if(!taskActive())desk.serviceAdvice(report);
                    launchFailed(report);
                }
                desk.refreshRunControl();
            });
        });
    }
    int dp(float x){return Math.round(getResources().getDisplayMetrics().density*x);}
    void msg(String s){if(destroying)return;Diagnostics.step("ui.message",s);status.setText(s);if(desk!=null && desk.active!=1)Toast.makeText(this,s,Toast.LENGTH_SHORT).show();}
    void chooseApp(){chooseApp(false);}
    private void chooseApp(boolean openOnSelect){
        if(choosingApp)return;
        if(busy || serviceTransitioning() || (taskActive() && !openOnSelect)){
            msg("请先停止巡检并完成当前操作。");return;
        }
        if(live){msg("请先关闭当前游戏，再切换应用或分身。");return;}
        if(!usePicker(GuidePolicy.GAME) && service==null && !openOnSelect && (rootSelected || (shizukuRunning() && shizukuGranted()))){
            connectService(ServiceAction.PICK);return;
        }
        choosingApp=true;
        IScreen remote=service;
        if(remote==null || usePicker(GuidePolicy.GAME)){showPicker(openOnSelect,new String[0]);return;}
        worker.execute(()->{
            String[] entries;
            try{entries=remote.cloneLaunchers();}catch(Exception ignored){entries=new String[0];}
            String[] found=entries;
            runOnUiThread(()->{
                if(!destroying && choosingApp){
                    catalog.update(found);
                    showPicker(openOnSelect,found);
                }
            });
        });
    }
    private void showPicker(boolean openOnSelect,String[] clones){
        Intent query=new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        PackageManager pm=getPackageManager();
        List<android.content.pm.ResolveInfo> apps=new ArrayList<>(pm.queryIntentActivities(query,0));
        apps.removeIf(app->app.activityInfo==null || getPackageName().equals(app.activityInfo.packageName));
        apps.sort(new android.content.pm.ResolveInfo.DisplayNameComparator(pm));
        apps.sort(Comparator.comparingInt(app->GuidePolicy.GAME.equals(app.activityInfo.packageName)?0:1));
        List<String> entries=new ArrayList<>(),labels=new ArrayList<>(),packages=new ArrayList<>();
        Set<String> seen=new HashSet<>(),listed=new HashSet<>();
        for(android.content.pm.ResolveInfo app:apps){
            android.content.pm.ActivityInfo info=app.activityInfo;
            String base=new ComponentName(info.packageName,info.name).flattenToString();
            if(!seen.add(base))continue;
            String label=app.loadLabel(pm).toString();
            entries.add(base);packages.add(info.packageName);labels.add(label);
            if((info.applicationInfo.flags & android.content.pm.ApplicationInfo.FLAG_SYSTEM)!=0 || !listed.add(info.packageName))continue;
            int n=0;
            if(usePicker(info.packageName))continue;
            for(String clone:clones){
                if(!clone.startsWith(info.packageName+"/"))continue;
                entries.add(clone);packages.add(info.packageName+"@"+Pinky.user(clone));
                labels.add(label+"（分身"+(++n==1?"":" "+n)+"）");
            }
        }
        if(entries.isEmpty()){choosingApp=false;launchFailed("当前用户下没有可见的桌面应用入口。");return;}
        android.widget.ArrayAdapter<String> adapter=new android.widget.ArrayAdapter<String>(this,
                android.R.layout.simple_list_item_2,android.R.id.text1,labels){
            @Override public View getView(int i,View reuse,ViewGroup parent){
                View row=super.getView(i,reuse,parent);
                TextView title=row.findViewById(android.R.id.text1),sub=row.findViewById(android.R.id.text2);
                title.setSingleLine(false);title.setMaxLines(2);
                sub.setText((entries.get(i).equals(entry)?"已选 · ":"")+packages.get(i));
                return row;
            }
        };
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle("选择本机应用").setAdapter(adapter,(ignored,i)->{
            choosingApp=false;
            if(live || busy || closingGame || (taskActive() && !openOnSelect)){msg("请先完成当前操作。");return;}
            cancelPendingGameClose();
            String label=labels.get(i);
            if(!openOnSelect && !usePicker(GuidePolicy.GAME)){
                chooseDirect(entries.get(i),label);
                msg("已选择 "+label+"。");
                return;
            }
            entry=entries.get(i);
            getPreferences(0).edit().putString("entry",entry).putString("entryLabel",label).remove("confirmDirect").apply();
            desk.home.refresh();
            if(openOnSelect)open();
            else msg("已选择 "+label+"。");
        }).setNegativeButton(openOnSelect && taskActive()?"停止任务":"取消",null).create();
        dialog.setOnDismissListener(ignored->{
            appChooser=null;
            boolean canceled=choosingApp;
            choosingApp=false;
            if(canceled && openOnSelect && startOnLaunch && taskActive())stopFromConsole();
        });
        appChooser=dialog;
        dialog.show();
    }
    private static final class StartupGap extends InterruptedException {}
    private static final long FRAME_WAIT_MS=VirtualStart.WAIT;
    private static final int FRAME_RETRIES=VirtualStart.RETRIES;
    Bitmap taskFrame() throws Exception {return taskFrame(null);}
    Bitmap taskFrame(long[] stamp) throws Exception {
        if(nativeMode()){
            checkTaskCancellation();
            long[] info=stamp==null?new long[2]:stamp;
            Bitmap next=service.nativeFrame(info);
            try{checkTaskCancellation();}catch(InterruptedException stopped){Diagnostics.release(next);throw stopped;}
            if(next==null){
                Diagnostics.event("native.frame.failure stage="+info[0]);
                throw new IOException("原生屏不可用，已停止。"+NativeScreen.reason(info[0]));
            }
            nativeToken=info[0];
            if(privatePayment.get()==null)Diagnostics.frame(activePackage,next,info,true);
            return next;
        }
        long started=SystemClock.elapsedRealtime();
        for(int retry=0;retry<=FRAME_RETRIES;retry++){
            checkTaskCancellation();
            if(retry>0)progress("等待游戏画面超时 · 正在重新检测画面（"+retry+"/"+FRAME_RETRIES+"）");
            TaskRun current=workerTask.get();
            boolean early=current!=null && current.opening!=null;
            Bitmap frame=waitForFrame(stamp,early,SystemClock.elapsedRealtime()+FRAME_WAIT_MS);
            if(early && frame==null)throw new StartupGap();
            if(frame!=null){
                if(privatePayment.get()==null)Diagnostics.frame(activePackage,frame,stamp,false);
                if(SystemClock.elapsedRealtime()-started>=2000)progress("已获取游戏画面 · 继续识别");
                return frame;
            }
        }
        throw new IOException("等待游戏画面超时，已重试 3 次");
    }
    // Optional navigation has its own short deadline and no startup retry messages.
    Bitmap balanceFrame(long[] stamp,long deadline)throws Exception{
        return nativeMode()?taskFrame(stamp):waitForFrame(stamp,false,deadline);
    }
    private Bitmap waitForFrame(long[] stamp,boolean early,long deadline) throws Exception {
        while(SystemClock.elapsedRealtime()<deadline){
            checkTaskCancellation();
            CompletableFuture<Bitmap> grab=new CompletableFuture<>();
            runOnUiThread(()->{
                if(grab.isDone())return;
                try{
                    if(!live || isDestroyed() || gameFrames==null)throw new IllegalStateException("虚拟屏已关闭");
                    Bitmap frame=gameFrames.snapshot(stamp);
                    if(!grab.complete(frame) && frame!=null)frame.recycle();
                }catch(RuntimeException e){grab.completeExceptionally(e);}
            });
            Bitmap result;
            try{result=grab.get(Math.max(1,deadline-SystemClock.elapsedRealtime()),TimeUnit.MILLISECONDS);}
            catch(InterruptedException | TimeoutException e){
                if(!grab.cancel(false) && !grab.isCompletedExceptionally()){
                    Bitmap unused=grab.getNow(null);
                    if(unused!=null)unused.recycle();
                }
                if(e instanceof TimeoutException)return null;
                throw e;
            }
            if(result!=null){
                if(!early || GameFrames.picture(result))return result;
                result.recycle();
            }
            Thread.sleep(200);
        }
        return null;
    }
    private final ThreadLocal<Boolean> privatePayment=new ThreadLocal<>();
    void paymentPrivacy(boolean active){
        if(active)privatePayment.set(true);else privatePayment.remove();
    }
    boolean matchesProfile(SharedPreferences prefs){
        return prefs==getPreferences(0) && entry.equals(activeEntry) && profileId().equals(Profiles.id(this))
                && (!prefs.contains("boundTarget") && Profiles.ids(this).size()==1 || Profiles.bindCurrent(this,prefs));
    }
    boolean hasGameSecret(){
        return matchesProfile(getPreferences(0))
                && profileFile("secondary_game").contains("sealed");
    }
    int fillGameEditor()throws Exception{
        TaskRun run=workerTask.get();
        IScreen remote=service;
        if(run==null || run!=task || remote==null || !hasGameSecret())return 0;
        requireRoundService(run.roundService,remote);
        byte[] data;
        try{data=GameSecret.read(profileFile("secondary_game"),secretAlias());}
        catch(Exception invalid){return 0;}
        try{
            java.nio.CharBuffer decoded=java.nio.charset.StandardCharsets.UTF_8.decode(java.nio.ByteBuffer.wrap(data));
            int size=decoded.remaining();
            if(decoded.hasArray())java.util.Arrays.fill(decoded.array(),(char)0);
            checkTaskCancellation();
            boolean ok=remote.fillGameEditor(nativeMode(),data);
            requireRoundService(run.roundService,remote);
            return ok?size:0;
        }finally{java.util.Arrays.fill(data,(byte)0);}
    }
    void taskTap(int x,int y) throws Exception {
        TaskRun run=workerTask.get();
        taskGesture(x,y,x,y,0,run==null?null:run.roundService,false);
    }
    void taskRecipeScroll(int x,int y,int endX,int endY,int duration) throws Exception {
        TaskRun run=workerTask.get();
        taskGesture(x,y,endX,endY,duration,run==null?null:run.roundService,true);
    }
    private void taskGesture(int x,int y,int endX,int endY,int duration,IScreen original,boolean recipeScroll) throws Exception {
        TaskRun current=workerTask.get();
        if(current!=null)current.opening=null;
        IScreen remote=service;
        checkTaskCancellation();
        if(remote==null)throw new IOException("控制服务已断开");
        if(Diagnostics.enabled())Diagnostics.event("task.gesture "+x+","+y+" -> "+endX+","+endY+" duration="+duration);
        Diagnostics.input(x,y,endX,endY,duration);
        requireRoundService(original,remote);
        String error;
        if(!nativeMode())error=remote.gesture(x,y,endX,endY,duration);
        else if(recipeScroll && x==endX)error=remote.nativeRecipeScroll(nativeToken,x,y,endY,duration);
        else error=remote.nativeGesture(nativeToken,x,y,endX,endY,duration);
        requireRoundService(original,remote);
        if(!error.isEmpty())Diagnostics.step("gesture.error",error);
        checkTaskCancellation();
        if(NativeScreen.CHANGED_BEFORE_INPUT.equals(error) || error.startsWith(NativeScreen.CHANGED_BEFORE_INPUT+" ")){
            if(Diagnostics.enabled())Diagnostics.event("native.input recipeScroll="+recipeScroll+" "+error);
            throw new CollectTask.FrameChanged();
        }
        if(!error.isEmpty())throw new IOException(error);
    }
    private void requireRoundService(IScreen original,IScreen remote)throws Exception{
        checkTaskCancellation();
        if(remote==null || remote!=service || !ServiceGuard.current(original,remote,remote.asBinder().isBinderAlive()))
            throw new IOException("控制服务已断开或发生切换，请核对游戏画面后重新启动任务");
    }
    void collect(){
        if(!guideFinished)return;
        if(deferAutoLogin())return;
        if(startup!=null && !nativeMode() && live && entry.equals(activeEntry)){
            startOnLaunch=true;progress("等待虚拟屏启动画面");return;
        }
        if(reconnect==null)reconnect=new ReconnectPrompt(this);
        boolean inspectOnly=task!=null && task.inspectOnly;
        if(!live || busy){launchFailed("请打开游戏并回到实时预览。");return;}
        if(!entry.equals(activeEntry)){launchFailed("请先打开当前选定的应用。");return;}
        cancelPendingGameClose();
        if(task==null){desk.clearRunLog();task=new TaskRun();}
        beginRound();
        refreshGameAudio();
        TaskRun run=task;
        run.roundService=service;
        HaffBalance.Observer balance=new HaffBalance.Observer(getPreferences(0),activeEntry);
        timer.removeCallbacks(scheduledPass);busy=true;msg("正在读取游戏画面…");desk.refreshRunControl();
        executeTaskWork(run,()->{
            String result="";
            boolean failed=false;
            Bitmap stopped=null;
            int epoch=Diagnostics.recording();
            run.trace.reset();
            String context="初始化文字识别";
            try{
                checkTaskCancellation();
                try(LineReader reader=new LineReader(this)){
                    checkTaskCancellation();
                    progress("文字识别引擎已就绪");
                    CollectTask collector=new CollectTask(this,reader,run.trace,balance);
                    result=collector.run(inspectOnly,run.flowTest);
                    stopped=collector.failureFrame;
                    epoch=collector.failureEpoch;
                    failed=result.startsWith("已暂停");
                    if(failed)context=collector.context();
                }
            }catch(StartupGap gap){
                // A splash can render correctly before the game goes black. No input has run.
                runOnUiThread(()->{
                    busy=false;
                    if(destroying || task!=run || run.cancelled)return;
                    if(run.opening==null || !live || gameFrames==null || !entry.equals(activeEntry)){
                        startupFailure("启动画面已失效");return;
                    }
                    startup=run.opening;run.opening=null;
                    startOnLaunch=true;gameFrames.startProbe();checkStartup();
                });
                return;
            }catch(LinkageError e){
                Diagnostics.error("task.linkage",e);
                android.util.Log.e("DeltaTask","任务运行库加载失败",e);
                failed=true;
                result="文字识别运行库加载失败，请检查安装包是否完整并与手机架构兼容";
            }catch(Exception e){
                if(!run.cancelled){
                    Diagnostics.error("task.execute",e);
                    result=e.getMessage()==null?e.toString():e.getMessage();
                    failed=true;
                }
            }
            final String report=result;
            final boolean error=failed;
            final Bitmap stoppedFrame=stopped;
            final int stoppedEpoch=epoch;
            final String incidentContext=context;
            runOnUiThread(()->{
                busy=false;
                if(destroying || task!=run){
                    Diagnostics.release(stoppedFrame);
                    if(!destroying)desk.refreshRunControl();
                    return;
                }
                if(error){
                    if(stoppedEpoch==Diagnostics.recording())launchFailed(report,stoppedFrame,incidentContext);
                    else{
                        Diagnostics.release(stoppedFrame);
                        launchFailed(report,null,"调试状态发生变化，未保留之前的画面");
                    }
                    return;
                }
                android.util.Log.i("DeltaTask",report);
                desk.log(report);msg(report);
                LoginTiming timing=new LoginTiming(getPreferences(0));
                boolean continuePatrol;
                try{continuePatrol=!inspectOnly && !run.flowTest && repeat && scheduleNext(timing);}
                catch(RuntimeException e){launchFailed("无法安排下一轮 · "+e.getMessage());return;}
                repeat=continuePatrol;
                if(!inspectOnly && !run.flowTest)PatrolService.roundCompleted(this);
                if(inspectOnly)msg("四站状态已同步");
                if(rotating){
                    if(!repeat)getPreferences(0).edit().putString("rotationStatus","已完成").apply();
                    closeGameAfterRound(0);
                }else if(!inspectOnly && timing.autoClose && LoginTiming.canClose(timing.closeSeconds,
                        continuePatrol?nextPass-System.currentTimeMillis():Long.MAX_VALUE)){
                    closeGameAfterRound(timing.closeSeconds);
                }else{
                    if(continuePatrol && timing.autoClose)progress("下一轮即将开始，保留游戏");
                    completeRound();
                }
            });
        });
    }
    static final String[] DEPT=FlowRecovery.STATIONS;
    private List<List<String>> bundled;
    synchronized List<List<String>> recipeCatalog()throws IOException{
        if(bundled==null){
            try{bundled=RecipeAccess.bundled(getAssets());}
            catch(org.json.JSONException | NoSuchElementException e){throw new IOException("配方目录读取失败",e);}
        }
        return bundled;
    }
    void launchFailed(String text){
        launchFailed(text,null,"服务、任务调度或游戏启动");
    }
    private void launchFailed(String text,Bitmap stopped,String context){
        if(SystemPicker.CHANGED.equals(text))getPreferences(0).edit().putInt("pickerOrdinal",0).putInt("pickerCount",-1).apply();
        if(!rootSelected && (text.contains("服务已断开") || text.contains("服务连接中断")
                || text.contains("DeadObjectException") || text.contains("Shizuku 服务重试后仍")))
            desk.serviceAdvice("控制服务连接中断。请完全关闭特勤处助手和 Shizuku，然后先启动 Shizuku，再打开助手。");
        boolean pickerFailure=SystemPicker.UNSUPPORTED.equals(text)||SystemPicker.CHANGED.equals(text);
        if(!taskActive() && (VirtualStart.OCCUPIED.equals(text)||pickerFailure))desk.serviceAdvice(text);
        if(pickerFailure&&!destroying&&desk.active==1)
            Toast.makeText(this,text,Toast.LENGTH_LONG).show();
        Diagnostics.step("ERROR launchFailed",text);
        if(testWaiting()){Diagnostics.release(stopped);wakeFailure(text);return;}
        Diagnostics.release(stopped);
        if(!destroying){
            if(task!=null)task.trace.policy.finish(Diagnostics.recording());
            Diagnostics.failure(text,taskActive()?desk.runLog.text():"",captureState(context));
        }
        if(taskActive()){
            String report=text.startsWith("已暂停")?text:"已暂停："+text;
            desk.log(report);
            if(rotating){
                getPreferences(0).edit().remove("rotationDue").putString("rotationStatus",report).apply();
                PatrolService.problem(this,report);
                if(live && service!=null && !rotatingClose){
                    rotatingClose=true;closeGame(service,activeEntry);
                }else advanceProfiles();
                return;
            }
            boolean interrupted=repeat && !task.flowTest && !task.inspectOnly;
            finishTask();
            if(interrupted){trackPlan(true);desk.refreshRunControl();}
            android.util.Log.w("DeltaTask",report);
            msg(report);PatrolService.problem(this,report);
        }else msg(text);
    }
    boolean serviceTransitioning(){return permissionAction!=null || binding!=null || closingService || closingGame;}
    boolean shizukuRunning(){
        try{return Shizuku.pingBinder();}catch(RuntimeException e){return false;}
    }
    boolean shizukuGranted(){
        try{return shizukuRunning() && Shizuku.checkSelfPermission()==PackageManager.PERMISSION_GRANTED;}
        catch(RuntimeException e){return false;}
    }
    void authorizeService(){selectControl(false);}
    void authorizeRoot(){selectControl(true);}
    private void selectControl(boolean root){
        if(!canStartTask() || UnlockRecorder.recording() || pendingGameClose!=null){
            msg("请先完成当前任务或录制。");return;
        }
        if(live){msg("切换授权方式前，请先关闭控制服务。");return;}
        connectService(ServiceAction.AUTHORIZE,root);
    }
    void loadScreenService(){connectService(ServiceAction.LOAD);}
    void bindWakeService(){connectService(ServiceAction.WAKE);}
    void open(){
        if(!guideFinished)return;
        if(taskActive() && !startOnLaunch){msg("请先停止任务。");return;}
        if(busy || closingGame){msg("请等待当前操作完成。");return;}
        cancelPendingGameClose();
        if(entry.isEmpty()){chooseApp(true);return;}
        if(!(entry.startsWith(GuidePolicy.GAME+"/") && usePicker(GuidePolicy.GAME)) && catalog.missing(entry)){
            launchFailed("未检测到已选分身，请在首页重新选择。");return;
        }
        connectService(ServiceAction.OPEN);
    }
    private void connectService(ServiceAction action){connectService(action,rootSelected);}
    private void connectService(ServiceAction action,boolean root){
        if(Diagnostics.enabled())Diagnostics.event("service.request action="+action+" root="+root+" busy="+busy+" bound="+bound);
        if(destroying || closingService || closingGame || (binding!=null && connection!=null)
                || (action!=ServiceAction.CLOSE_GAME && (busy || choosingApp)) || permissionAction!=null)return;
        if(action!=ServiceAction.WAKE && taskActive() && (action!=ServiceAction.OPEN || !startOnLaunch)){
            msg("请先停止任务。");return;
        }
        try{
            if(Diagnostics.enabled() && !root){
                try{
                    boolean running=shizukuRunning();
                    Diagnostics.event("shizuku.running="+running+" granted="+shizukuGranted()
                            +" version="+(running?Shizuku.getVersion():-1));
                }catch(RuntimeException failure){Diagnostics.error("shizuku.state",failure);}
            }
            if(!root && !shizukuRunning()){closeAfterBind=null;launchFailed("请启动 Shizuku 13，或在首页选择 Root。");return;}
            if(!root && !shizukuGranted()){
                if(Shizuku.shouldShowRequestPermissionRationale()){
                    closeAfterBind=null;
                    launchFailed("请在 Shizuku 的应用管理中允许特勤处助手。");return;
                }
                permissionAction=action;Shizuku.requestPermission(++permissionRequest);return;
            }
            // A death callback may still be queued. Never route a new launch through
            // a dead connection, or reissue an operation from a running session.
            if(service!=null && !service.asBinder().isBinderAlive() && connection!=null){
                if(live || busy || binding!=null || action!=ServiceAction.OPEN){
                    bindingFailed(connection,"控制服务已断开，请重新加载。");return;
                }
                boolean opening=openAfterBind;
                ScreenConnection dead=detachScreenService();
                dead.release();
                openAfterBind=opening;
            }
            if(service!=null && action!=ServiceAction.AUTHORIZE){
                if(action==ServiceAction.CLOSE_GAME)closeBoundGame();
                else if(action==ServiceAction.SEARCH)runSearch();
                else if(action==ServiceAction.OPEN)launch();
                return;
            }
            if(action==ServiceAction.CLOSE_GAME)openAfterBind=false;
            searchAfterBind=action==ServiceAction.SEARCH;
            pickAfterBind=action==ServiceAction.PICK;
            openAfterBind|=action==ServiceAction.OPEN;
            if(binding!=null)return;
            if(root)startBinding(new ScreenConnection(true,false));
            else startIndependent();
        }catch(Exception e){
            Diagnostics.error("service.connect",e);
            permissionAction=null;
            closeAfterBind=null;
            if(binding!=null)bindingFailed(binding,"服务连接失败 · "+e);
            else launchFailed("服务启动失败 · "+e);
        }
    }
    // Only bootstrap may fall back. Once connected, the peer may already
    // have accepted a launch, input, or purchase; never replay it here.
    private void startIndependent(){
        ScreenConnection attempt=new ScreenConnection(false,false);
        binding=attempt;
        bound=true;
        msg("正在连接独立控制服务…");
        attempt.compat=CompatLink.independent(this,new CompatLink.Listener(){
            public void ready(IBinder binder){
                if(binding!=attempt || attempt.released || destroying)return;
                attempt.onServiceConnected(null,binder);
            }
            public void lost(String reason){
                if(attempt.released || destroying)return;
                if(connection==attempt){
                    bindingFailed(attempt,"独立控制服务已断开 · "+reason);
                }else if(binding==attempt){
                    attempt.release();
                    if(!attempt.compat.canFallback()){
                        bindingFailed(attempt,"无法连接独立控制服务 · "+reason);
                        return;
                    }
                    Diagnostics.event("bind.direct.fallback "+reason);
                    progress("正在改用 Shizuku 标准连接");
                    startBinding(new ScreenConnection(false,false));
                }
            }
        });
        attempt.compat.start();
    }
    private void startBinding(ScreenConnection pending){
        if(Diagnostics.enabled())Diagnostics.event("bind.begin root="+pending.root+" retry="+pending.retry);
        binding=pending;
        bound=true;
        bindTimeout=()->{
            if(binding!=pending || destroying)return;
            if(pending.root)bindingFailed(pending,"等待 Root 授权超时，请检查授权后重试。");
            else if(pending.retry && pending.firstTimeout!=null && pending.firstTimeout==Shizuku.getBinder())
                afterTwoTimeouts(pending);
            else shizukuBindFailed(pending,"连接超时");
        };
        timer.postDelayed(bindTimeout,pending.root?32000:15000);
        if(pending.root){
            msg("正在请求 Root 并连接服务…");
            pending.requestRoot();
        }else{
            msg(pending.retry?"正在重新连接 Shizuku 控制服务…":"正在连接控制服务…");
            try{Shizuku.bindUserService(pending.args,pending);}
            catch(RuntimeException e){Diagnostics.error("shizuku.bind",e);bindingFailed(pending,"Shizuku 服务启动失败 · "+e);}
        }
    }
    private void shizukuBindFailed(ScreenConnection pending,String reason){
        Diagnostics.step("shizuku.bind.failed",reason);
        if(binding!=pending || destroying)return;
        if(!shizukuRunning()){bindingFailed(pending,"Shizuku 已停止，请重新启动。");return;}
        if(!shizukuGranted()){bindingFailed(pending,"请在 Shizuku 中重新授权特勤处助手。");return;}
        if(pending.retry){
            bindingFailed(pending,"Shizuku 服务重试后仍"+reason+"，请重启 Shizuku 并重新加载。");
            return;
        }
        cancelBindTimeout();
        // Preserve the pending action. Retire the old callback before unbinding it.
        ScreenConnection next=new ScreenConnection(false,true);
        if("连接超时".equals(reason))next.firstTimeout=Shizuku.getBinder();
        binding=next;
        pending.release();
        progress("Shizuku 服务"+reason+" · 自动重试一次");
        startBinding(next);
    }
    // Called only by the second ordinary timeout. No permission query or extra IPC on normal success.
    private void afterTwoTimeouts(ScreenConnection old){
        cancelBindTimeout();
        ScreenConnection next=new ScreenConnection(false,true);
        binding=next;
        next.compat=new CompatLink(this,old.firstTimeout,new CompatLink.Listener(){
            public void ready(IBinder remote){
                if(binding!=next || destroying || next.released)return;
                if(!next.compat.available() || !remote.isBinderAlive()){
                    bindingFailed(next,"Shizuku 兼容连接已失效。");return;
                }
                next.onServiceConnected(null,remote);
            }
            public void lost(String reason){
                if(destroying || next.released)return;
                if(binding==next)bindingFailed(next,"Shizuku 兼容连接失败 · "+reason);
                else if(connection==next)bindingFailed(next,"控制服务已断开，可重新加载。");
            }
        });
        // Retire the old callback before releasing it. Unbinding must not block cancel or timeout.
        new Thread(old::release,"control-release").start();
        bindTimeout=()->{
            if(binding==next && !destroying)bindingFailed(next,"Shizuku 兼容连接超时，请检查服务及授权。");
        };
        timer.postDelayed(bindTimeout,15000);
        if(Diagnostics.enabled())Diagnostics.event("bind.standard.timeout count=2");
        progress("Shizuku 常规连接两次超时，正在核验兼容连接");
        if(binding==next && !destroying)next.compat.start();
    }
    private void saveControl(boolean root){
        rootSelected=root;
        rootVerified=root;
        devicePrefs().edit().putBoolean("useRoot",root).apply();
    }
    // Keep the idle service available until the replacement binder is ready.
    private final class ScreenConnection implements ServiceConnection {
        final boolean root,retry;
        final Shizuku.UserServiceArgs args;
        IBinder firstTimeout;
        CompatLink compat;
        RootBootstrap<Shell> rootBoot;
        boolean released;
        long connectedAt;
        ScreenConnection(boolean root,boolean retry){
            this.root=root;this.retry=retry;
            // Separate late Shizuku callbacks by tag. Stellar 1.1 may reuse the old
            // process before recording the new callback, so change its generation too.
            args=root?null:new Shizuku.UserServiceArgs(new ComponentName(Main.this,ScreenService.class))
                    .daemon(false).processNameSuffix("screen").version(ThreadLocalRandom.current().nextInt(1,Integer.MAX_VALUE))
                    .tag("screen-"+java.util.UUID.randomUUID());
        }
        void requestRoot(){
            Shell.EXECUTOR.execute(()->{
                try{
                    Shell shell=Shell.Builder.create().setContext(getApplicationContext()).setTimeout(24).build("su");
                    if(!shell.isRoot()){shell.close();throw new IOException();}
                    runOnUiThread(()->startRootWorker(shell));
                }catch(Exception | LinkageError e){
                    Diagnostics.error("root.request",e);
                    android.util.Log.w("DeltaControl","Root permission: "+e.getClass().getSimpleName());
                    runOnUiThread(()->bindingFailed(this,"未获得 Root，请在超级用户管理器中允许特勤处助手。"));
                }
            });
        }
        void closeShell(Shell shell){
            if(shell==null)return;
            Runnable close=()->{
                try{shell.close();}catch(IOException error){Diagnostics.event("bind.root.close.failed");}
            };
            try{Shell.EXECUTOR.execute(close);}
            catch(java.util.concurrent.RejectedExecutionException rejected){
                new Thread(close,"root-session-close").start();
            }
        }
        void startRootWorker(Shell shell){
            if(binding!=this || destroying || released){closeShell(shell);return;}
            // Authorization is complete. CompatLink owns the handshake deadline.
            cancelBindTimeout();
            rootBoot=new RootBootstrap<>(shell);
            compat=CompatLink.root(Main.this,new CompatLink.Listener(){
                @Override public void ready(IBinder binder){
                    if(binding!=ScreenConnection.this || released || destroying)return;
                    Shell verified=rootBoot.take();
                    if(verified==null)return;
                    closeShell(verified);
                    onServiceConnected(null,binder);
                }
                @Override public void lost(String reason){
                    if(released || destroying)return;
                    if(connection==ScreenConnection.this){
                        bindingFailed(ScreenConnection.this,"Root 控制服务已断开 · "+reason);
                        return;
                    }
                    if(binding!=ScreenConnection.this)return;
                    Shell verified=rootBoot.take();
                    if(verified==null)return;
                    // No service was handed out. Reuse this grant once, without
                    // asking for su again or changing the selected backend.
                    compat=null;
                    if(!verified.isRoot() || !verified.isAlive()){
                        closeShell(verified);
                        bindingFailed(ScreenConnection.this,"Root 会话已结束，请重新授权。");
                        return;
                    }
                    Diagnostics.event("bind.root.legacy "+reason);
                    progress("独立进程未就绪，正在连接原 Root 服务");
                    bindTimeout=()->{
                        if(binding==ScreenConnection.this && !destroying)
                            bindingFailed(ScreenConnection.this,"已获 Root 授权，原控制服务连接超时。");
                    };
                    if(!timer.postDelayed(bindTimeout,15000)){
                        closeShell(verified);
                        bindingFailed(ScreenConnection.this,"Root 服务已取消连接。");
                        return;
                    }
                    bindRoot(verified);
                }
            });
            compat.start(shell);
        }
        void bindRoot(Shell shell){
            Shell.Task start=null;
            try{
                if(binding==this && !destroying)
                    start=RootService.bindOrTask(new Intent(Main.this,RootScreenService.class),getMainExecutor(),this);
            }catch(RuntimeException | LinkageError e){bindingFailed(this,"Root 服务初始化失败。");}
            Shell.Task task=start;
            Shell.EXECUTOR.execute(()->{
                try(Shell session=shell){
                    if(task!=null){
                        session.execTask(task);
                        // Wait for the shell to consume the bootstrap before closing it.
                        session.newJob().add("true").exec();
                    }
                }
                catch(Exception | LinkageError e){
                    runOnUiThread(()->{if(binding==this)bindingFailed(this,"Root 服务启动失败。");});
                }
            });
        }
        void release(){
            if(Diagnostics.enabled())Diagnostics.event("bind.release root="+root);
            if(released)return;
            released=true;
            if(rootBoot!=null)closeShell(rootBoot.take());
            if(compat!=null){compat.close();return;}
            try{
                if(root)RootService.unbind(this);
                else {
                    // remove=true stops the remote but does not clear the SDK's local callback set.
                    try{Shizuku.unbindUserService(args,this,true);}
                    finally{Shizuku.unbindUserService(args,this,false);}
                }
            }catch(RuntimeException ignored){}
        }
        @Override public void onServiceConnected(ComponentName name,IBinder binder){
            if(Diagnostics.enabled())Diagnostics.event("bind.connected root="+root+" alive="+(binder!=null && binder.isBinderAlive()));
            runOnUiThread(()->{
                if(binding!=this || destroying){
                    if(connection!=this && root){try{RootService.unbind(this);}catch(RuntimeException ignored){}}
                    return;
                }
                IScreen next=IScreen.Stub.asInterface(binder);
                if(next==null || !binder.isBinderAlive()){
                    if(root)bindingFailed(this,"Root 服务未返回连接。");
                    else shizukuBindFailed(this,"未返回有效连接");
                    return;
                }
                cancelBindTimeout();
                ScreenConnection previous=connection;
                connectedAt=SystemClock.elapsedRealtime();
                Diagnostics.disconnected(service);
                binding=null;connection=this;service=next;
                if(waitingPass!=null && !waitingPass.due())planRemoteWake();
                Diagnostics.connected(next,root);
                saveControl(root);
                if(previous!=null)previous.release();
                desk.home.permissions.connected(next);
                boolean search=searchAfterBind;searchAfterBind=false;
                if(!openAfterBind&&!pickAfterBind&&!search)catalog.refresh(true);
                boolean shouldPick=pickAfterBind;pickAfterBind=false;
                boolean shouldOpen=openAfterBind;
                openAfterBind=false;
                if(lockingForTest)lockAndTest();
                else if(waitingPass!=null && waitingPass.due())handlePatrolAlarm(waitingPass);
                else if(closeAfterBind!=null)closeBoundGame();
                else if(shouldOpen)launch();
                else if(search)runSearch();
                else if(shouldPick)chooseApp(false);
                else msg((root?"Root":"Shizuku")+" 已授权，控制服务已加载。");
            });
        }
        @Override public void onServiceDisconnected(ComponentName name){
            runOnUiThread(()->{
                if(destroying || released || (binding!=this && connection!=this))return;
                String status="bind.disconnected root="+root+" boundMs="+(connectedAt==0?-1:SystemClock.elapsedRealtime()-connectedAt)
                        +" userServiceAlive="+(connection==this && service!=null && service.asBinder().isBinderAlive())
                        +(root?"":" shizukuAlive="+shizukuRunning());
                android.util.Log.w("DeltaControl",status);
                if(Diagnostics.enabled())Diagnostics.event(status);
                if(!root && binding==this)shizukuBindFailed(this,"连接中断");
                else bindingFailed(this,"控制服务已断开，可重新加载。");
            });
        }
    }
    private void cancelBinding(){
        cancelBindTimeout();
        ScreenConnection pending=binding;
        binding=null;bound=connection!=null;openAfterBind=false;pickAfterBind=false;searchAfterBind=false;
        if(pending!=null)pending.release();
    }
    private void closeBoundGame(){
        String component=closeAfterBind;
        closeAfterBind=null;
        if(component!=null)closeGame(service,component);
    }
    private void cancelBindTimeout(){
        if(bindTimeout!=null){timer.removeCallbacks(bindTimeout);bindTimeout=null;}
    }
    private ScreenConnection detachScreenService(){
        cancelRemoteWake();
        cancelPendingGameClose();
        cancelBinding();
        ScreenConnection previous=connection;
        Diagnostics.disconnected(service);
        connection=null;service=null;bound=false;openAfterBind=false;closeAfterBind=null;
        clearScreen();
        return previous;
    }
    private void clearScreen(){
        roundSound.stop();
        cancelStartup();
        nativeStop.hide();
        live=false;activePackage="";activeEntry="";
        if(expanded!=null)expanded.dismiss();
        if(gameFrames!=null){gameFrames.close();gameFrames=null;}previewTarget=null;
    }
    private void bindingFailed(ScreenConnection failed,String message){
        Diagnostics.step("ERROR bind.failed",message);
        if(destroying || (failed!=binding && failed!=connection))return;
        if(failed.root)rootVerified=false;
        if(failed==connection && waitingPass!=null && !waitingPass.test
                && sleeping && !live && !busy && !unlockInFlight && !closingService
                && !closingGame && pendingGameClose==null && binding==null){
            // The previous round has closed its game. Keep the scheduled pass,
            // never reconnect by replaying the last round's business operations.
            detachScreenService();
            failed.release();
            progress("等待期间控制服务断开，已保留定时计划");
            retryPatrolWait();
            // Do not reopen a Root prompt in the middle of an idle wait.
            if(!failed.root && !waitingPass.due())planRemoteWake();
            return;
        }
        if(failed==binding && waitingPass!=null && !waitingPass.due() && !openAfterBind && closeAfterBind==null){
            cancelBinding();
            progress("独立唤醒暂不可用，保留系统闹钟 · "+message);
        }
        else if(failed==binding){cancelBinding();closeAfterBind=null;launchFailed(message);}
        else {
            launchFailed(message);
            detachScreenService();failed.release();
        }
    }
    void closeScreenService(){
        if(destroying || closingService || closingGame)return;
        if(taskActive()){msg("请先停止任务。");return;}
        if(busy){msg("请先完成当前操作。");return;}
        if(connection==null)return;
        startOnLaunch=false;repeat=false;sleeping=false;waitForGame=false;nextPass=0;
        cancelPatrolWait();stopPatrol();
        IScreen remote=service;
        ScreenConnection previous=detachScreenService();
        closingService=true;
        msg("正在关闭控制服务…");
        worker.execute(()->{
            Exception closeError=null;
            try{if(remote!=null)remote.closeScreen();}catch(Exception e){closeError=e;}
            if(!previous.root)previous.release();
            String result=closeError==null?"控制服务已关闭。":"关闭服务失败 · "+closeError;
            boolean failed=closeError!=null;
            runOnUiThread(()->{
                if(previous.root)previous.release();
                closingService=false;msg(result);
                if(failed && !destroying)Diagnostics.failure(result,"","关闭控制服务");
            });
        });
    }
    boolean nativeMode(){
        try{return "native".equals(devicePrefs().getString("runDisplay","virtual"));}
        catch(ClassCastException invalid){return false;}
    }
    boolean changeMode(boolean nativeScreen){
        if(nativeScreen==nativeMode())return true;
        if(!canStartTask() || live || closingGame || pendingGameClose!=null || waitingPass!=null){
            msg("请先停止任务并关闭游戏，再切换运行方式");return false;
        }
        devicePrefs().edit().putString("runDisplay",nativeScreen?"native":"virtual").apply();
        return true;
    }
    private volatile long nativeToken;
    void searchCopies(){
        if(!canChangeEntry()||!usePicker(GuidePolicy.GAME)||!entry.startsWith(GuidePolicy.GAME+"/"))return;
        connectService(ServiceAction.SEARCH);
    }
    private void runSearch(){
        if(!canChangeEntry()||service==null||!usePicker(GuidePolicy.GAME)||!entry.startsWith(GuidePolicy.GAME+"/"))return;
        final IScreen remote=service;
        final String component=entry;
        final boolean primary=nativeMode();
        // Keep our own app names and controls out of translucent native chooser frames.
        final TextView cover=primary?new TextView(this):null;
        if(cover!=null){
            cover.setText("正在搜索分身，请勿操作手机");
            cover.setGravity(Gravity.CENTER);
            cover.setTextColor(Color.WHITE);
            cover.setBackgroundColor(0xff171a22);
            cover.setClickable(true);
            addContentView(cover,new ViewGroup.LayoutParams(-1,-1));
        }
        busy=true;searching=true;
        desk.home.refresh();
        worker.execute(()->{
            String reply;
            try(GameFrames frames=primary?null:new GameFrames();
                    PickerSession picker=new PickerSession(this,remote,frames,0)){
                reply=remote.launchPicker(primary?null:frames.surface(),Pinky.component(component),0,0,picker);
            }catch(Exception error){reply=SystemPicker.UNSUPPORTED;}
            String result=reply;
            runOnUiThread(()->{
                if(cover!=null && cover.getParent() instanceof ViewGroup)
                    ((ViewGroup)cover.getParent()).removeView(cover);
                busy=false;searching=false;
                if(destroying)return;
                if(remote!=service){desk.home.refresh();return;}
                int count=0;
                if(result!=null&&result.startsWith(SystemPicker.FOUND)){
                    String[] pair=result.substring(SystemPicker.FOUND.length()).split(":",-1);
                    if(pair.length==2 && pair[0].matches("[0-9]{1,2}")){
                        count=Integer.parseInt(pair[0]);
                        android.content.SharedPreferences prefs=getPreferences(0);
                        int keep=ChoiceGuard.retain(count,pair[1],prefs.getInt("pickerCount",0),
                                prefs.getString("pickerSignature",""),prefs.getInt("pickerOrdinal",0));
                        prefs.edit().putInt("pickerCount",count).putInt("pickerOrdinal",keep)
                                .putString("pickerSignature",pair[1]).apply();
                    }
                }
                if(desk.active!=0)desk.tab(0);
                desk.home.refresh();
                msg(count>=2?"找到 "+count+" 个游戏入口，请核对后选择，标签重复时请改用直启。":
                        result==null||result.isEmpty()?SystemPicker.UNSUPPORTED:result);
            });
        });
    }
    private boolean usePicker(String name){
        return GuidePolicy.GAME.equals(name)&&getPreferences(0).getBoolean("visualPicker",false);
    }
    private String launchPicker(IScreen remote,String component,GameFrames frames)throws Exception{
        int index=getPreferences(0).getInt("pickerOrdinal",0);
        int count=getPreferences(0).getInt("pickerCount",0);
        if(count==0 && index==0){count=1;index=1;}
        if(count>99||index<1||index>count)return "请先在首页搜索分身并选择游戏入口。";
        try(PickerSession picker=new PickerSession(this,remote,frames,index)){
            return remote.launchPicker(frames==null?null:frames.surface(),Pinky.component(component),index,count,picker);
        }
    }
    private void openNative(String component,String name){
        IScreen remote=service;
        TaskRun run=task;
        try{if(run!=null && !repeat)armPatrol();}
        catch(RuntimeException e){launchFailed("无法启动前台任务，请检查后台权限");return;}
        busy=true;
        if(run!=null)progress(nativeStop.show(this,this::stopFromConsole)
                ?"原生屏停止悬浮窗已显示":"未使用悬浮窗，可从通知栏停止原生屏任务");
        msg("原生屏运行中，可在任务台或通知栏停止");
        executeTaskWork(run,()->{
            String result;
            try{
                checkTaskCancellation();
                result=run!=null && run.exclusions.blockedNow()?null:usePicker(name)?launchPicker(remote,component,null):remote.launchNative(component);
            }
            catch(Exception e){result="启动原生屏失败";}
            String error=result;
            runOnUiThread(()->{
                busy=false;
                if(destroying || remote!=service || task!=run)return;
                if(error==null){if(!deferAutoLogin())launch();return;}
                if(!error.isEmpty()){clearScreen();launchFailed(error);return;}
                live=true;activeEntry=component;activePackage=name;displayMode="原生屏";
                refreshGameAudio();
                getPreferences(0).edit().putString("pkg",name).apply();
                desk.refresh();
                if(startOnLaunch){startOnLaunch=false;waitForGame=true;collect();}
            });
        });
    }
    private VirtualStart startup;
    private final Runnable pollStartup=this::checkStartup;
    private void cancelStartup(){
        timer.removeCallbacks(pollStartup);
        startup=null;
        if(gameFrames!=null)gameFrames.stopProbe();
    }
    private void startupFailure(String reason){
        cancelStartup();
        String report=reason+"。可在更多选项中关闭虚拟屏并停止游戏，再重新打开。";
        if(!taskActive())desk.serviceAdvice(report);
        launchFailed(report);
    }
    private void checkStartup(){
        VirtualStart attempt=startup;
        if(attempt==null)return;
        if(destroying || !live || nativeMode() || gameFrames==null || service==null
                || !entry.equals(activeEntry) || closingGame || closingService){cancelStartup();return;}
        int next=attempt.inspect(SystemClock.elapsedRealtime(),gameFrames.hasPicture());
        if(next==VirtualStart.READY){
            cancelStartup();
            if(startOnLaunch){
                if(task!=null)task.opening=attempt;
                startOnLaunch=false;waitForGame=true;collect();
            }
            return;
        }
        if(next==VirtualStart.FAILED){startupFailure("启动游戏画面超时，已重试 3 次");return;}
        if(next!=VirtualStart.WAITING){
            if(next==VirtualStart.WARN){
                desk.serviceAdvice(VirtualStart.BLACK);
                desk.runLog.save();
            }
            String status="虚拟屏持续黑屏或无画面 · 重新检测画面（"+attempt.retries()+"/"+FRAME_RETRIES+"）";
            desk.serviceAdvice(status);
            msg(status);
        }
        timer.postDelayed(pollStartup,350);
    }
    void launch(){launch(new VirtualStart());}
    private void launch(VirtualStart attempt){
        Diagnostics.event("game.launch.request");
        if(!guideFinished)return;
        if(busy || service==null)return;
        if(rotating && (!Profiles.ready(getPreferences(0)) || !entry.equals(getPreferences(0).getString("entry","")))){
            launchFailed("分身入口已变化，请检查游戏入口");return;
        }
        if(deferAutoLogin())return;
        String component=entry;
        ComponentName targetApp=ComponentName.unflattenFromString(Pinky.component(component));
        Intent launcher=new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setComponent(targetApp);
        if(targetApp==null || (Pinky.user(component).isEmpty() && launcher.resolveActivity(getPackageManager())==null)){
            if(rotating){launchFailed("未找到已绑定入口");return;}
            chooseApp(true);return;
        }
        String name=targetApp.getPackageName();
        if(!usePicker(name) && getPreferences(0).getBoolean("confirmDirect",false)){
            launchFailed("请在首页确认要直启的本体或分身");return;
        }
        if(Diagnostics.enabled()){
            try{
                boolean official=GuidePolicy.GAME.equals(name);
                Diagnostics.event("game.default="+official+" versionCode="+
                        (official?getPackageManager().getPackageInfo(name,0).getLongVersionCode():-1));
            }catch(Exception e){Diagnostics.error("game.version",e);}
        }
        if(nativeMode()){
            if(live && !entry.equals(activeEntry)){launchFailed("请先关闭原生屏上已打开的游戏");return;}
            openNative(component,name);return;
        }
        cancelStartup();
        GameFrames incoming;
        try{incoming=new GameFrames();}
        catch(RuntimeException e){Diagnostics.error("gl.init",e);launchFailed("无法初始化游戏画面 · "+e);return;}
        boolean wasLive=live;
        live=false;busy=true;
        TaskRun run=task;
        GameFrames previous=gameFrames;
        if(previous!=null)previous.setPreview(null);
        previewTarget=null;gameFrames=incoming;
        Surface target=incoming.surface();IScreen remote=service;
        msg("正在启动 1280×720 虚拟屏…");
        if(startOnLaunch)progress("正在创建虚拟屏并启动游戏");
        executeTaskWork(run,()->{
            String result=null;
            boolean blocked=run!=null && run.exclusions.blockedNow();
            try{
                checkTaskCancellation();
                if(blocked)throw new InterruptedException();
                if(usePicker(name))result=launchPicker(remote,component,incoming);
                else if(Diagnostics.enabled()){
                    Diagnostics.event("display.launch.begin 1280x720");
                    String[] reply=remote.launchForDebug(target,component);
                    result=reply[0];
                    Diagnostics.event(reply[1]);
                    Diagnostics.step("display.launch.end",result);
                }else result=remote.launch(target,component);
            }
            catch(InterruptedException ignored){}
            catch(Exception e){Diagnostics.error("display.launch",e);result=e.toString();}
            final String err=result;
            runOnUiThread(()->{
                busy=false;
                if(destroying || remote!=service){if(previous!=null)previous.close();return;}
                desk.refreshRunControl();
                if(err==null){
                    incoming.close();gameFrames=previous;live=wasLive;
                    updatePreviewTarget();
                    if(blocked && run==task && !deferAutoLogin())launch();
                    return;
                }
                if(previous!=null)previous.close();
                if(!err.isEmpty() && !err.startsWith(ScreenCompat.SUCCESS)){
                    incoming.close();gameFrames=null;activePackage="";activeEntry="";
                    if(task==run)launchFailed(err);
                    return;
                }
                displayMode=err.startsWith(ScreenCompat.SUCCESS)?err.substring(ScreenCompat.SUCCESS.length()):"";
                live=true;activePackage=name;activeEntry=component;
                refreshGameAudio();
                getPreferences(0).edit().putString("pkg",name).apply();
                Diagnostics.probe(this);
                updatePreviewTarget();
                if(task!=run)return;
                if(!displayMode.isEmpty()){
                    progress("虚拟屏 · "+displayMode+(displayMode.startsWith(ScreenCompat.BASIC)?" · 请保持主屏亮屏解锁":""));
                }
                msg("轻点预览放大后操作游戏。");
                if(GuidePolicy.GAME.equals(name)){
                    startup=attempt;attempt.opened(SystemClock.elapsedRealtime());incoming.startProbe();
                    timer.postDelayed(pollStartup,350);
                    if(startOnLaunch)progress("虚拟屏已连接 · 等待游戏画面");
                    return;
                }
                if(startOnLaunch){
                    progress("虚拟屏已连接 · 等待游戏画面");
                    startOnLaunch=false;waitForGame=true;collect();
                }
            });});
    }
    boolean touch(View view,MotionEvent e){
        if(startup!=null && taskActive())return true;
        if(!busy && startup!=null && e.getActionMasked()==MotionEvent.ACTION_DOWN)cancelStartup();
        if(nativeMode() || busy || !live || closingGame){
            gestureOwner=null;
            view.getParent().requestDisallowInterceptTouchEvent(false);
            return true;
        }
        if(e.getActionMasked()!=MotionEvent.ACTION_DOWN && gestureOwner!=view)return true;
        int x=Math.max(0,Math.min(W-1,(int)(e.getX()*W/view.getWidth()))),y=Math.max(0,Math.min(H-1,(int)(e.getY()*H/view.getHeight())));
        switch(e.getActionMasked()){
        case MotionEvent.ACTION_DOWN: gestureOwner=view;downX=x;downY=y;downTime=e.getEventTime();view.getParent().requestDisallowInterceptTouchEvent(true);return true;
        case MotionEvent.ACTION_CANCEL: gestureOwner=null;view.getParent().requestDisallowInterceptTouchEvent(false);return true;
        case MotionEvent.ACTION_UP:
            Diagnostics.event("preview.touch");
            gestureOwner=null;
            view.getParent().requestDisallowInterceptTouchEvent(false);
            {
                int sx=downX,sy=downY;int ms=(int)Math.min(2000,e.getEventTime()-downTime);
                int duration=Math.abs(x-sx)+Math.abs(y-sy)<8 && ms<400?0:Math.max(80,ms);IScreen remote=service;
                if(remote!=null){busy=true;worker.execute(()->{String err;try{err=remote.gesture(sx,sy,x,y,duration);}catch(Exception ex){err=ex.toString();}final String result=err;runOnUiThread(()->{busy=false;if(!result.isEmpty())msg(result);});});}
            }return true;
        default:return true;}
    }
    @Override protected void onActivityResult(int code,int res,Intent intent){
        super.onActivityResult(code,res,intent);
        if(feedback!=null)feedback.onResult(code,res,intent);
    }
    public void onSurfaceTextureAvailable(SurfaceTexture t,int w,int h){t.setDefaultBufferSize(W,H);updatePreviewTarget();}
    public void onSurfaceTextureSizeChanged(SurfaceTexture t,int w,int h){t.setDefaultBufferSize(W,H);updatePreviewTarget();}
    public boolean onSurfaceTextureDestroyed(SurfaceTexture t){if(t==previewTarget){if(gameFrames!=null)gameFrames.setPreview(null);previewTarget=null;}return true;}
    private long previewSampleStart;
    private int previewUpdates;
    public void onSurfaceTextureUpdated(SurfaceTexture t){
        if(t==previewTarget)previewUpdatesTotal++;
        if(t!=previewTarget || !android.util.Log.isLoggable("DeltaPreview",android.util.Log.DEBUG))return;
        long now=SystemClock.elapsedRealtime();
        if(previewSampleStart==0){previewSampleStart=now;previewUpdates=0;return;}
        previewUpdates++;
        if(now-previewSampleStart>=5000){
            android.util.Log.d("DeltaPreview",(expanded.isShowing()?"fullscreen ":"inline ")
                    +Math.round(previewUpdates*1000f/(now-previewSampleStart))+" fps");
            previewSampleStart=now;previewUpdates=0;
        }
    }
    @Override protected void onDestroy(){
        if(feedback!=null)feedback.destroy();
        Diagnostics.detach(this);
        destroying=true;
        if(guideDialog!=null)guideDialog.dismiss();
        unregisterReceiver(patrolUserPresent);
        if(patrolActivity.get()==this)patrolActivity.clear();
        // Removing the task destroys the UI. Preserve only an already scheduled wait,
        // never a round in progress, a pending unlock, or an explicit stop.
        boolean preserve=waitingPass!=null && (isChangingConfigurations() ||
                (!waitingPass.test && repeat && task!=null && !task.cancelled && !waitingPass.due()
                        && !unlockInFlight && !closingGame && !closingService && entry.equals(waitingPass.entry)));
        if(preserve)Diagnostics.event("patrol.wait.retained");
        finishTask(preserve);timer.removeCallbacks(render);
        desk.timer.removeCallbacks(desk.tick);
        catalog.close();
        Shizuku.removeRequestPermissionResultListener(permission);
        Shizuku.removeBinderReceivedListener(serverReady);
        ScreenConnection previous=detachScreenService();
        if(previous!=null)previous.release();
        roundSound.destroy();
        wakeCalls.shutdown();worker.shutdown();super.onDestroy();
    }
}
