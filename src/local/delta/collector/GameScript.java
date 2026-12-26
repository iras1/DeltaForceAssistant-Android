package local.delta.collector;

import android.graphics.Bitmap;
import java.util.concurrent.CancellationException;
import local.delta.bridge.CraftPlan;
import local.delta.bridge.RoundReport;
import local.delta.bridge.Script;
import local.delta.bridge.ScriptHost;

/** The script's side of a round. This class and everything it uses is also compiled as the updatable
 *  module (tools/Build-Script.ps1), so nothing here may refer to Main or another app class. */
public final class GameScript implements Script,MaaCycle.Port,CraftPass.Host {
    private ScriptHost app;
    private SnapshotCommit records;
    private MaaCycle cycle;
    private boolean secret;
    private String idle="空闲",step="开始识别",lastAction="";
    private final long[] stamp=new long[2];

    @Override public RoundReport run(ScriptHost host,boolean inspect,boolean flowTest)throws Exception{
        app=host;
        GameData game=GameData.parse(host.gameData().getBytes("UTF-8"));
        try(MaaReader reader=new MaaReader(RoundTerms.fromList(host.version(),RoundTerms.API,game.terms),host::open)){
            reader.gameData(game);
            reader.recipeDirectory(host::recipes);
            host.check();
            host.progress("识别组件已就绪");
            records=new SnapshotCommit(host);
            cycle=new MaaCycle(this,reader,records.levels(),Round.Mode.valueOf(host.mode()),null);
            return play(inspect || flowTest,flowTest);
        }
    }
    private RoundReport play(boolean readOnly,boolean flowTest)throws Exception{
        try{
            progress("正在检测游戏画面");
            boolean done=readOnly?cycle.inspect(flowTest):cycle.collect(this,app.sortWarehouse());
            check();
            if(!done)return fail(cycle.end,!readOnly && cycle.retryable);
            if(readOnly)return new RoundReport(cycle.end,false,false,"");
            return new RoundReport(MaaReport.rows(cycle.round),false,false,withSortWarning(MaaReport.notice(cycle.round)));
        }catch(InterruptedException cancelled){throw cancelled;}
        catch(Exception failure){
            check();
            app.error(failure);
            String text=secret?"支付验证阶段异常，请核对本次结果":failure.getMessage();
            return fail(text==null?failure.getClass().getSimpleName():text,
                    !readOnly && !secret && !(failure instanceof CancellationException));
        }
    }
    private RoundReport fail(String reason,boolean retryable){
        return new RoundReport(withSortWarning(MaaReport.failure(reason,cycle.round)),true,retryable,"");
    }
    private String withSortWarning(String text){
        if(cycle.sortWarning.isEmpty())return text;
        return text.isEmpty()?cycle.sortWarning:text+"\n"+cycle.sortWarning;
    }

    private String context(){return step+(lastAction.isEmpty()?"":" · "+lastAction);}
    public long now(){return app.now();}
    public long launchedAt(){return app.launchedAt();}
    public void check()throws Exception{app.check();}
    public void rest(int ms)throws Exception{app.rest(ms);}
    public void progress(String message){
        // A skipped decision is traced at the source. Actual dispatch failures use action().
        if(message.endsWith(" NOT_SENT") || message.endsWith(" · 未发送"))return;
        step=MaaReport.log(message);app.context(context());app.progress(step);
    }
    public MaaCycle.Screen capture(boolean protect,long deadline)throws Exception{
        secret=protect;
        Bitmap image=app.capture(protect,deadline,stamp);
        return image==null?null:new MaaCycle.Screen(image,stamp[0],stamp[1]);
    }
    public String input(int x,int y,int endY,int duration)throws Exception{return app.input(x,y,endY,duration);}
    public void skipped(String phase,long frame,String reason){app.event("maa.skip frame="+frame+" "+phase+" "+reason);}
    public void action(String phase,long id,int x,int y,Pending.Send sent){
        int separator=phase.indexOf(" · ");
        String key=separator<0?phase:phase.substring(separator+3);
        String label=phase.startsWith("进入 · ") || phase.startsWith("查余额 · ")?EntryFlow.label(key):MaaReport.action(key);
        lastAction=label+" · "+(sent==Pending.Send.SENT?"已发送":sent==Pending.Send.NOT_SENT?"未取得操作位置，未发送":"结果待核对");
        app.context(context());
        app.event("maa.action frame="+id+" "+lastAction);
        if(sent!=Pending.Send.SENT || phase.startsWith("整理 · "))app.progress(lastAction);
    }

    public void observed(OverviewSync cards)throws Exception{
        checkpoint(cards,null);
        for(int i=0;i<4;i++){
            OverviewSync.Slot s=cards.slots[i];
            if(s.captured<0)continue;
            progress(Summary.NAMES[i]+" · Lv."+s.level+" · "+s.status()+(s.item.isEmpty()?"":" · "+s.item));
        }
    }
    public void checkpoint(OverviewSync cards,Round round)throws Exception{check();records.save(cards,round);}
    public void balance(String text,long captured)throws Exception{check();app.balance(text,captured);}

    public CraftPass.Plan planFor(int station){
        CraftPlan plan=app.plan(station);
        idle=plan.idle;
        return new CraftPass.Plan(plan.recipes,plan.limits);
    }
    public String idleState(){return idle;}
    public void exclude(int station,String name){app.exclude(station,name);}
    public void started(int station,int candidate,String name,int units){
        records.started(station,name,cycle.round.receipts[station]);
        app.started(station,candidate,name,units);
    }
    public PaymentCheck.Editor editor(){
        return new PaymentCheck.Editor(){
            public boolean configured(){return app.secretReady();}
            public int fill()throws Exception{return app.fillSecret();}
        };
    }
}
