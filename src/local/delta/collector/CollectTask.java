package local.delta.collector;

import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.os.SystemClock;
import java.io.IOException;
import java.io.InputStream;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutionException;
import local.delta.bridge.CraftPlan;
import local.delta.bridge.RoundReport;
import local.delta.bridge.ScriptHost;

/** The app's side of a round: screen, touch, saved plans and records. The script decides what to do.
 *  Runs on Main's task thread. Main keeps the selected app, cancellation, alarms and close policy. */
final class CollectTask implements ScriptHost {
    static class RoundFailure extends IOException {RoundFailure(String why){super(why);}}
    static final class FrameChanged extends RoundFailure {
        FrameChanged(){super("点击前画面或连接发生变化，未发送操作");}
    }
    private final Main host;
    private final SharedPreferences prefs;
    private final String entry,pkg;
    private final TaskTrace trace;
    private final HaffBalance.Observer balance;
    private final Round.Mode mode;
    private ResourcePack pack;
    private CraftSettings plans;
    private final BatchIncome[] opening=new BatchIncome[4];
    private Bitmap source,frame;
    private GameArea area;
    private boolean nativeMode,protectedView,seen,faulty;
    private final long[] stamp=new long[2];
    String context="开始识别";
    Bitmap failureFrame;
    int failureEpoch=-1;

    CollectTask(Main host,ResourcePack pack,TaskTrace trace,HaffBalance.Observer observer,Round.Mode mode){
        this.host=host;this.pack=pack;this.trace=trace;this.mode=mode;balance=observer;
        prefs=host.getPreferences(0);entry=host.activeEntry;pkg=host.activePackage;
    }

    RoundReport run(boolean inspectOnly,boolean flowTest)throws Exception{
        long started=now();
        event("round.start screen="+(host.nativeMode()?"native":"virtual")+" mode="+mode+" inspect="+inspectOnly+" flowTest="+flowTest
                +" sort="+sortWarehouse()+" script="+(pack.script==null?"builtin":"update")+" data="+version());
        try{
            RoundReport report=play(inspectOnly,flowTest);
            event("round.end ms="+(now()-started)+" failed="+report.failed+" retryable="+report.retryable+" "+DebugStore.safeRun(report.text).trim());
            if(faulty)retire();
            if(report.failed){
                failureEpoch=Diagnostics.recording();
                if(failureEpoch>=0 && !protectedView)failureFrame=trace.snapshot();
            }
            return report;
        }finally{
            host.paymentPrivacy(false);release();
            host.runOnUiThread(host.desk::refreshStrategy);
        }
    }
    // An updated script that cannot start is replaced at once. One that breaks later ends this round,
    // the next round starts with the built-in script.
    private RoundReport play(boolean inspectOnly,boolean flowTest)throws Exception{
        if(pack.script==null)return new GameScript().run(this,inspectOnly,flowTest);
        try{return ScriptModule.open(pack).run(this,inspectOnly,flowTest);}
        catch(InterruptedException | CancellationException stopped){throw stopped;}
        catch(Exception | LinkageError | StackOverflowError broken){
            check();
            Diagnostics.error("script.update",broken);
            retire();
            if(seen)return new RoundReport("已暂停：更新的脚本运行出错，下一轮改用内置脚本",true,true,"");
            progress("更新的脚本无法启动，本轮改用内置脚本");
            pack=ResourcePack.BUILTIN;
            return new GameScript().run(this,inspectOnly,flowTest);
        }
    }
    private void retire(){
        faulty=false;
        if(pack.script!=null)host.recognition.control(RecognitionResources.Control.RETIRE);
    }

    public String mode(){return mode.name();}
    public String version(){return pack.id();}
    public String gameData(){return pack.directory.get(WarehouseTerms.FILE);}
    public InputStream open(String name)throws IOException{
        InputStream updated=pack.open(name);
        return updated==null?host.getAssets().open(name):updated;
    }
    public Collection<String> recipes(int station)throws Exception{
        Set<String> names=new HashSet<>(RecipeAccess.bundled(host.getAssets()).get(station));
        names.addAll(pack.game.season.recipes.get(station).keySet());
        DebugStore.items(names);
        names.addAll(prefs.getStringSet("marketRecipes:"+station,java.util.Collections.emptySet()));
        names.addAll(ManualRecipes.names(host.getSharedPreferences(ManualRecipes.FILE,0),station));
        return names;
    }
    public boolean sortWarehouse(){return host.devicePrefs().getBoolean(WarehouseSort.KEY,false);}

