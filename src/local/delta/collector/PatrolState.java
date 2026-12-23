package local.delta.collector;

import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/** Presentation only. A saved marker alone never authorizes a launch. */
final class PatrolState {
    static final String TRACKED="longTaskUnfinished";
    static final int NO_ALARM=0, NORMAL=1, EXACT=2;
    private static final DateTimeFormatter TIME=DateTimeFormatter.ofPattern("HH:mm",Locale.CHINA);
    private static final DateTimeFormatter DATE=DateTimeFormatter.ofPattern("MM-dd HH:mm",Locale.CHINA);
    final String status, detail, button;
    final boolean alert;
    private PatrolState(String status,String detail,String button,boolean alert){
        this.status=status;this.detail=detail;this.button=button;this.alert=alert;
    }
    static PatrolState idle(boolean checking,boolean interrupted,boolean busy){
        if(checking)return new PatrolState("正在恢复任务状态…","","正在恢复…",false);
        if(busy)return new PatrolState("任务处理中","","任务处理中",false);
        if(interrupted)return new PatrolState("上次任务已中断","请核对计划后重新启动","重新启动",true);
        return new PatrolState("尚未启动任务","","开始任务",false);
    }
    PatrolState interruptedBy(String reason){
        if(!alert || reason.isEmpty())return this;
        return new PatrolState(status,reason+"\n"+detail,button,true);
    }
    PatrolState retrying(String reason){
        if(reason.isEmpty())return this;
        String title=alert?status:"本轮异常，等待重试";
        return new PatrolState(title,detail+"\n"+reason,button,true);
    }
    static boolean connection(String report){
        return report!=null && report.replaceFirst("^已暂停[：:]?\\s*","").startsWith("连接超时");
    }
    static String notificationReason(String report){
        return connection(report)?report.replaceFirst("^已暂停[：:]?\\s*",""):summary(report);
    }
    static String summary(String report){
        String reason=report.split("\n",2)[0].replaceFirst("^已暂停[：:]?","").trim();
        return reason.isEmpty()?"本轮执行失败":reason;
    }
    static PatrolState running(String status){
        return new PatrolState(status,"","停止任务",false);
    }
    static PatrolState waiting(long now,long left,ZoneId zone,boolean scheduled,boolean deferred,
                               int alarm,boolean remote,boolean disconnected){
        if(left<=0)return running("已到点，等待上号");
        ZonedDateTime today=Instant.ofEpochMilli(now).atZone(zone);
        ZonedDateTime next=Instant.ofEpochMilli(now+left).atZone(zone);
        long days=next.toLocalDate().toEpochDay()-today.toLocalDate().toEpochDay();
        String when=days==0?TIME.format(next):days==1?"明天 "+TIME.format(next):DATE.format(next);
        String status=deferred?"已避开防顶号时段":scheduled?"已预约":"等待下次上线";
        boolean alert=false;
        if(alarm==NO_ALARM){status="闹钟失效，请保持助手运行";alert=true;}
        else if(disconnected){status="控制服务未连接";alert=true;}
        else if(!remote && alarm==NORMAL){status="普通闹钟，可能延迟";alert=true;}
        long sec=(left+999)/1000;
        String countdown=String.format(Locale.CHINA,"%02d:%02d:%02d",sec/3600,sec/60%60,sec%60);
        return new PatrolState(status,when+" 上线 · 剩余 "+countdown,"停止任务",alert);
    }
}
