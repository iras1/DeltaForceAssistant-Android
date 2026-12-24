package local.delta.collector;

import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.os.SystemClock;
import java.io.IOException;
import java.util.concurrent.ExecutionException;

/** Runs on Main's task thread. Main keeps the selected app, cancellation, alarms and close policy. */
final class CollectTask implements MaaCycle.Port,CraftPass.Host {
    static class RoundFailure extends IOException {RoundFailure(String why){super(why);}}
    static final class FrameChanged extends RoundFailure {
        FrameChanged(){super("点击前画面或连接发生变化，未发送操作");}
    }
    private final Main host;
    private final SharedPreferences prefs;
    private final String entry,pkg;
    private final TaskTrace trace;
    private final HaffBalance.Observer balance;
    private final SnapshotCommit records;
    private final MaaCycle cycle;
    private final Round.Mode mode;
    private CraftSettings plans;
    private String idle="空闲";
    private Bitmap source,frame;
    private GameArea area;
    private boolean nativeMode,protectedView;
    private final long[] stamp=new long[2];
    private String step="开始识别",lastAction="";
    Bitmap failureFrame;
    int failureEpoch=-1;
    boolean retryableRound;
    String notice="";

    CollectTask(Main host,MaaReader engine,TaskTrace trace,HaffBalance.Observer observer,Round.Mode mode){
        this.host=host;this.trace=trace;this.mode=mode;balance=observer;
        prefs=host.getPreferences(0);entry=host.activeEntry;pkg=host.activePackage;
        records=new SnapshotCommit(prefs,pkg);
        cycle=new MaaCycle(this,engine,records.levels(),mode,null);
    }
    String context(){return step+(lastAction.isEmpty()?"":" · "+lastAction);}
    public long now(){return SystemClock.elapsedRealtime();}
    public long launchedAt(){return host.maaLaunchTime();}
    public void check()throws InterruptedException{
        host.checkTaskCancellation();
        if(prefs!=host.getPreferences(0) || !entry.equals(host.activeEntry))
            throw new InterruptedException("已切换任务入口，请重新核对游戏画面");
    }
    public void rest()throws InterruptedException{Thread.sleep(160);}
    public void progress(String message){
        // A skipped decision is traced at the source. Actual dispatch failures use action().
        if(message.endsWith(" NOT_SENT") || message.endsWith(" · 未发送"))return;
        step=MaaReport.log(message);trace.update(context());host.progress(step);
    }
    private void release(){
        if(frame!=source)Diagnostics.release(frame);
        trace.release(source);
        source=frame=null;area=null;
    }
    public MaaCycle.Screen capture(boolean protect,long deadline)throws Exception{
        release();
        protectedView=protect;host.paymentPrivacy(protect);
        nativeMode=host.nativeMode();
        source=deadline>0?host.balanceFrame(stamp,deadline):host.taskFrame(stamp);
        if(source==null)return null;
        host.waitForGame=false;
        trace.track(nativeMode || protect?null:source,stamp[1],context());
        area=nativeMode?GameArea.nativeCanvas(source):GameArea.measure(source);
        frame=nativeMode?source:area.normalized(source);
        return new MaaCycle.Screen(frame,stamp[0],stamp[1]);
    }
    public String input(int x,int y,int endY,int duration)throws Exception{
        return input(x,y,endY,duration,false);
    }
    public String doubleTap(int x,int y)throws Exception{
        return input(x,y,y,0,true);
    }
    private String input(int x,int y,int endY,int duration,boolean twice)throws Exception{
        check();
        if(area==null || nativeMode!=host.nativeMode() || now()-stamp[1]>=4500)
            return "entry_frame_changed_no_input screen";
        int u=nativeMode?x:area.x(x),v=nativeMode?y:area.y(y);
        try{
            if(twice)host.taskWarehouseDoubleTap(u,v);
            else if(duration>0)host.taskRecipeScroll(u,v,u,nativeMode?endY:area.y(endY),duration);
            else host.taskTap(u,v);
            return "";
        }catch(FrameChanged changed){
            return "entry_frame_changed_no_input "+changed.getMessage();
        }
    }
    public void skipped(String phase,long frame,String reason){
        if(Diagnostics.enabled())Diagnostics.event("maa.skip frame="+frame+" "+phase+" "+reason);
    }
    public void action(String phase,long id,int x,int y,Pending.Send sent){
        int separator=phase.indexOf(" · ");
        String key=separator<0?phase:phase.substring(separator+3);
        String label=phase.startsWith("进入 · ") || phase.startsWith("查余额 · ")?EntryFlow.label(key):MaaReport.action(key);
        lastAction=label+" · "+(sent==Pending.Send.SENT?"已发送":sent==Pending.Send.NOT_SENT?"未取得操作位置，未发送":"结果待核对");
        trace.update(context());
        if(Diagnostics.enabled())Diagnostics.event("maa.action frame="+id+" "+lastAction);
        if(sent!=Pending.Send.SENT || phase.startsWith("整理 · "))host.progress(lastAction);
    }
    public void observed(OverviewSync cards)throws Exception{
        checkpoint(cards,null);
        for(int i=0;i<4;i++){
            OverviewSync.Slot s=cards.slots[i];
            if(s.captured<0)continue;
            progress(Summary.NAMES[i]+" · Lv."+s.level+" · "+s.status()+(s.item.isEmpty()?"":" · "+s.item));
        }
    }
    public void checkpoint(OverviewSync cards,Round round)throws Exception{
        check();records.save(cards,round,now(),System.currentTimeMillis());
    }
    public void balance(String text,long captured)throws Exception{
        check();balance.saveConfirmed(text,captured);
    }
    // Resolve the existing market cache only when an idle station needs a plan.
    private CraftSettings bind(int station,boolean ranked){
        MarketGate.Snapshot<ProfitPlan> prices=host.market==null?null:host.market.peek();
        if(host.market!=null && !host.market.usable(prices)){
            boolean demand=ranked || StationLevel.current(prefs,station)<3 &&
                !prefs.contains(StationLevel.tier(station,1));
            try{
                if(demand)prices=host.market.request(MarketGate.Trigger.DEMAND).get();
                else host.market.request(MarketGate.Trigger.DEMAND);
            }catch(InterruptedException stop){
                Thread.currentThread().interrupt();
                throw new java.util.concurrent.CancellationException("本轮已取消");
            }catch(ExecutionException | RuntimeException unavailable){
                prices=host.market.peek();
            }
        }
        if(host.market!=null && host.market.usable(prices))prices.value.cacheNames(prefs);
        return CraftTaskHost.bind(host,prices);
    }
    public CraftPass.Plan planFor(int station){
        idle="空闲";
        java.util.List<String> order;
        try{order=CraftSettings.choices(prefs,station);}
        catch(org.json.JSONException invalid){throw new IllegalStateException("无法读取制造队列",invalid);}
        boolean selected=false;
        for(String name:order)if(!name.trim().isEmpty() && !Production.NONE.equals(name)
                && !"仅用现有材料".equals(name)){selected=true;break;}
        if(!selected)return null;
        plans=bind(station,order.contains(Production.TOP));
        CraftPass.Plan plan=plans.planFor(station);
        if(plan.candidates.length==0 && order.size()==1 && !Production.TOP.equals(order.get(0))){
            String name=order.get(0);
            int level=StationLevel.current(prefs,station);
            if(!StationLevel.allowed(prefs,station,level,name))idle=StationLevel.LOCKED;
            else if(RecipeAccess.blocked(prefs,pkg,level,station,name))idle=Summary.RESTRICTED;
            if(!"空闲".equals(idle))progress(Summary.NAMES[station]+" · "+name+" · "+idle);
        }
        return plan;
    }
    public String idleState(){return idle;}
    public PaymentCheck.Editor editor(){return plans.editor();}
    public boolean quoteValid(int index){return plans.quoteValid(index);}
    public void exclude(int station,String name){
        RecipeAccess.exclude(prefs,pkg,StationLevel.current(prefs,station),station,name);
        host.runOnUiThread(host.desk::refreshStrategy);
    }
    public void started(int station,int candidate,String name,int units){
        BatchIncome opening=BatchIncome.quote(BatchIncome.current(host.market),station,StationLevel.current(prefs,station),name);
        records.started(station,name,cycle.round.receipts[station],opening);
        plans.started(station,candidate,name,units);
    }
    private String fail(String reason,boolean canRetry){
        retryableRound=canRetry && mode==Round.Mode.AUTO;
        failureEpoch=Diagnostics.recording();
        if(failureEpoch>=0 && !protectedView)failureFrame=trace.snapshot();
        return withSortWarning(MaaReport.failure(reason,cycle.round));
    }
    private String withSortWarning(String text){
        if(cycle.sortWarning.isEmpty())return text;
        return text.isEmpty()?cycle.sortWarning:text+"\n"+cycle.sortWarning;
    }
    String run(boolean inspectOnly,boolean flowTest)throws Exception{
        boolean readOnly=inspectOnly || flowTest;
        try{
            progress("正在检测游戏画面");
            boolean done=readOnly?cycle.inspect(flowTest):
                cycle.collect(this,host.devicePrefs().getBoolean(WarehouseSort.KEY,false));
            check();
            if(!done)return fail(cycle.end,!readOnly && cycle.retryable);
            if(readOnly)return cycle.end;
            notice=withSortWarning(MaaReport.notice(cycle.round));
            return MaaReport.rows(cycle.round);
        }catch(InterruptedException cancelled){throw cancelled;}
        catch(Exception failure){
            check();
            if(!protectedView)Diagnostics.error("maa.collect",failure);
            String text=protectedView?"支付验证阶段异常，请核对本次结果":failure.getMessage();
            return fail(text==null?failure.getClass().getSimpleName():text,!readOnly && failure instanceof RoundFailure);
        }finally{
            host.paymentPrivacy(false);release();
            host.runOnUiThread(host.desk::refreshStrategy);
        }
    }
}
