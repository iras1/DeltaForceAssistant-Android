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
        System.out.println(n+" patrol UI checks passed");
    }
}
