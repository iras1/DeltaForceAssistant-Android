package local.delta.collector;

import static local.delta.collector.Pending.Send.*;

/** Shipped limits: slow phones, one failed station, a lost page and repeated taps. */
public final class FlowWaitTest {
    private static int n;
    private static void ok(boolean v){if(!v)throw new AssertionError("flow wait "+(n+1));n++;}
    private static Round.Frame frame(long t,String s){
        boolean cards=s.matches("[RTLIC?]{4}");
        long[] left={-1,-1,-1,-1};
        for(int i=0;cards && i<4;i++)if(s.charAt(i)=='T')left[i]=7200000;
        return new Round.Frame(t,t,cards?"Overview":s,cards?s:"----",left,1280,0,0);
    }
    private static Round.Action at(Round r,long t,String s){return r.step(t,frame(t,s));}
    private static CraftPass.Host host(){
        return new CraftPass.Host(){
            public CraftPass.Plan planFor(int station){return new CraftPass.Plan(new String[]{"甲"},100);}
            public void started(int station,int candidate,String name,int units){}
        };
    }
    private static CraftView view(long t,String s){
        return new CraftView(new EntryMap.View(frame(t,s),s.length()==4?"Overview":s,-1,-1));
    }
    private static void rewardAfterIdle(){
        // The card can stay idle for a while before the popup on a slow phone.
        Round r=new Round(Round.Mode.AUTO,15,null,15);
        ok(at(r,0,"RIII")==Round.Action.CLAIM);r.ack(1,SENT);
        ok(at(r,300,"IIII")==Round.Action.WAIT && r.idleStation()==null && r.receipts[0]==0);
        ok(at(r,1200,"IIII")==Round.Action.WAIT && r.idleStation()==null && r.receipts[0]==0);
        ok(at(r,1250,"Reward")==Round.Action.CLOSE && r.receipts[0]==1);r.ack(1251,SENT);
        ok(at(r,3000,"IIII")==Round.Action.WAIT && r.idleStation()!=null && r.receipts[0]==1);
        r=new Round(Round.Mode.AUTO,15,null,15);
        ok(at(r,0,"RIII")==Round.Action.CLAIM);r.ack(1,SENT);
        ok(at(r,300,"IIII")==Round.Action.WAIT && r.receipts[0]==0);
        ok(at(r,1300,"IIII")==Round.Action.WAIT && r.receipts[0]==1);
        // Still claimable after a tap: keep tapping, up to the claim limit.
        r=new Round(Round.Mode.AUTO,15,null);
        ok(at(r,0,"RIII")==Round.Action.CLAIM);r.ack(1,SENT);
        for(int t=1001;t<29000;t+=1000){ok(at(r,t,"RIII")==Round.Action.CLAIM);r.ack(t,SENT);}
    }
    private static void oneStation(boolean recovers){
        Round r=new Round(Round.Mode.AUTO,15,null,15);
        CraftPass pass=new CraftPass(r,host());
        ok(at(r,0,"IRTT")==Round.Action.WAIT && pass.take(1));
        long t=100;
        ok(pass.step(t,view(t,"Unknown"))==CraftFlow.Move.WAIT && !r.lost(t));
        t+=39000;ok(pass.step(t,view(t,"Unknown"))==CraftFlow.Move.WAIT);
        t+=1000;ok(pass.step(t,view(t,"Unknown"))==CraftFlow.Move.INTERRUPTED);
        ok(r.end.isEmpty() && !pass.active() && r.lost(t) && !r.lost(t));
        t+=2000;r.returned(t);
        if(recovers){
            // The game had already started it. The card decides, not the lost step.
            ok(at(r,t+=100,"TRTT")==Round.Action.CLAIM && r.states[0].startsWith("制造中，剩余"));
        }else{
            ok(at(r,t+=100,"IRTT")==Round.Action.WAIT && pass.take(t));
            ok(pass.step(t+=100,view(t,"Unknown"))==CraftFlow.Move.WAIT);
            ok(pass.step(t+=40000,view(t,"Unknown"))==CraftFlow.Move.INTERRUPTED);
            ok(r.end.isEmpty() && r.lost(t));r.returned(t+=1000);
            ok(r.states[0].startsWith("制造中断"));
            ok(at(r,t+=100,"IRTT")==Round.Action.CLAIM);
        }
        ok(r.station==1);r.ack(t+=1,SENT);
        ok(at(r,t+=300,"Reward")==Round.Action.CLOSE && r.receipts[1]==1);
    }
    private static void lostPage(){
        Round r=new Round(Round.Mode.AUTO,15,null);
        ok(at(r,0,"RIII")==Round.Action.CLAIM);r.ack(1,SENT);
        long t=1000;
        for(int i=0;i<3;i++){
            ok(at(r,t,"Unknown")==Round.Action.WAIT && !r.lost(t));
            ok(at(r,t+=4000,"Unknown")==Round.Action.WAIT && !r.lost(t));
            ok(at(r,t+=1000,"Unknown")==Round.Action.WAIT && r.lost(t));
            r.returned(t+=20000);
            // Navigation does not use up the claim's own limit.
            ok(at(r,t+=100,"RIII")==Round.Action.CLAIM && r.station==0);r.ack(t+=1,SENT);
            t+=100;
        }
        ok(at(r,t,"Unknown")==Round.Action.WAIT);
        ok(at(r,t+=20000,"Unknown")==Round.Action.WAIT && !r.lost(t));
        ok(at(r,t+=20000,"Unknown")==Round.Action.DONE && r.retryableFailure);
        // Warehouse and error notices are not a lost page.
        r=new Round(Round.Mode.AUTO,15,null);
        ok(at(r,0,"Error")==Round.Action.WAIT && at(r,20000,"Error")==Round.Action.WAIT && !r.lost(20000));
        r=new Round(Round.Mode.AUTO,15,null);
        ok(at(r,0,"Unknown")==Round.Action.WAIT && at(r,6000,"Unknown")==Round.Action.WAIT && r.lost(6000));
        r.abandon(70000,"未识别画面超时",true);
        ok(r.retryableFailure && at(r,70001,"RIII")==Round.Action.DONE);
    }
    private static void refillFull(boolean claimed){
        Round r=new Round(Round.Mode.AUTO,15,null,15);
        long t=0;
        if(claimed){
            ok(at(r,t,"RRTT")==Round.Action.CLAIM);r.ack(t+=1,SENT);
            ok(at(r,t+=300,"Reward")==Round.Action.CLOSE);r.ack(t+=1,SENT);
            t+=300;
        }
        ok(at(r,t,"IRTT")==Round.Action.WAIT && r.idleStation()!=null);
        r.skip(r.idleStation(),t+=100,Summary.REFILL_FULL,false);
        ok(r.end.isEmpty() && r.lost(t) && !r.retryableFailure);
        r.returned(t+=2000);
        String expected=(claimed?"已领取，":"")+Summary.REFILL_FULL;
        ok(expected.equals(r.states[0]));
        // Not opened twice. The other stations are still claimed and checked.
        ok(at(r,t+=100,"IRTT")==Round.Action.CLAIM && r.station==1);r.ack(t+=1,SENT);
        ok(at(r,t+=300,"Reward")==Round.Action.CLOSE && r.receipts[1]==1);r.ack(t+=1,SENT);
        for(int i=0;i<20 && r.end.isEmpty();i++){
            at(r,t+=200,"IITT");
            if(r.idleStation()!=null)r.resume(r.idleStation(),t,"空闲",0);
        }
        ok("完成".equals(r.end) && expected.equals(r.states[0]) && !r.retryableFailure);
        ok(r.notices.size()==1 && r.notices.get(0).startsWith("仓库空间不足") &&
            r.notices.get(0).contains("技术中心　"+expected) && !r.notices.get(0).contains("工作台"));
    }
    private static void network(){
        LinkGate g=new LinkGate();
        ok(g.step(0,"Exception")==LinkGate.Decision.OK);
        ok(g.step(1000,"Exception")==LinkGate.Decision.PAUSE);
        ok(g.step(2000,"Exception")==LinkGate.Decision.OK);
        ok(g.step(9000,"Unknown")==LinkGate.Decision.PAUSE);
        ok(g.step(20000,"Overview")==LinkGate.Decision.PAUSE);
        ok(g.step(20500,"Overview")==LinkGate.Decision.RESUME);
        ok(g.step(30000,"Exception")==LinkGate.Decision.OK);
        ok(g.step(120000,"Exception")==LinkGate.Decision.EXPIRED);
    }
    public static void main(String[] args){
        rewardAfterIdle();oneStation(true);oneStation(false);lostPage();refillFull(false);refillFull(true);network();
        System.out.println("PASS "+n+" slow phone and local recovery assertions");
    }
}