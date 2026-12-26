package local.delta.collector;

import static local.delta.collector.Pending.Send.*;
import static local.delta.collector.StartCheck.Move.*;
import static local.delta.collector.StartCheck.Button;

/** Times here are monotonic milliseconds, never inferred from the device wall clock. */
public final class CraftTest {
    private static int checks;
    private static void ok(boolean pass){
        if(!pass)throw new AssertionError("craft check "+(checks+1));
        checks++;
    }
    private static StartCheck first(Pending.Send result){
        StartCheck state=new StartCheck();
        ok(state.detail(0,0,Button.START,false)==WAIT);
        ok(state.detail(10,5,Button.START,true)==START);
        ok(state.maySend(50) && state.radius()==0);
        state.ack(100,result);
        return state;
    }
    private static void starts(int width){
        StartCheck state=first(SENT);
        ok(state.detail(500,450,Button.STOP,true)==BACK && state.started());
        ok(state.detail(900,830,Button.STOP,true)==BACK && state.started());
        ok(state.overview(1500,1400,'C',-1)==WAIT);
        ok(state.overview(6499,6400,'I',-1)==WAIT);
        ok(state.overview(6500,6499,'?',-1)==FINISH);
        ok(state.started() && state.endAt==0 && state.outcome().contains("时间待复查"));
        state=first(SENT);
        ok(state.detail(150,143,Button.REMAINING,true)==BACK && !state.started());
        ok(state.detail(5100,5090,Button.START,true)==BACK && !state.maySend(5150));
        ok(state.overview(5200,5180,'T',10000)==FINISH && state.started() && state.endAt==15180);
        ok(state.overview(5999,5900,'T',10000)==FINISH && state.endAt==15180);
        state=first(NOT_SENT);
        ok(!state.sent() && state.detail(500,480,Button.STOP,true)==BACK && !state.started());
        ok(state.overview(2200,2190,'T',5000)==FINISH && !state.started());
        state=first(UNKNOWN);
        ok(state.detail(1100,1090,Button.START,true)==START && state.maySend(1110));state.ack(1111,SENT);
        ok(state.overview(6000,5900,'T',1000)==FINISH && state.started());
        state=first(SENT);
        ok(state.detail(200,195,Button.START,true)==WAIT);
        ok(state.detail(1099,1090,Button.START,true)==WAIT);
        ok(state.detail(4100,4080,Button.START,false)==WAIT);
        ok(state.detail(4500,4450,Button.START,true)==START);state.ack(4501,NOT_SENT);
        ok(state.detail(5000,4950,Button.START,true)==START && state.radius()==6);
        ok(state.maySend(5100));state.ack(5110,NOT_SENT);
        ok(state.detail(5300,5240,Button.START,true)==START);state.ack(5301,NOT_SENT);
        ok(state.detail(5900,5870,Button.START,true)==START && state.radius()==6);
        state.ack(6000,SENT);
        ok(state.detail(6200,6195,Button.START,true)==WAIT);
        ok(state.detail(10000,9999,Button.START,true)==START && state.radius()==6);
        state.ack(10010,SENT);
        ok(state.detail(29000,28980,Button.START,true)==START);state.ack(29001,SENT);
        ok(state.detail(30009,29990,Button.START,true)==START && !state.maySend(30010));
        state.ack(30012,NOT_SENT);
        ok(state.detail(30015,30014,Button.START,true)==BACK);
        ok(state.overview(31100,31050,'I',-1)==FINISH && !state.started() && state.outcome().equals("未开工"));
        for(int i=0;i<11;i++){
            int center=width-165-(width==1565?58:0);
            RetryAim.Band band=RetryAim.band(center,i==0?0:6,width);
            ok(i==0?band.left==center && band.width==1:
                band.width==6 && (band.left==center-6 || band.left==center+1));
        }
    }
    private static void point(int width){
        Round round=new Round(Round.Mode.ONCE,1,null);
        long[] times={-1,-1,-1,-1};
        int dx=width==1280?0:58;
        for(int t:new int[]{0,550,1600,4570}){
            Round.Frame frame=new Round.Frame(t,t,"Overview","RIII",times,width,dx,0);
            Round.Action action=round.step(t,frame);
            if(t!=550){
                ok(action==Round.Action.CLAIM && round.x==269+dx && round.radius==(t==0?0:8));
                ok(round.relocate(t+10,new Round.Frame(t+10,t+10,"Overview","RIII",times,width,dx+5,2)));
                ok(round.x==269+dx+5 && round.y==262);
                round.ack(t+12,SENT);
            }else ok(action==Round.Action.WAIT);
        }
        for(int i=0;i<3;i++){
            long t=6000+i*1200;
            ok(round.step(t,new Round.Frame(t,t,"Reward","----",times,width,0,0))==Round.Action.CLOSE);
            ok(round.x==width/2 && round.radius==(i==0?0:8) && round.receipts[0]==1);
            round.ack(t+10,SENT);
        }
    }
    public static void main(String[]args){
        ShortWaits.set();
        for(int width:new int[]{1280,1565,1920}){
            starts(width);point(width);
        }
        System.out.println("PASS "+checks+" production and repeat-point assertions");
    }
}
