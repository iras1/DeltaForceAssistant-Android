package local.delta.collector;

import android.app.*;
import android.content.*;
import android.os.*;

public class PatrolService extends Service {
    private PowerManager.WakeLock wake;
    static Notification.Builder notification(Context context,String channel,String name){
        NotificationManager manager=context.getSystemService(NotificationManager.class);
        manager.createNotificationChannel(new NotificationChannel(channel,name,channel.equals("patrol")?NotificationManager.IMPORTANCE_LOW:NotificationManager.IMPORTANCE_DEFAULT));
        PendingIntent home=PendingIntent.getActivity(context,0,new Intent(context,Main.class).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(context,channel).setSmallIcon(android.R.drawable.ic_popup_sync).setContentIntent(home);
    }
    public void onCreate(){
        super.onCreate();
        wake=getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"delta:patrol");wake.acquire();
    }
    public int onStartCommand(Intent intent,int flags,int id){
        Diagnostics.event("patrol.service.start");
        String message=intent!=null && "test_wake".equals(intent.getAction())?"正在测试定时唤醒":"循环巡检中，点此返回任务台";
        Notification.Builder builder=notification(this,"patrol","循环巡检").setContentTitle("特勤处助手");
        if("native".equals(getSharedPreferences("Main",0).getAll().get("runDisplay"))
                && (intent==null || !"test_wake".equals(intent.getAction()))){
            message="原生屏任务 · 可在任务台或通知栏停止";
            Intent stop=new Intent(this,Main.class).setAction("local.delta.collector.STOP_NATIVE")
                    .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
            builder.addAction(new Notification.Action.Builder((android.graphics.drawable.Icon)null,"停止任务",
                    PendingIntent.getActivity(this,31,stop,PendingIntent.FLAG_IMMUTABLE)).build());
        }
        startForeground(31,builder.setContentText(message).setOngoing(true).build());
        if(intent!=null && "test_wake".equals(intent.getAction()))
            new Handler(Looper.getMainLooper()).postDelayed(()->stopSelf(id),180000);
        return START_NOT_STICKY;
    }
    public android.os.IBinder onBind(Intent i){return null;}
    public void onDestroy(){Diagnostics.event("patrol.service.stop");if(wake!=null && wake.isHeld())wake.release();super.onDestroy();}
    static boolean enabled(Main app,String event){
        SharedPreferences p=app.devicePrefs();
        return p.getBoolean("localAlerts",true) && p.getBoolean("local."+event,!event.equals("start"));
    }
    static void starting(Main app){
        if(!enabled(app,"start"))return;
        try{
            NotificationManager manager=app.getSystemService(NotificationManager.class);
            if(manager.areNotificationsEnabled())manager.notify(34,notification(app,"round_start","任务开始")
                    .setContentTitle(app.notificationPrefix()+"任务开始")
                    .setContentText("正在前往特勤处……").setAutoCancel(true).build());
        }catch(RuntimeException ignored){Diagnostics.event("notification.start.unavailable");}
    }
    static void problem(Main app,String report){
        push(app,Webhook.failureMessage(report));
        boolean warehouse=report.contains("仓库空间不足");
        if(!enabled(app,warehouse?"full":"error"))return;
        NotificationManager manager=app.getSystemService(NotificationManager.class);
        Notification alert=notification(app,warehouse?"storage":"task_errors",warehouse?"仓库提醒":"任务异常")
                .setContentTitle(app.notificationPrefix()+(warehouse?"任务已停止 · 仓库空间不足":"任务异常，已停止"))
                .setContentText(report).setStyle(new Notification.BigTextStyle().bigText(report))
                .setAutoCancel(true).build();
        if(manager.areNotificationsEnabled())manager.notify(32,alert);
    }
    static void roundCompleted(Main app){
        SharedPreferences prefs=app.getPreferences(0);
        boolean skipped=StationStatus.hasLevelSkip(prefs,Main.DEPT.length);
        boolean review=StationStatus.hasReview(prefs,Main.DEPT.length);
        if(!review && !skipped && PushStore.count(app)==0)return;
        String report=StationStatus.summary(prefs,app.activePackage,Main.DEPT,System.currentTimeMillis());
        push(app,report);
        if((skipped || review) && enabled(app,"error")){
            NotificationManager manager=app.getSystemService(NotificationManager.class);
            if(manager.areNotificationsEnabled())manager.notify(33,notification(app,"task_errors","任务异常")
                    .setContentTitle(app.notificationPrefix()+(review?"部分制造站待复查":"本轮收菜完成 · 已跳过等级不足的制造站"))
                    .setContentText(review?"请查看制造总览和运行日志":"请核对制造总览中的等级")
                    .setStyle(new Notification.BigTextStyle().bigText(report)).setAutoCancel(true).build());
        }
    }
    // Event entry for other tasks. Pass a user-facing summary only.
    static void push(Main app,String summary){
        final String message=app.notificationPrefix()+summary;
        final RunLog owner=app.desk.runLog;
        final String profile=app.profileId();
        int generation=app.desk.runLog.generation();
        for(PushChannel channel:PushChannel.values()){
            SharedPreferences settings=PushStore.source(app,channel);
            if(!PushStore.enabled(settings,channel))continue;
            java.util.function.Consumer<Boolean> result=sent->{
                if(sent)Diagnostics.event("notification.sent");
                else app.runOnUiThread(()->{
                    if(!app.isDestroyed() && owner==app.desk.runLog && profile.equals(app.profileId()))
                        app.desk.pushFailed(generation,channel.title);
                });
            };
            try{channel.dispatch(PushStore.read(settings,channel),message,result);}
            catch(Exception ignored){result.accept(false);}
        }
    }
}
