package local.delta.collector;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Collections;

import static local.delta.collector.Round.Action.*;
import static local.delta.collector.Pending.Send.*;

public final class PolicyTest {
    private static int passed;
    private static void check(boolean condition) {
        if (!condition) throw new AssertionError("failed after "+passed+" assertions");
        passed++;
    }
    private static Round fresh(Round.Mode mode) {
        return new Round(mode,15,new RetryPlan(1700000000000L,10,false,DailyExclusions.OFF));
    }
    private static Round.Frame frame(long t,String s,long... left) {
        boolean cards = s.matches("[RTLIC?]{4}");
        return new Round.Frame(t,t,cards?"Overview":s,cards?s:"----",
                left.length==4?left:new long[]{-1,-1,-1,-1},1280,0,0);
    }
    private static void expect(Round r,long t,String s,Round.Action expected,long...left) {
        Round.Action got=r.step(t,frame(t,s,left));
        if (got!=expected) throw new AssertionError(t+"/"+s+" expected "+expected+" got "+got+" "+r.end+" "+r.log);
        check(true);
    }
    private static void begin(Round r) {
        expect(r,500,"RRRR",CLAIM);
        check(r.x==269 && r.y==260);
    }
    private static void network(Round.Mode mode) {
        Round r=fresh(mode);
        begin(r);r.ack(501,SENT);
        expect(r,1000,"Reward",CLOSE);r.ack(1001,SENT);
        expect(r,1500,"Reward",WAIT);
        expect(r,2100,"Reward",CLOSE);r.ack(2101,SENT);
        // The next station is claimed on the first overview after the reward.
        expect(r,2500,"IRRR",CLAIM);check(r.station==1);r.ack(2501,SENT);
        expect(r,4000,"Full",WAIT);
        expect(r,4900,"Full",WAIT);
        expect(r,5500,"IRRR",CLAIM);r.ack(5501,SENT);
        expect(r,6100,"Wait",WAIT);
        expect(r,6500,"Confirm",CONFIRM);
        check(r.x>640 && r.y==495);r.ack(6501,SENT);
        expect(r,6700,"IRRR",WAIT);
        expect(r,6800,"Wait",WAIT);
        expect(r,8400,"Confirm",WAIT);
        expect(r,8500,"Confirm",CONFIRM);r.ack(8501,SENT);
        expect(r,93000,"Wait",WAIT);
        expect(r,96099,"Confirm",CONFIRM);r.ack(96099,SENT);
        expect(r,96100,"Wait",DONE);
        check(r.notices.size()==1 && r.receipts[0]==1 && r.receipts[2]==0);
        String msg=r.notices.get(0);
        check(msg.startsWith("连接超时") && msg.contains("技术中心　已领取") &&
            msg.contains("工作台　仓库空间不足") && msg.contains("制药台　已点击，领取结果未确认") &&
            msg.contains("防具台　未检查"));
        check((mode==Round.Mode.AUTO)==msg.contains("下次重试"));
        check(r.retryAt==(mode==Round.Mode.AUTO ? 1700000000000L+96100+1800000 : 0));
        expect(r,97000,"IRRR",DONE);
        check(r.notices.size()==1);
        r=fresh(mode);
        expect(r,0,"Exception",OK);r.ack(5,SENT);
        expect(r,505,"Exception",WAIT);
        expect(r,1005,"Exception",WAIT);
        expect(r,2006,"Exception",OK);r.ack(2007,SENT);
        expect(r,90000,"Exception",DONE);
        check(r.notices.size()==1 && r.notices.get(0).contains("防具台　未检查"));
        r=fresh(mode);
        expect(r,0,"Wait",WAIT);
        expect(r,90000,"Unknown",DONE);
        check(r.end.equals("连接超时"));
        r=fresh(mode);
        expect(r,0,"Exception",OK);r.ack(5,SENT);
        expect(r,1200,"RRRR",WAIT);
        expect(r,1800,"RRRR",WAIT);
        expect(r,2700,"RRRR",CLAIM);
    }
    private static void timers(Round.Mode mode) {
        Round r=fresh(mode);
        for(int i=0;i<5;i++)expect(r,i*500,"TTIL",WAIT,92000-i*500,152000-i*500,-1,-1);
        expect(r,90000,"TTIL",WAIT,2000,62000,-1,-1);
        expect(r,92500,"RTIL",CLAIM);r.ack(92501,SENT);
        expect(r,93000,"ITIL",WAIT);
        expect(r,93500,"ITIL",WAIT);
        check(r.receipts[0]==1);
        expect(r,94000,"ITIL",WAIT,-1,58000,-1,-1);
        expect(r,151000,"ITIL",WAIT,-1,1000,-1,-1);
        expect(r,152500,"IRIL",CLAIM);r.ack(152501,SENT);
        expect(r,153000,"IIIL",WAIT);
        expect(r,153500,"IIIL",WAIT);
        expect(r,154000,"IIIL",DONE);
        expect(r,154500,"IIIL",DONE);
        check(r.receipts[0]==1 && r.receipts[1]==1);
        r=fresh(mode);
        expect(r,0,"TIII",DONE,120001,-1,-1,-1);
        check(r.states[0].contains("制造中") && "空闲".equals(r.states[1]) && "空闲".equals(r.states[3]));
        r=fresh(mode);
        for(int i=0;i<5;i++)expect(r,i*500,"TIII",WAIT,120000,-1,-1,-1);
        expect(r,119999,"TIII",WAIT,1000,-1,-1,-1);
        expect(r,120000,"TIII",DONE,1000,-1,-1,-1);
        r=fresh(mode);
        for(int i=0;i<4;i++)expect(r,i*500,"TIII",WAIT,1000,-1,-1,-1);
        expect(r,2500,"RIII",CLAIM);
    }
    // First station already collected in a separate run. The remaining products
    // mature 15 and 19 seconds apart. A timer is never a signal to tap a card.
    private static void staggered(Round.Mode mode) {
        Round r=fresh(mode);
        for(int i=0;i<5;i++)expect(r,i*500,"ITTT",WAIT,-1,65000-i*500,80000-i*500,99000-i*500);
        expect(r,64000,"ITTT",WAIT,-1,1000,16000,35000);
        int[] due={0,65000,80000,99000};
        for(int i=1;i<4;i++){
            int at=due[i];
            String ready=new String[]{"","IRTT","IIRT","IIIR"}[i];
            String idle=new String[]{"","IITT","IIIT","IIII"}[i];
            expect(r,at,ready,CLAIM);
            check(r.station==i);
            Round.Frame confirm=new Round.Frame(at+690,at+690,"Overview",ready,new long[4],1565,58,0);
            check(r.relocate(at+700,confirm));
            check(r.x==327+258*(i%2) && r.y==260+270*(i/2));
            r.ack(at+710,SENT);
            expect(r,at+1200,idle,WAIT);
            expect(r,at+1620,"Reward",CLOSE);
            check(r.receipts[i]==1 && r.receipts[0]==0);
            r.ack(at+1650,SENT);
            expect(r,at+2200,idle,i==3?DONE:WAIT);
            expect(r,at+2900,idle,i==3?DONE:WAIT,-1,-1,80000-at-2900,99000-at-2900);
        }
        check(r.end.equals("完成") && r.notices.isEmpty());
        check(java.util.Arrays.equals(r.receipts,new int[]{0,1,1,1}));
    }
    private static void safety() {
        check(InputResult.classify("")==SENT);
        check(InputResult.classify(null)==UNKNOWN);
        check(InputResult.classify("系统输入结果不明，未重发")==UNKNOWN);
        check(InputResult.classify("触控已请求，结果不明，未重发")==UNKNOWN);
        check(InputResult.classify("任务已取消，手势未发送")==NOT_SENT);
        check(InputResult.classify("系统输入未发送，请检查任务状态")==NOT_SENT);
        check(InputResult.classify("entry_frame_changed_no_input local")==NOT_SENT);
        check(InputResult.classify("SecurityException: INJECT_EVENTS permission denied")==NOT_SENT);
        Round r=fresh(Round.Mode.ONCE);
        begin(r);r.ack(501,NOT_SENT);
        expect(r,700,"RRRR",CLAIM);r.ack(701,NOT_SENT);
        check(r.step(1400,frame(700,"RRRR"))==WAIT);
        check(r.step(1600,new Round.Frame(1600,1600,"Overview","RRRR",new long[4],1565,144,3))==CLAIM);r.ack(1601,NOT_SENT);
        check(r.step(2100,new Round.Frame(2100,2100,"Overview","RRRR",new long[4],1565,147,1))==CLAIM);
        check(r.x==416 && r.y==261);
        r.ack(2101,UNKNOWN);
        expect(r,2200,"RRRR",WAIT);
        expect(r,3100,"RRRR",WAIT);expect(r,3101,"RRRR",CLAIM);r.ack(3102,UNKNOWN);
        expect(r,30500,"????",WAIT);
        check(r.receipts[0]==0 && Summary.UNKNOWN.equals(r.states[0]));
        expect(r,33200,"RRRR",CLAIM);check(r.station==1);
        r=fresh(Round.Mode.ONCE);
        begin(r);r.ack(501,SENT);
        expect(r,700,"Error",WAIT);
        expect(r,900,"Wait",WAIT);
        expect(r,60000,"Confirm",CONFIRM);r.ack(60001,SENT);
        expect(r,60500,"Wait",WAIT);
        expect(r,61100,"RRRR",WAIT);
        expect(r,61600,"RRRR",WAIT);
        expect(r,62000,"RRRR",WAIT);
        expect(r,62500,"RRRR",WAIT);
        expect(r,64099,"RRRR",WAIT);
        expect(r,64100,"RRRR",WAIT);
        expect(r,64500,"RRRR",WAIT);
        expect(r,65000,"RRRR",CLAIM);r.ack(65010,SENT);
        expect(r,66000,"RRRR",WAIT);
        expect(r,66009,"RRRR",WAIT);
        expect(r,66010,"RRRR",CLAIM);r.ack(66011,SENT);
        expect(r,70000,"Reward",CLOSE);r.ack(70001,SENT);
        check(r.receipts[0]==1);
        r=fresh(Round.Mode.ONCE);
        begin(r);r.ack(501,SENT);
        expect(r,900,"Wait",WAIT);
        expect(r,1100,"Full",WAIT);
        expect(r,2300,"RRRR",WAIT);
        expect(r,2800,"RRRR",WAIT);
        expect(r,3900,"RRRR",CLAIM);check(r.station==1);
        r=fresh(Round.Mode.ONCE);
        for(int i=0;i<60;i++) {
            expect(r,i*500,"RRRR",CLAIM);
            r.ack(i*500,NOT_SENT);
        }
        expect(r,30000,"RRRR",WAIT);check(r.states[0].equals("未能发出领取"));
        r=fresh(Round.Mode.ONCE);
        begin(r);r.ack(501,UNKNOWN);
        expect(r,700,"IIII",WAIT);
        expect(r,1200,"IIII",WAIT);
        check(r.receipts[0]==1);
        r=fresh(Round.Mode.ONCE);
        expect(r,0,"IIII",DONE);check(r.receipts[0]==0 && "空闲".equals(r.states[3]));
        // One frame settles every card before the first claim.
        r=fresh(Round.Mode.ONCE);
        expect(r,0,"TLRR",CLAIM,200000,-1,-1,-1);
        check(r.station==2 && r.states[0].startsWith("制造中") && "未解锁".equals(r.states[1]) && r.states[3]==null);
        r=fresh(Round.Mode.ONCE);
        expect(r,0,"?III",WAIT);
        expect(r,1000,"Unknown",WAIT);
        expect(r,31000,"Unknown",DONE);
        check(r.end.equals("未恢复制造总览") && r.retryableFailure);
        for(String page:new String[]{"Unknown","Error","Full"}){
            r=fresh(Round.Mode.AUTO);
            expect(r,0,"?III",WAIT);
            expect(r,1000,page,WAIT);
            expect(r,31000,page,DONE);
            check(r.retryableFailure);
        }
        r=fresh(Round.Mode.ONCE);
        begin(r);r.ack(500,SENT);
        expect(r,1000,"Error",WAIT);
        expect(r,2000,"RRRR",CLAIM);r.ack(2001,SENT);
        expect(r,4500,"RRRR",CLAIM);r.ack(4500,SENT);
        expect(r,5000,"Error",WAIT);
        expect(r,6000,"RRRR",CLAIM);r.ack(6001,SENT);
        expect(r,30499,"RRRR",CLAIM);r.ack(30499,SENT);expect(r,30500,"RRRR",WAIT);
        expect(r,31000,"RIII",DONE);
        check(r.notices.size()==1 && r.notices.get(0).contains("重试后仍待领取") && r.receipts[0]==0);
        r=fresh(Round.Mode.ONCE);
        begin(r);r.ack(501,SENT);
        check(r.cancel(510)==DONE && r.receipts[0]==0 && Summary.UNKNOWN.equals(r.states[0]));
        expect(r,700,"RRRR",DONE);
        r=fresh(Round.Mode.ONCE);
        begin(r);r.ack(501,SENT);
        expect(r,900,"IRRR",WAIT);
        expect(r,1400,"IRRR",WAIT);
        expect(r,2000,"I?RR",WAIT);
        expect(r,2400,"I?RR",WAIT);
        expect(r,2600,"Reward",CLOSE);
        check(r.examined==0 && r.receipts[0]==1 && r.receipts[1]==0);
        r.ack(2601,UNKNOWN);
        expect(r,7600,"Reward",CLOSE);r.ack(7601,SENT);
        expect(r,8500,"IRRR",CLAIM);check(r.station==1);
        r.ack(8501,SENT);
        expect(r,9000,"Reward",CLOSE);
        check(r.examined==1 && r.receipts[0]==1 && r.receipts[1]==1);
        r=fresh(Round.Mode.ONCE);
        begin(r);
        check(!r.relocate(600,frame(500,"RRRR")));
        check(!r.relocate(700,frame(600,"Unknown")));
        check(!r.relocate(800,frame(750,"Wait")));
        check(!r.relocate(900,frame(850,"IRRR")));
        check(r.relocate(1000,new Round.Frame(950,950,"Overview","RRRR",new long[4],1565,60,2)));
        check(r.x==329 && r.y==262);
        r.ack(1000,SENT);
        expect(r,1400,"Reward",CLOSE);
        check(!r.relocate(1600,frame(1500,"IRRR")));
        check(r.relocate(1700,frame(1650,"Reward")));
        r.ack(1700,SENT);
        expect(r,2000,"Confirm",CONFIRM);
        check(!r.relocate(92000,frame(91999,"Confirm")));
        r.ack(92000,NOT_SENT);
        expect(r,92001,"Wait",DONE);
        r=fresh(Round.Mode.ONCE);
        begin(r);r.ack(501,SENT);
        expect(r,900,"TIII",WAIT,200000,-1,-1,-1);
        expect(r,1450,"TIII",DONE,199000,-1,-1,-1);
        check(r.ends[0]==200900 && r.receipts[0]==0 && r.states[0].contains("结果未确认"));
        r=fresh(Round.Mode.ONCE);
        begin(r);r.ack(501,UNKNOWN);
        expect(r,1501,"Wait",WAIT);
        expect(r,70000,"RRRR",WAIT);
        expect(r,70500,"RRRR",WAIT);
        expect(r,71200,"RRRR",CLAIM);r.ack(71201,SENT);
        expect(r,72000,"RRRR",WAIT);
        expect(r,99500,"RRRR",WAIT);
        check(r.station==-1 && r.receipts[0]==0);
    }
    private static Round.Frame tab(long t,int x) {
        return new Round.Frame(frame(t,"Unknown"),"Upgrade",x,105);
    }
    private static void tabs(Round.Mode mode) {
        Round r=fresh(mode);
        begin(r);r.ack(501,SENT);
        check(r.step(1100,new Round.Frame(frame(1100,"Unknown"),"FishPrompt",-1,-1))==WAIT);
        check(r.step(1300,new Round.Frame(frame(1300,"Unknown"),"FishPrompt",480,495))==CANCEL_FISH);
        check(!r.relocate(1350,tab(1350,146)));
        check(!r.relocate(1370,new Round.Frame(frame(1370,"Unknown"),"FishPrompt",-1,-1)));
        check(r.relocate(1380,new Round.Frame(frame(1380,"Unknown"),"FishPrompt",493,489)) && r.x==493 && r.y==489);
        r.ack(1390,SENT);
        check(r.step(1700,tab(1700,146))==UPGRADE);r.ack(1710,SENT);
        expect(r,2200,"IRRR",WAIT);expect(r,2800,"IRRR",WAIT);
        check(r.receipts[0]==1 && r.station<0);
        // A copy of a pre-disconnect capture is never a recovered page.
        r=fresh(mode);begin(r);r.ack(501,UNKNOWN);
        expect(r,1500,"Wait",WAIT);
        check(r.step(3000,tab(1400,60))==WAIT);
        check(r.step(4200,tab(1401,60))==WAIT);
        check(r.step(91500,tab(1402,60))==DONE && r.end.equals("连接超时"));
        r=fresh(mode);
        begin(r);r.ack(501,SENT);
        check(r.step(900,tab(900,146))==UPGRADE);
        check(!r.relocate(920,frame(920,"Reward")));
        check(!r.relocate(930,tab(900,50)));
        check(r.relocate(940,tab(940,62)) && r.x==62 && r.y==105);
        r.ack(945,SENT);
        check(r.step(1744,tab(1744,60))==WAIT);
        check(r.step(1745,tab(1745,60))==UPGRADE);
        r.ack(2950,SENT);
        expect(r,3200,"IRRR",WAIT);
        expect(r,3800,"IRRR",WAIT);
        check(r.receipts[0]==1 && r.station<0);
        // Other tabs do not reset the shared claim deadline.
        r=fresh(mode);begin(r);r.ack(501,SENT);
        check(r.step(900,tab(900,146))==UPGRADE);r.ack(910,SENT);
        expect(r,1200,"RRRR",WAIT);expect(r,4501,"RRRR",CLAIM);r.ack(4502,SENT);
        check(r.step(5000,tab(5000,146))==UPGRADE);r.ack(5010,SENT);
        expect(r,5200,"RRRR",WAIT);expect(r,8502,"RRRR",CLAIM);r.ack(8503,SENT);expect(r,30500,"RRRR",WAIT);
        check(r.station<0 && r.receipts[0]==0 && r.states[0].contains("重试后仍待领取"));
        expect(r,31000,"RRRR",CLAIM);check(r.station==1);
        // A lost receipt is still unknown after tab recovery.
        r=fresh(mode);begin(r);r.ack(501,UNKNOWN);
        check(r.step(900,tab(900,146))==UPGRADE);r.ack(920,SENT);
        expect(r,1200,"RRRR",WAIT);expect(r,5000,"RRRR",CLAIM);r.ack(5001,UNKNOWN);
        expect(r,30502,"RRRR",WAIT);check(r.receipts[0]==0 && r.station<0);
        r=fresh(mode);begin(r);r.ack(501,SENT);
        check(r.step(800,tab(800,146))==UPGRADE);r.ack(810,UNKNOWN);
        check(r.step(3000,tab(3000,146))==UPGRADE);r.ack(3001,UNKNOWN);
        expect(r,3800,"Wait",WAIT);
        check(r.step(43200,tab(43200,146))==WAIT);
        check(r.step(43800,tab(43800,146))==WAIT);
        check(r.step(70799,tab(70799,146))==UPGRADE);r.ack(70799,UNKNOWN);
        check(r.step(70800,tab(70800,146))==DONE);
        check(r.end.contains("升级制造") && r.end.contains("未确认") && r.receipts[0]==0);
        check(r.retryableFailure && (r.retryAt>0)==(mode==Round.Mode.AUTO));
    }
    private static void windows(Round.Mode mode) {
        Round r=fresh(mode);
        expect(r,0,"RRRR",CLAIM);r.ack(1,NOT_SENT);
        expect(r,29000,"RRRR",CLAIM);r.ack(29000,UNKNOWN);
        expect(r,29999,"RRRR",WAIT);
        expect(r,30000,"RRRR",WAIT);
        check(r.states[0].contains("仍待领取") && r.receipts[0]==0);
        expect(r,30010,"RRRR",CLAIM);check(r.station==1);r.ack(30011,SENT);
        r=fresh(mode);
        expect(r,0,"Reward",CLOSE);r.ack(1,UNKNOWN);
        expect(r,999,"Reward",WAIT);expect(r,1000,"Reward",CLOSE);r.ack(1001,SENT);
        expect(r,1100,"RRRR",CLAIM);r.ack(1101,SENT);
        for(int n:r.receipts)check(n==0);
        expect(r,1200,"IIII",WAIT);expect(r,1699,"IIII",WAIT);
        check(r.receipts[0]==0);
        expect(r,1700,"IIII",WAIT);check(r.receipts[0]==1);
        FinishWait wait=new FinishWait();
        for(int[] row:new int[][]{{120000,5000},{30001,5000},{30000,2000},{10001,2000},{10000,1000},{3001,1000},{3000,0}}){
            check(wait.choose(0,new long[]{-1,row[0],-1,-1},0)==FinishWait.WAIT && wait.restMs==row[1]);
        }
        check(wait.choose(119950,new long[]{45000,-1,-1,-1},0)==FinishWait.WAIT && wait.restMs==50);
        check(wait.choose(120000,new long[]{45000,-1,-1,-1},0)==FinishWait.DONE);
    }
    private static void schedule() {
        long base=LocalDateTime.of(2026,12,1,9,0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
        DailyExclusions ext=new DailyExclusions(Collections.singletonList("09:05-09:20"));
        check(new RetryPlan(base,10,false,ext).plan(0,new long[]{600000})==base+1200000);
        check(new RetryPlan(base,10,false,DailyExclusions.OFF).plan(0,new long[]{600000})==base+590000);
        check(new RetryPlan(base,10,true,DailyExclusions.OFF).plan(0,new long[]{600000})==base+610000);
    }
    public static void main(String[] args) {
        ShortWaits.set();
        for(Round.Mode mode : Round.Mode.values()) { windows(mode); network(mode); timers(mode); tabs(mode); staggered(mode); }
        safety(); schedule();
        System.out.println("PASS "+passed+" policy assertions");
    }
}
