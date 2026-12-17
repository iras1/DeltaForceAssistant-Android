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

/** Opt-in, app-only flight recorder. Never pass untrusted strings to event(). */
public final class Diagnostics extends Application {
    // v1.0.2 only asked for text logs. Screenshots require a new opt-in.
    private static final String KEY="debugWithIncidentV1";
    private static IncidentArchive archive;
    static volatile long incidentTime;
    static volatile boolean imageAvailable, saving, incidentFailed;
    private static final String EXPORT_PREFIX="diagnostic-export-";
    private static final Handler main=new Handler(Looper.getMainLooper());
    private static final ThreadPoolExecutor io=new ThreadPoolExecutor(1,1,15,TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(512),r->new Thread(r,"diagnostic-writer"));
    static { io.allowCoreThreadTimeOut(true); }
    private static final AtomicInteger dropped=new AtomicInteger();
    private static volatile boolean active;
    private static volatile boolean writeFailed;
    private static volatile long lastMain;
    private static volatile int generation;
    private static DebugStore store;
    private static Diagnostics app;
    private static WeakReference<Main> screen=new WeakReference<>(null);
    private static Timer pulse;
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
    private static Thread.UncaughtExceptionHandler original,hook;
    @Override public void onCreate(){
        super.onCreate();
        if(!getPackageName().equals(Application.getProcessName()))return;
        app=this;
        store=new DebugStore(getNoBackupFilesDir(),2*1024*1024);
        archive=new IncidentArchive(getNoBackupFilesDir());
        io.execute(()->{
            try{
                archive.discardPending();
                incidentTime=archive.latest.lastModified();
                imageAvailable=archive.hasImage();
                File[] abandoned=getCacheDir().listFiles((dir,n)->n.startsWith(EXPORT_PREFIX) && n.endsWith(".zip"));
                if(abandoned!=null)for(File old:abandoned)old.delete();
            }catch(IOException|RuntimeException e){incidentFailed=true;}
            notifyLogs();
        });
        if(getSharedPreferences("diagnostics",0).getBoolean(KEY,false))set(true);
    }
    static boolean enabled(){return active;}
    static boolean failed(){return writeFailed;}
    static boolean hasRecords(){return active || saving || incidentTime>0 || store.exists();}
    static void attach(Main activity){screen=new WeakReference<>(activity);event("activity.create");}
    static void detach(Main activity){if(screen.get()==activity)screen.clear();event("activity.destroy");}
    static void set(boolean on){
        if(active==on)return;
        app.getSharedPreferences("diagnostics",0).edit().putBoolean(KEY,on).apply();
        if(!on){
            event("record.stop");
            active=false;
            generation++;
            pulse.cancel();
            if(Thread.getDefaultUncaughtExceptionHandler()==hook)Thread.setDefaultUncaughtExceptionHandler(original);
            return;
        }
        writeFailed=false;
        final int token=++generation;
        active=true;
        original=Thread.getDefaultUncaughtExceptionHandler();
        Thread.UncaughtExceptionHandler next=original;
        hook=(t,error)->{
            try{
                if(active && token==generation){
                    String report=line("CRASH tid="+t.getId()+" "+DebugStore.trace(error));
                    if(Thread.currentThread().getName().equals("diagnostic-writer"))write(report);
                    else{
                        Future<?> saved=io.submit(()->write(report));
                        saved.get(700,TimeUnit.MILLISECONDS);
                    }
                }
            }catch(Throwable ignored){}
            finally{if(next!=null)next.uncaughtException(t,error);}
        };
        Thread.setDefaultUncaughtExceptionHandler(hook);
        sampled.clear();
        event("record.start diagnostic=4 sdk="+Build.VERSION.SDK_INT+" Android="+Build.VERSION.RELEASE
                +" device="+Build.MANUFACTURER+"/"+Build.MODEL+" abi="+Build.SUPPORTED_ABIS[0]
                +" pid="+android.os.Process.myPid());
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
                            +" lowMemory="+mem.lowMemory+" dropped="+dropped.get());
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
    @Override public void onTrimMemory(int level){super.onTrimMemory(level);if(active)event("memory.trim "+level);}
    private static String line(String data){
        return java.time.Instant.now()+" +"+SystemClock.elapsedRealtime()+"ms t"+android.os.Process.myTid()+" "+data;
    }
    private static void write(String data){
        try{store.add(data);}
        catch(IOException|RuntimeException e){writeFailed=true;}
    }
    static void event(String data){
        if(!active)return;
        String record=line(data);
        try{io.execute(()->write(record));}catch(RejectedExecutionException e){dropped.incrementAndGet();}
    }
    static void error(String stage,Throwable e){
        if(!active)return;
        try{event("ERROR "+stage+" "+DebugStore.trace(e));}
        catch(RuntimeException ignored){event("ERROR "+stage+" trace unavailable");}
    }
    static void step(String stage,String raw){
        if(!active)return;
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
                +"\n记录时间 "+java.time.Instant.now()+"\n当前进程丢弃记录 "+dropped.get()+"\n";
    }
    static void release(android.graphics.Bitmap bitmap){
        if(bitmap!=null && !bitmap.isRecycled())bitmap.recycle();
    }
    // Ownership of the detached game bitmap is transferred here, never the main display.
    static void incident(String reason,String steps,String context,android.graphics.Bitmap frame,GameFrames renderer){
        if(!active){release(frame);return;}
        CompletableFuture<android.graphics.Bitmap> capture=frame==null && renderer!=null?
                renderer.incidentFrame():CompletableFuture.completedFuture(frame);
        String time=java.time.Instant.now().toString();
        String message=DebugStore.safeRun(reason);
        String recent=DebugStore.safeRun(steps);
        event("incident "+time+" "+DebugStore.codes(reason)+" "+context.replace('\n',' '));
        saving=true;
        notifyLogs();
        try{io.execute(()->{
            android.graphics.Bitmap owned=null;
            try{
                try{owned=capture.get(2,TimeUnit.SECONDS);}
                catch(Exception unavailable){capture.thenAccept(Diagnostics::release);}
                byte[] snapshot=store.snapshot();
                String detail=device()+"异常时间 "+time+"\n"+context+"\n原因 "+message;
                boolean image=owned!=null && !owned.isRecycled();
                try{
                    FeedbackReport report=new FeedbackReport(image?owned:null,detail+(image?"已抓取虚拟屏画面":"无有效虚拟屏画面"),recent);
                    archive.save(out->report.write(out,snapshot));
                }catch(IOException|RuntimeException badImage){
                    if(!image)throw badImage;
                    image=false;
                    FeedbackReport report=new FeedbackReport(null,detail+"画面写入失败，已保留日志",recent);
                    archive.save(out->report.write(out,snapshot));
                }
                imageAvailable=image;
                incidentTime=archive.latest.lastModified();
                incidentFailed=false;
                write(line("incident.saved image="+image));
            }catch(IOException|RuntimeException e){
                incidentFailed=true;imageAvailable=false;incidentTime=0;
                try{archive.clear();}catch(IOException ignored){}
                write(line("ERROR incident.write "+DebugStore.trace(e)));
            }finally{release(owned);saving=false;notifyLogs();}
        });}catch(RejectedExecutionException full){
            capture.thenAccept(Diagnostics::release);saving=false;incidentFailed=true;imageAvailable=false;incidentTime=0;
            dropped.incrementAndGet();notifyLogs();
        }
    }
    static void clear(Done done){
        try{io.execute(()->{
            try{
                archive.clear();incidentTime=0;imageAvailable=false;incidentFailed=false;
                store.clear();writeFailed=false;dropped.set(0);
                if(active)write(line("record.cleared recording=true"));
                main.post(()->done.finish("已清空本机调试记录和异常画面"));
            }catch(Exception e){main.post(()->done.finish("清空失败，请检查存储空间"));}
            notifyLogs();
        });}catch(RejectedExecutionException busy){done.finish("记录繁忙，请稍后重试");}
    }
    static void export(Uri uri,Done done){
        try{io.execute(()->{
            File temp=null;
            try{
                byte[] bytes=store.snapshot();
                if(bytes.length==0 && incidentTime==0){
                    main.post(()->done.finish("暂无调试记录，请先开启调试模式并复现问题"));return;
                }
                temp=File.createTempFile(EXPORT_PREFIX,".zip",app.getCacheDir());
                try(OutputStream out=new FileOutputStream(temp)){
                    archive.bundle(out,bytes,device()+(incidentFailed?"本次异常保存失败\n":""),!incidentFailed && incidentTime>0);
                }
                final File ready=temp;
                new Thread(()->{
                    try{
                        try(OutputStream out=app.getContentResolver().openOutputStream(uri,"wt")){
                            if(out==null)throw new IOException();
                            java.nio.file.Files.copy(ready.toPath(),out);
                        }
                        main.post(()->done.finish("调试 ZIP 已导出，分享前请核对画面和日志"));
                    }catch(Exception e){main.post(()->done.finish("导出失败，请重新选择保存位置"));}
                    finally{ready.delete();}
                },"diagnostic-export").start();
            }catch(Exception e){
                if(temp!=null)temp.delete();
                main.post(()->done.finish("打包失败，请检查存储空间"));
            }
        });}catch(RejectedExecutionException busy){done.finish("记录繁忙，请稍后重试");}
    }
}
