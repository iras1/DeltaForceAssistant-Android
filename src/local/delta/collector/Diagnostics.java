package local.delta.collector;

import android.app.*;
import android.content.*;
import android.os.*;
import android.net.*;
import java.io.*;
import java.lang.ref.WeakReference;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

/** Explicitly consented recording, from the switch until the export. The UI and control-service logs stay local. */
public final class Diagnostics extends Application {
    enum Notice { NONE, INVITE, ERROR, SAVED, STORAGE }
    private static final Handler main=new Handler(Looper.getMainLooper());
    private static final ExecutorService io=Executors.newSingleThreadExecutor(r->new Thread(r,"diagnostic-writer"));
    private static final AtomicInteger queued=new AtomicInteger(),dropped=new AtomicInteger();
    private static volatile boolean active,saving,writeFailed;
    private static volatile int generation;
    private static volatile SessionFiles session;
    private static volatile DebugFrames frames;
    private static final RunLog.Warnings warnings=new RunLog.Warnings();
    static synchronized void recordLine(String stamp,String message){
        if(!active || saving)return;
        String filtered=DebugStore.safeRun(message).trim();
        if(warnings.add(stamp,message,filtered)){
            event("warning "+filtered);
            mark(1);
            if(frames!=null)frames.pinWarning();
            pinShots();
        }
    }
    // The most serious result since the last kept pictures, and in the whole recording.
    private static int round,worst,errors;
    private static String focus="-",problem="",problemSteps="";
    private static boolean resumed;
    private static void mark(int rank){
        round=Math.max(round,rank);
        if(rank>=worst && !"-".equals(taskId)){worst=rank;focus=taskId;}
    }
    private static final WorkStats work=new WorkStats();
    private static long sameAt;
    private static final AtomicInteger shooting=new AtomicInteger();
    private static void pinShots(){
        SessionFiles files=session;
        io.execute(()->{try{files.pinShots();}catch(IOException | RuntimeException e){writeFailed=true;}});
    }
    /** Every picture the script asks for, also one it has already seen. True when it is new. */
    static boolean picture(boolean primary,long[] stamp,long tookMs){
        if(!active)return false;
        long now=SystemClock.elapsedRealtime(),age=now-stamp[1];
        if(work.picture(primary,stamp[0],stamp[1],age,tookMs)){
            event("look frame="+stamp[0]+" ageMs="+age+" tookMs="+tookMs+" screen="+(primary?"native":"virtual")
                    +(work.rate<0?"":String.format(Locale.ROOT," fps=%.1f",work.rate)));
            return true;
        }
        if(now-sameAt>=2000){sameAt=now;event("look.same frame="+stamp[0]+" ageMs="+age);}
        return false;
    }
    static void noPicture(boolean primary,long waitedMs){
        if(!active)return;
        work.none(primary);event("look.none waitedMs="+waitedMs);
    }
    static void looked(long frame,long ms){
        if(!active)return;
        work.looked(ms);event("look.done frame="+frame+" ms="+ms);
    }
    /** Empty result when the tap or swipe was sent. */
    static void tapped(long frame,long ageMs,long tookMs,String result){
        if(!active)return;
        if(result.isEmpty())work.sent(ageMs);else work.missed(result);
        event("tap frame="+frame+" ageMs="+ageMs+" tookMs="+tookMs+" "+(result.isEmpty()?"sent":"NOT_SENT "+result));
    }
    static void skipped(String why,long ageMs){
        if(!active)return;
        if(!why.endsWith(" at input"))work.missed(why); // counted by tapped()
        event(why+" ageMs="+ageMs);
    }
    private static void shoot(DebugFrames f,boolean tap){
        if(shooting.get()>=4)return;
        android.graphics.Bitmap small;
        try{small=f.shot(tap);}
        catch(RuntimeException | OutOfMemoryError unavailable){return;}
        if(small==null)return;
        String name=new java.text.SimpleDateFormat("MMdd-HHmmss-SSS",Locale.ROOT).format(new Date())+"-f"+f.shotFrame()+(tap?"-tap":"");
        event("timeline "+name);
        SessionFiles files=session;
        shooting.incrementAndGet();
        io.execute(()->{
            try{
                ByteArrayOutputStream jpeg=new ByteArrayOutputStream();
                if(small.compress(android.graphics.Bitmap.CompressFormat.JPEG,60,jpeg))files.shot(name,jpeg.toByteArray());
            }catch(IOException | RuntimeException | OutOfMemoryError e){writeFailed=true;}
            finally{release(small);shooting.decrementAndGet();}
        });
    }
    /** After a round, an error or a task. The recording itself continues. */
    static synchronized void keepFrames(){
        DebugFrames done=frames;
        if(!active || done==null)return;
        event("work\n"+work.report().trim());
        int rank=round;
        round=0;
        if(done.empty())return;
        SessionFiles files=session;
        DebugFrames next=new DebugFrames();
        next.begin(taskId);
        frames=next;
        done.freeze();
        io.execute(()->{
            try{files.keep(rank,done::append);}
            catch(IOException | RuntimeException | OutOfMemoryError e){writeFailed=true;}
            finally{done.clear();}
        });
    }
    private static volatile DiagnosticStreams streams;
    private static SharedPreferences prefs;
    private static Diagnostics app;
    private static volatile long lastMain;
    private static WeakReference<Main> screen=new WeakReference<>(null);
    private static final ThreadLocal<String> workerId=new ThreadLocal<>();
    private static volatile String taskId="-";
    private static boolean justStarted;
    private static Timer pulse;
    private static volatile Notice pending=Notice.NONE;
    private static final IncidentPolicy.Invitations invitations=new IncidentPolicy.Invitations();
    static boolean enabled(){return active;}
    static boolean saving(){return saving;}
    static int recording(){return active?generation:-1;}
    static boolean armed(){return prefs!=null && "armed".equals(prefs.getString("phase",""));}
    static boolean started(){boolean result=justStarted;justStarted=false;return result;}
    static Notice notice(){return pending;}
    static void acknowledge(Notice what){
        if(pending!=what)return;
        pending=Notice.NONE;
        prefs.edit().remove("notice").apply();
    }
    private static void post(Notice kind){
        pending=kind;
        if(kind!=Notice.INVITE)prefs.edit().putString("notice",kind.name()).apply();
        notifyLogs();
    }
    static boolean arm(){
        if(active || saving || armed())return false;
        String id=UUID.randomUUID().toString().replace("-","");
        boolean saved=prefs.edit().putString("phase","armed").putString("session",id).remove("notice").commit();
        if(saved)pending=Notice.NONE;else cancelArm();
        return saved;
    }
    static void cancelArm(){
        if(armed())prefs.edit().remove("phase").remove("session").commit();
    }
    static void beginTask(String id){
        taskId=id;
        if(active)synchronized(Diagnostics.class){mark(0);}
        DebugFrames f=frames;
        if(active && f!=null)f.begin(id);
        event("task.begin");
        if(active)android.util.Log.i("DeltaDiag","round.begin");
    }
    static void endTask(String id){
        if(!taskId.equals(id))return;
        keepFrames();
        taskId="-";
    }
    static void frame(String pkg,android.graphics.Bitmap image,long[] stamp,boolean primary){
        DebugFrames f=frames;
        String id=workerId.get();
        if(!active || f==null || id==null || stamp==null)return;
        f.remember(id,pkg,image,stamp[0],primary);
        shoot(f,false);
    }
    static void input(int x,int y,int ex,int ey,int duration){
        DebugFrames f=frames;
        if(active && f!=null){f.beforeInput(workerId.get(),x,y,ex,ey,duration);shoot(f,true);}
    }
    static void connected(IScreen remote,boolean root){
        DiagnosticStreams current=streams;
        if(active && current!=null)current.bind(remote,root);
    }
    static void disconnected(IScreen remote){
        DiagnosticStreams current=streams;
        if(active && current!=null)current.unbind(remote);
    }
    static void attachWorker(String id){workerId.set(id);}
    static void detachWorker(){workerId.remove();}
    static void attach(Main activity){screen=new WeakReference<>(activity);event("activity.create");}
    static void detach(Main activity){if(screen.get()==activity)screen.clear();event("activity.destroy");}

