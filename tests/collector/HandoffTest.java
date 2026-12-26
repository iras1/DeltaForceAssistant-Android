package local.delta.collector;

import static local.delta.collector.Round.Action.*;
import static local.delta.collector.Pending.Send.*;

/** The legacy caller never follows a craft handoff. Production callers take one station at a time. */
public final class HandoffTest {
    private static int checks;
    private static void check(boolean ok){
        if(!ok)throw new AssertionError("handoff check "+(checks+1));
        checks++;
    }
    private final int width;
    private final Round.Mode mode;
    private HandoffTest(int w,Round.Mode mode){width=w;this.mode=mode;}
    private Round.Frame frame(long t,String s){
        boolean cards=s.matches("[ITCRL?]{4}");
        return new Round.Frame(t,t,cards?"Overview":s,cards?s:"----",
                new long[]{-1,-1,-1,-1},width,width==1280?0:58,0);
    }
    private void expect(Round r,long t,String s,Round.Action action){
        check(r.step(t,frame(t,s))==action);
    }
    private void run(){
        Round r=new Round(mode,15,null);
        expect(r,0,"IIII",DONE);check(r.idleStation()==null);
        r=new Round(mode,15,null,1);
        expect(r,0,"IRII",WAIT);
        Round.Idle offer=r.idleStation();
        check(offer!=null && offer.index==0 && offer.frame.width==width);
        expect(r,500,"IRII",WAIT);
        check(r.idleStation()==offer);
        r.resume(offer,600,"已开始制造",600000);
        check(r.ends[0]==600000 && r.receipts[0]==0);
        try{r.resume(offer,610,"已开始制造",611000);throw new AssertionError();}
        catch(IllegalStateException expected){check(r.ends[0]==600000);}
        check(r.step(700,frame(590,"IRII"))==WAIT && r.station==-1);
        // The overview that confirmed the started station also decides the other cards.
        r.sameFrame(frame(1300,"TRII"));
        expect(r,1300,"TRII",CLAIM);
        check(r.station==1);
        r.ack(1301,SENT);
        expect(r,1500,"Full",WAIT);
        check(r.idleStation()==null && r.states[1].contains(Summary.FULL));
        expect(r,2000,"TRII",DONE);
        check(r.idleStation()==null);

        for(boolean reward:new boolean[]{true,false}){
            r=new Round(mode,15,null,3);
            expect(r,500,"RRII",CLAIM);
            r.ack(501,SENT);
            if(reward){
                expect(r,800,"Reward",CLOSE);r.ack(801,SENT);
            }else{
                expect(r,800,"IRII",WAIT);expect(r,1300,"IRII",WAIT);
                check(r.idleStation()==null && r.receipts[0]==1);
                expect(r,2299,"IRII",WAIT);
                check(r.idleStation()!=null);
            }
            expect(r,2300,"IRII",WAIT);
            offer=r.idleStation();
            check(offer!=null && offer.index==0 && r.receipts[0]==1);
            // A late reward changes the second image. Return the station without a tap.
            r.resume(offer,2400,null,0);
            expect(r,2500,"Reward",CLOSE);
            check(r.receipts[0]==1);r.ack(2501,SENT);
            expect(r,2900,"IRII",WAIT);
            check(r.idleStation()!=null && offer!=r.idleStation());
            r.resume(r.idleStation(),3200,"已开始制造，时间待复查",0);
            check(r.states[0].contains("已领取") && r.states[0].contains("时间待复查"));
            expect(r,4500,"IRII",CLAIM);
            check(r.station==1 && r.receipts[0]==1);
        }
        for(String s:new String[]{"TIII","LIII","CIII","?III","RIII","Wait","Unknown"}){
            r=new Round(mode,15,null,15);
            expect(r,0,s,s.equals("RIII")?CLAIM:WAIT);
            // The first station is skipped on the same frame, never offered.
            if("TIII".equals(s) || "LIII".equals(s) || "CIII".equals(s))check(r.idleStation().index==1);
            else check(r.idleStation()==null);
        }
        r=new Round(mode,2,null,15);
        expect(r,0,"IIII",WAIT);check(r.idleStation().index==1);
        offer=r.idleStation();
        check(r.cancel(5)==DONE && r.idleStation()==null);
        try{r.resume(offer,6,"已开始制造",1000);throw new AssertionError();}
        catch(IllegalStateException expected){check(r.ends[1]==0);}
    }
    public static void main(String[] args){
        ShortWaits.set();
        for(Round.Mode mode:Round.Mode.values())for(int width:new int[]{1280,1565})
            new HandoffTest(width,mode).run();
        System.out.println("PASS "+checks+" handoff assertions");
    }
}