    public long now(){return SystemClock.elapsedRealtime();}
    public long launchedAt(){return host.maaLaunchTime();}
    public void check()throws InterruptedException{
        host.checkTaskCancellation();
        if(prefs!=host.getPreferences(0) || !entry.equals(host.activeEntry))
            throw new InterruptedException("已切换任务入口，请重新核对游戏画面");
    }
    public void rest(int ms)throws InterruptedException{looked();Thread.sleep(ms);}
    // From a new picture to the script's next request. For the debug log only.
    private long lookSince=-1;
    private void looked(){
        if(lookSince<0)return;
        Diagnostics.looked(stamp[0],now()-lookSince);
        lookSince=-1;
    }
    private void release(){
        if(frame!=source)Diagnostics.release(frame);
        trace.release(source);
        source=frame=null;area=null;
    }
    public Bitmap capture(boolean secret,long deadline,long[] taken)throws Exception{
        looked();release();
        seen=true;
        protectedView=secret;host.paymentPrivacy(secret);
        nativeMode=host.nativeMode();
        long asked=now();
        source=deadline>0?host.balanceFrame(stamp,deadline):host.taskFrame(stamp);
        if(source==null){Diagnostics.noPicture(nativeMode,now()-asked);return null;}
        boolean fresh=Diagnostics.picture(nativeMode,stamp,now()-asked);
        host.waitForGame=false;
        trace.track(nativeMode || secret?null:source,stamp[1],context);
        area=nativeMode?GameArea.nativeCanvas(source):GameArea.measure(source);
        frame=nativeMode?source:area.normalized(source);
        taken[0]=stamp[0];taken[1]=stamp[1];
        if(fresh)lookSince=now();
        return frame;
    }
    public String input(int x,int y,int endY,int duration)throws Exception{
        check();looked();
        long asked=now(),age=asked-stamp[1];
        String result="error";
        try{
            String reply=send(x,y,endY,duration);
            result=reply.isEmpty()?"":age>=Waits.frame?"expired":"changed";
            return reply;
        }finally{Diagnostics.tapped(stamp[0],age,now()-asked,result);}
    }
    private String send(int x,int y,int endY,int duration)throws Exception{
        if(area==null || nativeMode!=host.nativeMode() || now()-stamp[1]>=Waits.frame)
            return "entry_frame_changed_no_input screen";
        int u=nativeMode?x:area.x(x),v=nativeMode?y:area.y(y);
        try{
            if(duration>0)host.taskRecipeScroll(u,v,u,nativeMode?endY:area.y(endY),duration);
            else host.taskTap(u,v);
            return "";
        }catch(FrameChanged changed){
            return "entry_frame_changed_no_input "+changed.getMessage();
        }
    }

    public void progress(String text){host.progress(text);}
    public void context(String text){context=text;trace.update(text);}
    public void event(String text){
        if(!Diagnostics.enabled())return;
        // The script skips a tap itself when the picture became too old or changed.
        if(text.startsWith("maa.skip "))Diagnostics.skipped(text,now()-stamp[1]);
        else Diagnostics.event(text);
    }
    public void error(Throwable failure){
        if(!protectedView)Diagnostics.error("maa.collect",failure);
        // Programming errors, not a wait that ran out or a lost connection.
        faulty=failure instanceof NullPointerException || failure instanceof IndexOutOfBoundsException
                || failure instanceof ClassCastException || failure instanceof ArithmeticException;
    }

    public int level(int station){return StationLevel.current(prefs,station);}
    public void level(int station,int value){StationLevel.choose(prefs,pkg,station,value);}
    public String recipe(int station){return prefs.getString("recipe"+station,"");}
    public void record(int station,String state,String item,long end,boolean started){
        long due=end>0?System.currentTimeMillis()+(end-now()):0;
        SharedPreferences.Editor write=prefs.edit().putString("state"+station,state)
            .putLong("end"+station,due).putString(StationStatus.itemKey(pkg,station),item);
        BatchIncome.record(prefs,write,pkg,station,due,started?opening[station]:null);
        write.apply();
    }
    public void balance(String text,long captured){balance.saveConfirmed(text,captured);}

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
                throw new CancellationException("本轮已取消");
            }catch(ExecutionException | RuntimeException unavailable){
                prices=host.market.peek();
            }
        }
        if(host.market!=null && host.market.usable(prices))prices.value.cacheNames(prefs);
        return CraftTaskHost.bind(host,prices);
    }
    public CraftPlan plan(int station){
        String idle="空闲";
        List<String> order;
        try{order=CraftSettings.choices(prefs,station);}
        catch(org.json.JSONException invalid){throw new IllegalStateException("无法读取制造队列",invalid);}
        boolean selected=false;
        for(String name:order)if(!name.trim().isEmpty() && !Production.NONE.equals(name)
                && !"仅用现有材料".equals(name)){selected=true;break;}
        if(!selected)return new CraftPlan(new String[0],new long[0],idle);
        plans=bind(station,order.contains(Production.TOP));
        CraftPass.Plan plan=plans.planFor(station);
        if(plan.candidates.length==0 && order.size()==1 && !Production.TOP.equals(order.get(0))){
            String name=order.get(0);
            int level=StationLevel.current(prefs,station);
            if(!StationLevel.allowed(prefs,station,level,name))idle=StationLevel.LOCKED;
            else if(RecipeAccess.blocked(prefs,pkg,level,station,name))idle=Summary.RESTRICTED;
            if(!"空闲".equals(idle))progress(Summary.NAMES[station]+" · "+name+" · "+idle);
        }
        return new CraftPlan(plan.candidates,plan.caps,idle);
    }
    public void exclude(int station,String name){
        RecipeAccess.exclude(prefs,pkg,StationLevel.current(prefs,station),station,name);
        host.runOnUiThread(host.desk::refreshStrategy);
    }
    public void started(int station,int candidate,String name,int units){
        opening[station]=BatchIncome.quote(BatchIncome.current(host.market),station,StationLevel.current(prefs,station),name);
        plans.started(station,candidate,name,units);
    }
    public boolean secretReady(){return plans.editor().configured();}
    public int fillSecret()throws Exception{return plans.editor().fill();}
}