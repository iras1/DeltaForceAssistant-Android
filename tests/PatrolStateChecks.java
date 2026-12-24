package local.delta.collector;

import java.time.*;

final class PatrolStateChecks {
    static int n;
    static void check(boolean ok){if(!ok)throw new AssertionError(n+1);n++;}
    static final ZoneId ZONE=ZoneId.of("Asia/Shanghai");
    static final long NOW=Instant.parse("2026-12-18T15:00:00Z").toEpochMilli();
    static PatrolState waitFor(long delay,boolean timer,boolean deferred,int alarm,boolean remote,boolean disconnected){
        return PatrolState.waiting(NOW,delay,ZONE,timer,deferred,alarm,remote,disconnected);
    }
    public static void main(String[] args){
        check(PatrolState.idle(true,true,false).button.equals("正在恢复…"));
        check(PatrolState.idle(false,false,false).button.equals("开始任务"));
        check(PatrolState.idle(false,true,false).button.equals("重新启动"));
        check(PatrolState.idle(false,true,true).button.equals("任务处理中"));
        check(PatrolState.running("正在自动收菜").button.equals("停止任务"));
        check(waitFor(1,false,false,2,true,false).detail.endsWith("00:00:01"));
        check(waitFor(0,false,false,2,true,false).detail.isEmpty());
        check(waitFor(900000,false,false,2,true,false).detail.equals("23:15 上线 · 剩余 00:15:00"));
        check(waitFor(32400000,true,false,2,true,false).detail.equals("明天 08:00 上线 · 剩余 09:00:00"));
        check(waitFor(90000000,true,false,2,true,false).detail.equals("12-20 00:00 上线 · 剩余 25:00:00"));
        check(waitFor(900000,false,true,2,true,false).status.contains("防顶号"));
        check(waitFor(900000,true,false,2,true,false).status.equals("已预约"));
        check(waitFor(900000,false,false,2,true,false).status.contains("等待"));
        for(int a=0;a<=2;a++)for(boolean r:new boolean[]{true,false})for(boolean off:new boolean[]{true,false}){
            PatrolState s=waitFor(8000,false,false,a,r,off);
            check(s.button.equals("停止任务"));
            check(s.alert==(a==0 || off || a==1 && !r));
            check(s.detail.endsWith("00:00:08"));
        }
        String reason=PatrolState.summary("已暂停：网络尚未恢复，请检查手机网络\n技术中心 已领取");
        check(reason.equals("网络尚未恢复，请检查手机网络"));
        check(!PatrolState.idle(false,false,false).interruptedBy(reason).detail.contains(reason));
        check(PatrolState.idle(false,true,false).interruptedBy(reason).detail.startsWith(reason));
        PatrolState retry=waitFor(900000,false,false,2,true,false).retrying(reason);
        check(retry.alert && retry.status.contains("重试") && retry.button.equals("停止任务"));
        check(retry.detail.contains("00:15:00") && retry.detail.endsWith(reason));
        check(waitFor(900000,false,false,0,false,false).retrying(reason).status.contains("闹钟失效"));
        check(LoginTiming.retryDelay(NOW,new long[]{0,NOW-1,NOW},0,false)==1800000);
        check(LoginTiming.retryDelay(NOW,new long[]{NOW+3600000,NOW+600000},0,false)==600000);
        check(LoginTiming.retryDelay(NOW,new long[]{NOW+1800000},0,false)==1800000);
        check(LoginTiming.retryDelay(NOW,new long[]{NOW+120000},10,false)==110000);
        check(LoginTiming.retryDelay(NOW,new long[]{NOW+2000},10,false)==2000);
        check(LoginTiming.retryDelay(NOW,new long[]{NOW+1799000},15,true)==1800000);
        check(LoginTiming.retryDelay(NOW,new long[]{NOW+1799000},0,true)==1799000);
        check(LoginTiming.nextDelay(NOW,Long.MAX_VALUE,true,10,false)==1800000);
        check(LoginTiming.nextDelay(NOW,NOW+3600000,true,0,false)==1800000);
        check(LoginTiming.nextDelay(NOW,NOW+1800000,true,0,false)==1800000);
        check(LoginTiming.nextDelay(NOW,NOW+600000,true,10,false)==590000);
        check(LoginTiming.nextDelay(NOW,NOW+1799000,true,10,true)==1800000);
        check(LoginTiming.nextDelay(NOW,NOW+3600000,false,10,false)==3590000);
        System.out.println(n+" patrol UI and retry timing checks passed");
    }
}