    private static final java.util.concurrent.atomic.AtomicBoolean probing=new java.util.concurrent.atomic.AtomicBoolean();
    private static long nextProbe;
    private static WeakReference<GameFrames> sampled=new WeakReference<>(null);
    static void probe(Main host){
        if(!active || host==null || !host.live || host.service==null || host.gameFrames==null)return;
        long now=SystemClock.elapsedRealtime();
        boolean first=sampled.get()!=host.gameFrames;
        if(!first && now<nextProbe)return;
        if(!probing.compareAndSet(false,true))return;
        sampled=new WeakReference<>(host.gameFrames);
        nextProbe=now+(first?3000:8500);
        int token=generation;
        IScreen remote=host.service;
        new Thread(()->{
            try{
                if(!active || token!=generation)return;
                String summary=remote.gameProbe();
                if(active && token==generation)event(summary);
            }catch(Exception e){
                if(active && token==generation)error("game.probe",e);
            }finally{probing.set(false);}
        },"game-diagnostics").start();
        if(first)main.postDelayed(()->{if(active && token==generation)probe(screen.get());},3500);
    }
    @Override protected void attachBaseContext(Context base){
        super.attachBaseContext(base);
        if(!base.getPackageName().equals(Application.getProcessName()))return;
        app=this;
        // Earlier versions did not ask to record logcat, or to keep verified native game frames.
        prefs=getSharedPreferences("diagnostic_session_v110",MODE_PRIVATE);
        try{pending=Notice.valueOf(prefs.getString("notice","NONE"));}catch(RuntimeException invalid){pending=Notice.NONE;}
        if(pending==Notice.INVITE)acknowledge(Notice.INVITE);
        String phase=prefs.getString("phase","");
        if("armed".equals(phase) || "recording".equals(phase) || "sealing".equals(phase)){
            try{
                session=new SessionFiles(getNoBackupFilesDir(),prefs.getString("session",""));
                if(!"sealing".equals(phase)){
                    justStarted="armed".equals(phase);
                    // The system may close the app between two rounds. The switch stays on until the export.
                    resumed=!justStarted;
                    if(justStarted && !prefs.edit().putString("phase","recording").commit())throw new IOException("session state");
                    active=true;generation++;
                    frames=new DebugFrames();
                    write(line((resumed?"record.resume":"record.start")+" diagnostic=6 stage=attachBaseContext sdk="+Build.VERSION.SDK_INT
                            +" process="+android.os.Process.myPid()+" android="+Build.VERSION.RELEASE
                            +" device="+Build.MANUFACTURER+"/"+Build.MODEL));
                    android.util.Log.i("DeltaDiag","application.attach");
                    streams=new DiagnosticStreams(session);
                }else saving=true;
            }catch(IOException | RuntimeException e){
                active=justStarted=saving=false;
                prefs.edit().remove("phase").remove("session").apply();
                post(Notice.STORAGE);
            }
        }
        Thread.UncaughtExceptionHandler original=Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((thread,failure)->{
            try{
                // No screenshot, Binder, ZIP work or waiting for the UI on a crashing thread.
                if(active && session!=null){
                    session.events.add(line("CRASH tid="+thread.getId()+" "+DebugStore.trace(failure)));
                    prefs.edit().putString("notice",Notice.ERROR.name()).commit();
                }
            }catch(Throwable ignored){}
            finally{if(original!=null)original.uncaughtException(thread,failure);}
        });
    }
    @Override public void onCreate(){
        super.onCreate();
        if(app!=this)return;
        if(saving){
            SessionFiles old=session;
            io.execute(()->{
                write(line("record.recover interrupted=true"));
                seal(old,"-","上次保存没有完成，已恢复结束前写入的记录。","",false);
            });
        }else if(active){
            android.util.Log.i("DeltaDiag","application.create");
            event("application.create");
            startPulse();
        }
    }
    private static void startPulse(){
        final int token=generation;
        try{
            android.content.pm.PackageInfo p=app.getPackageManager().getPackageInfo(app.getPackageName(),0);
            event("app="+p.packageName+" version="+p.versionName+" code="+p.getLongVersionCode());
        }catch(Exception e){error("version",e);}
        lastMain=SystemClock.uptimeMillis();
        pulse=new Timer("diagnostic-pulse",true);
        pulse.schedule(new TimerTask(){
            @Override public void run(){
                if(!active || generation!=token)return;
                try{
                    if(Build.VERSION.SDK_INT>=30 && first){
                        first=false;
                        for(ApplicationExitInfo exit:app.getSystemService(ActivityManager.class)
                                .getHistoricalProcessExitReasons(null,0,2))
                            event("previousExit reason="+exit.getReason()+" status="+exit.getStatus()+" time="+exit.getTimestamp());
                    }
                    PowerManager pm=app.getSystemService(PowerManager.class);
                    ActivityManager.MemoryInfo mem=new ActivityManager.MemoryInfo();
                    app.getSystemService(ActivityManager.class).getMemoryInfo(mem);
                    Runtime rt=Runtime.getRuntime();
                    event("pulse uiAgeMs="+(SystemClock.uptimeMillis()-lastMain)
                            +" interactive="+pm.isInteractive()+" locked="+app.getSystemService(KeyguardManager.class).isKeyguardLocked()
                            +" powerSave="+pm.isPowerSaveMode()+" idle="+pm.isDeviceIdleMode()
                            +" battery="+app.getSystemService(BatteryManager.class).getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
                            +" network="+(app.getSystemService(ConnectivityManager.class).getActiveNetwork()!=null)
                            +" heapMB="+((rt.totalMemory()-rt.freeMemory())>>20)+" freeMB="+(mem.availMem>>20)
                            +" lowMemory="+mem.lowMemory+" dropped="+dropped.get()
                            +" thermal="+pm.getCurrentThermalStatus()+" cpuMs="+android.os.Process.getElapsedCpuTime()
                            +" importance="+importance());
                }catch(RuntimeException e){error("pulse",e);}
                if(!posted){
                    posted=true;
                    main.post(()->{
                        posted=false;
                        if(!active || generation!=token)return;
                        lastMain=SystemClock.uptimeMillis();
                        Main activity=screen.get();
                        if(activity!=null && !activity.isDestroyed()){
                            activity.diagnosticState();
                            probe(activity);
                        }
                    });
                }
            }
            boolean first=true;
            volatile boolean posted;
        },0,10000);
    }
    private static int importance(){
        ActivityManager.RunningAppProcessInfo own=new ActivityManager.RunningAppProcessInfo();
        ActivityManager.getMyMemoryState(own);
        return own.importance;
    }
    @Override public void onTrimMemory(int level){super.onTrimMemory(level);if(active)event("memory.trim "+level);}
    private static String line(String data){
        String id=workerId.get();
        return line(id==null?taskId:id,data);
    }
    private static String line(String id,String data){
        return java.time.Instant.now()+" +"+SystemClock.elapsedRealtime()+"ms t"+android.os.Process.myTid()
                +" task="+id+" "+data.replace("\n","\n  ");
    }
    private static void write(String data){
        try{session.events.add(data);}
        catch(IOException|RuntimeException e){writeFailed=true;}
    }
    static void event(String data){
        if(!active)return;
        final SessionFiles target=session;
        final int token=generation;
        if(queued.incrementAndGet()>2048){queued.decrementAndGet();dropped.incrementAndGet();return;}
        final String record=line(data);
        if(data.matches("activity\\.(?:create|resume|pause|destroy)"))android.util.Log.i("DeltaDiag",data);
        synchronized(Diagnostics.class){
            if(!active || token!=generation || target!=session){queued.decrementAndGet();return;}
            io.execute(()->{try{write(record);}finally{queued.decrementAndGet();}});
        }
    }
    static void error(String stage,Throwable e){
        if(!active)return;
        try{event("ERROR "+stage+" "+DebugStore.trace(e));}
        catch(RuntimeException ignored){event("ERROR "+stage+" trace unavailable");}
    }
    static void step(String stage,String raw){
        if(!active)return;
        DebugFrames current=frames;
        if(stage.equals("task.log") && current!=null)current.progress(raw);
        StringBuilder path=new StringBuilder();
        for(StackTraceElement s:new Throwable().getStackTrace()){
            String c=s.getClassName();
            if(c.startsWith(app.getPackageName()+".") && !c.equals(Diagnostics.class.getName()))
                path.append(' ').append(c.substring(c.lastIndexOf('.')+1)).append('.').append(s.getMethodName()).append(':').append(s.getLineNumber());
            if(path.length()>125)break;
        }
        event(stage+DebugStore.codes(raw)+" |"+path);
    }
    interface Done{void finish(String result);}
    static void notifyLogs(){
        main.post(()->{
            Main activity=screen.get();
            if(activity!=null && !activity.isDestroyed() && activity.feedback!=null)
                activity.feedback.refreshDebugStatus();
        });
    }
    private static String device(){
        String version="";
        try{
            android.content.pm.PackageInfo p=app.getPackageManager().getPackageInfo(app.getPackageName(),0);
            version=p.versionName+" ("+p.getLongVersionCode()+")";
        }catch(Exception ignored){}
        return "特勤处助手 "+version+"\nAndroid "+Build.VERSION.RELEASE+" (API "+Build.VERSION.SDK_INT+")"
                +"\n设备 "+Build.MANUFACTURER+" "+Build.MODEL+"\nABI "+Build.SUPPORTED_ABIS[0]
                +"\n芯片 "+(Build.VERSION.SDK_INT>=31?Build.SOC_MODEL:Build.HARDWARE)+"，"+Runtime.getRuntime().availableProcessors()+" 核"
                +"\n记录时间 "+java.time.Instant.now()+"\n当前进程丢弃记录 "+dropped.get()+"\n";
    }
    static void release(android.graphics.Bitmap bitmap){
        if(bitmap!=null && !bitmap.isRecycled())bitmap.recycle();
    }
    /** A retry, an unknown frame or a user stop is not a terminal error. */
    static void observation(String id,IncidentPolicy.Kind kind,String details,android.graphics.Bitmap frame){
        release(frame);
        if(!active)return;
        event("observation type="+kind+" "+details);
    }
    static synchronized void failure(String reason,String steps,String context){
        if(saving || armed())return;
        if(!active){
            if(pending==Notice.NONE && invitations.failed(taskId))post(Notice.INVITE);
            return;
        }
        String safe=DebugStore.safeRun(reason).trim();
        event("ERROR session.terminal "+safe+"\n"+context);
        errors++;
        problem=safe+"\n"+context;
        problemSteps=DebugStore.safeRun(steps);
        mark(2);
        android.util.Log.i("DeltaDiag","round.error");
        keepFrames();
        pinShots();
        post(Notice.ERROR);
    }
    /** Ends the recording, with or without an error. A running task continues. */
    static synchronized void save(){
        if(!active || saving)return;
        keepFrames();
        String id=focus;
        String header=(errors>0?"报错 "+errors+" 次，最近一次 "+problem:resumed?"最近一次启动后没有报错":"没有报错")+
                "\n"+(warnings.any()?warnings.report():"没有黄色警告")+"\n\n"+work.report()+
                (resumed?"\n助手中途重新启动过，更早的报错和警告见 diagnostic.log":"");
        String timeline=problemSteps.isEmpty()?warnings.steps():
                "【最近一次报错时】\n"+problemSteps+"\n【保存前】\n"+warnings.steps();
        android.util.Log.i("DeltaDiag","capture.end");
        event("record.stop errors="+errors+" task="+id);
        saving=true;active=false;generation++;
        if(pulse!=null){pulse.cancel();pulse=null;}
        SessionFiles files=session;
        DiagnosticStreams cats=streams;streams=null;
        DebugFrames rest=frames;frames=null;
        if(rest!=null){rest.freeze();rest.clear();}
        prefs.edit().putString("phase","sealing").apply();
        notifyLogs();
        io.execute(()->{
            try{if(cats!=null)cats.close();}
            catch(RuntimeException e){write(line(id,"logcat.close failed "+e.getClass().getSimpleName()));}
            seal(files,id,header,timeline,true);
        });
    }
    private static void seal(SessionFiles files,String id,String reason,String steps,boolean fresh){
        Notice result=Notice.SAVED;
        String before=prefs.getString("ready","");
        try{
            String header="记录编号 "+files.id+"\n任务编号 "+id+"\n"+reason+
                    "\n\n主程序和控制服务的日志按当前进程过滤，敏感字段会隐藏。"+
                    "\ntimeline 里是按时间排列的过程画面，f 后面是帧号，带 tap 的是点击前的画面。原图见 frames/index.txt。\n图片可能含游戏账号信息，建议仅私发群主。\n";
            String info=device()+"会话 "+files.id+"\n部分写入失败 "+writeFailed+
                    "\n启动和操作事件见 diagnostic.log。服务未连接时仅有连接状态。\n";
            if(fresh || !files.ready.isFile()){
                try{
                    files.seal(info,header,steps,id,files::pictures);
                }catch(IOException|RuntimeException|OutOfMemoryError imageFailure){
                    files.seal(info,header+"\n图片保存失败，已保留日志。\n",steps,id,null);
                }
            }
            if(!prefs.edit().putString("ready",files.id).putString("notice",Notice.SAVED.name())
                    .remove("phase").remove("session").commit())throw new IOException("session commit");
            files.discard(true);
            if(!before.equals(files.id) && before.matches("[a-f0-9]{32}")){
                try{new SessionFiles(app.getNoBackupFilesDir(),before).discard(false);}
                catch(IOException|RuntimeException ignored){}
            }
        }catch(IOException | RuntimeException | OutOfMemoryError error){
            result=Notice.STORAGE;
            // Keep this session for retry on the next launch. Never offer an older ZIP as this report.
            prefs.edit().putString("phase","sealing").putString("notice",result.name()).commit();
        }finally{
            final Notice show=result;
            main.post(()->{saving=false;pending=show;notifyLogs();});
        }
    }
    static String readyId(){
        return prefs==null?"":prefs.getString("ready","");
    }
    static boolean hasReport(){
        String key=readyId();
        return key.matches("[a-f0-9]{32}") && new File(app.getNoBackupFilesDir(),"feedback-"+key+"/report.zip").isFile();
    }
    static void retryExport(){if(hasReport() && !active && !saving)post(Notice.SAVED);else notifyLogs();}
    static void export(String id,Uri uri,Done done){
        io.execute(()->{
            try{
                if(!id.equals(readyId()) || !hasReport())throw new IOException();
                File file=new File(app.getNoBackupFilesDir(),"feedback-"+id+"/report.zip");
                try(OutputStream out=app.getContentResolver().openOutputStream(uri,"wt")){
                    if(out==null)throw new IOException();
                    java.nio.file.Files.copy(file.toPath(),out);
                }
                main.post(()->done.finish(null));
            }catch(Exception e){main.post(()->done.finish("导出失败，请重新选择保存位置"));}
        });
    }
}
