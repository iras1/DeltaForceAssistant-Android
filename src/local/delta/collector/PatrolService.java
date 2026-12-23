package local.delta.collector;

import android.app.*;
import android.content.*;
import android.os.*;

public class PatrolService extends com.aliothmoon.maafw.service.RunForegroundService {
    // Distinct from the pending-alarm notice cleared when Main accepts the round.
    private static final int ROUND_STARTED=35;
    static Notification.Builder notification(Context context,String channel,String name){
        NotificationManager manager=context.getSystemService(NotificationManager.class);
        manager.createNotificationChannel(new NotificationChannel(channel,name,channel.equals("patrol")?NotificationManager.IMPORTANCE_LOW:NotificationManager.IMPORTANCE_DEFAULT));
        PendingIntent home=PendingIntent.getActivity(context,0,new Intent(context,Main.class).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(context,channel).setSmallIcon(android.R.drawable.ic_popup_sync).setContentIntent(home);
    }
    @Override protected void event(String message){Diagnostics.event(message);}
    @Override protected Notification buildNotification(boolean test){
        String message=test?"正在测试定时唤醒":"任务运行中，点此返回任务台";
        Notification.Builder builder=notification(this,"patrol","循环巡检").setContentTitle("特勤处助手");
        if("native".equals(getSharedPreferences("Main",0).getAll().get("runDisplay"))
                && !test){
            message="原生屏任务 · 可在任务台或通知栏停止";
            Intent stop=new Intent(this,Main.class).setAction("local.delta.collector.STOP_NATIVE")
                    .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
            builder.addAction(new Notification.Action.Builder((android.graphics.drawable.Icon)null,"停止任务",
                    PendingIntent.getActivity(this,31,stop,PendingIntent.FLAG_IMMUTABLE)).build());
        }
        return builder.setContentText(message).setOngoing(true).build();
    }
    static boolean enabled(Main app,String event){
        SharedPreferences p=app.devicePrefs();
        return p.getBoolean("localAlerts",true) && p.getBoolean("local."+event,!event.equals("start"));
    }
    static void starting(Main app){
        if(!enabled(app,"start"))return;
        try{
            NotificationManager manager=app.getSystemService(NotificationManager.class);
            if(manager.areNotificationsEnabled())manager.notify(ROUND_STARTED,notification(app,"round_start","任务开始")
                    .setContentTitle(app.notificationPrefix()+"任务开始")
                    .setContentText("正在前往特勤处……").setAutoCancel(true).build());
        }catch(RuntimeException ignored){Diagnostics.event("notification.start.unavailable");}
    }
    static void retrying(Main app,String reason,String next){
        String body=reason+"\n"+next;
        push(app,"本轮异常，已安排重试\n"+body);
        if(!enabled(app,"error"))return;
        try{
            NotificationManager manager=app.getSystemService(NotificationManager.class);
            if(manager.areNotificationsEnabled())manager.notify(32,
                    notification(app,"task_errors","任务异常")
                    .setContentTitle(app.notificationPrefix()+"本轮异常 · "+next)
                    .setContentText(reason).setStyle(new Notification.BigTextStyle().bigText(body))
                    .setAutoCancel(true).build());
        }catch(RuntimeException ignored){Diagnostics.event("notification.retry.unavailable");}
    }
    static void problem(Main app,String report){
        push(app,PatrolState.connection(report)?PatrolState.notificationReason(report):
                PatrolState.summary(report).contains("仓库空间不足")?PatrolState.summary(report):Webhook.failureMessage(report));
        boolean warehouse=PatrolState.summary(report).contains("仓库空间不足");
        if(!enabled(app,warehouse?"full":"error"))return;
        try{
            NotificationManager manager=app.getSystemService(NotificationManager.class);
            Notification alert=notification(app,warehouse?"storage":"task_errors",warehouse?"仓库提醒":"任务异常")
                .setContentTitle(app.notificationPrefix()+(warehouse?"任务已停止 · 仓库空间不足":"任务异常，已停止"))
                .setContentText(report).setStyle(new Notification.BigTextStyle().bigText(report))
                .setAutoCancel(true).build();
            if(manager.areNotificationsEnabled())manager.notify(32,alert);
        }catch(RuntimeException ignored){Diagnostics.event("notification.problem.unavailable");}
    }
    static void roundCompleted(Main app,String notice){
        if(!notice.isEmpty()){
            push(app,notice);
            boolean full=notice.startsWith("仓库空间不足");
            if(enabled(app,full?"full":"error"))try{
                NotificationManager manager=app.getSystemService(NotificationManager.class);
                if(manager.areNotificationsEnabled())manager.notify(33,
                    notification(app,full?"storage":"task_errors",full?"仓库提醒":"任务异常")
                    .setContentTitle(app.notificationPrefix()+(full?"仓库空间不足":"部分制造站待核对"))
                    .setContentText(notice).setStyle(new Notification.BigTextStyle().bigText(notice))
                    .setAutoCancel(true).build());
            }catch(RuntimeException unavailable){Diagnostics.event("notification.round.unavailable");}
            return;
        }
        SharedPreferences prefs=app.getPreferences(0);
        boolean skipped=StationStatus.hasLevelSkip(prefs,Main.DEPT.length);
        boolean review=StationStatus.hasReview(prefs,Main.DEPT.length);
        if(!review && !skipped && PushStore.count(app)==0)return;
        String report=StationStatus.summary(prefs,app.activePackage,Main.DEPT,System.currentTimeMillis());
        push(app,report);
        if((skipped || review) && enabled(app,"error"))try{
            NotificationManager manager=app.getSystemService(NotificationManager.class);
            if(manager.areNotificationsEnabled())manager.notify(33,notification(app,"task_errors","任务异常")
                    .setContentTitle(app.notificationPrefix()+(review?"部分制造站待复查":"本轮收菜完成 · 已跳过等级不足的制造站"))
                    .setContentText(review?"请查看制造总览和运行日志":"请核对制造总览中的等级")
                    .setStyle(new Notification.BigTextStyle().bigText(report)).setAutoCancel(true).build());
        }catch(RuntimeException ignored){Diagnostics.event("notification.round.unavailable");}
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
