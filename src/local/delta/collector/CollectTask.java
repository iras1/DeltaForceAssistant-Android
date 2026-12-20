package local.delta.collector;

import local.delta.collector.FlowRecovery.*;
import local.delta.collector.HudFrame.Command;
import local.delta.collector.RecipeNames.Match;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.os.SystemClock;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;

final class CollectTask {
    private final Main host;
    private final LineReader ocr;
    private final HaffBalance.Observer balance;
    private final SharedPreferences prefs;
    private final TaskTrace trace;
    private HudFrame map;
    private GameArea area;
    private Bitmap frame,source;
    Bitmap failureFrame;
    int failureEpoch=-1;
    private final StationBudget budget;
    private MarketGate.Snapshot<ProfitPlan> prices;
    private BatchIncome startedIncome;
    private boolean requestedIncome;
    private boolean triedLevelCache;
    private final EventNotice events;
    CollectTask(Main host,LineReader ocr,TaskTrace trace) throws IOException {
        this(host,ocr,trace,new HaffBalance.Observer(host.getPreferences(0),host.activeEntry));
    }
    CollectTask(Main host,LineReader ocr,TaskTrace trace,HaffBalance.Observer balance) throws IOException {
        this.trace=trace;
        this.host=host;this.ocr=ocr;this.prefs=host.getPreferences(0);
        this.balance=balance;
        budget=new StationBudget(prefs);
        events=new EventNotice(host.getAssets());
    }

    private void rememberItem(int dept,String name)throws InterruptedException{
        host.checkTaskCancellation();
        SharedPreferences.Editor edit=prefs.edit().putString(StationStatus.itemKey(host.activePackage,dept),name);
        if(name.isEmpty())BatchIncome.clear(edit,host.activePackage,dept);
        edit.apply();
    }
    private String overviewItem(int dx,int dy,boolean completed)throws Exception{
        // The completed badge overlaps the upper-right corner of the product card.
        String name=map.card("card.product",160+dx,205+dy,completed?207:228,24).trim();
        return name.isEmpty()?"名称待识别":name;
    }


    private boolean readOnly,launching,entering;
    private int currentDept=-1;
    private final long[] stamp=new long[2];
    private FlowRecovery.Guard guard=new FlowRecovery.Guard();
    private String stationProgress;
    private String expected="游戏入口",confirmed="尚未确认",observed="尚未识别";
    private long lastAction;
    private String lastOperation="无";
    // Inset from the detected action's left border, in design coordinates.
    private static final int ACTION_LEFT_INSIDE=966+38;
    private static final long PAGE_MS=15_000, TRANSACTION_MS=30_000, PAYMENT_MS=60_000;
    private static final java.util.regex.Pattern CLOCK=java.util.regex.Pattern.compile(
            "(\\d{1,3})[:：]([0-5]\\d)[:：]([0-5]\\d)");
    private interface FrameCondition {
        boolean matches() throws Exception;
    }
    String context(){
        return "制造站="+(currentDept<0?"未进入":Main.DEPT[currentDept])+"\n预期步骤="+expected
                +"\n最近确认="+confirmed+"\n当前识别="+observed+"\n待确认操作="+guard.pending
                +"\n上次操作="+lastOperation+" 操作距今ms="+(lastAction==0?-1: SystemClock.elapsedRealtime()-lastAction)
                +"\n帧序号="+stamp[0]+" 帧龄ms="+(stamp[1]==0?-1:SystemClock.elapsedRealtime()-stamp[1])
                +"\n定位="+(map==null?"暂无画面":map.describe()+" area="+area.describe());
    }
    private void checkpoint(){
        if(Diagnostics.enabled())trace.update(context());
    }
    private int middle(){return (frame.getWidth()-1279)/2;}
    private int anchoredX(int base,int shift,boolean fromRight)throws IOException{
        if(shift<0)throw new IOException("未确认安全边距，已取消点击");
        return base+(fromRight?frame.getWidth()-1280-shift:shift);
    }
    private void anchoredTap(int base,int y,int shift,boolean fromRight)throws Exception{
        tap(anchoredX(base,shift,fromRight),y);
    }
    // Thrown only when the service has verified that no input was injected.
    static final class FrameChanged extends IOException {
        FrameChanged(){super("点击前画面或连接发生变化，未发送操作");}
    }
    private void tap(int x,int y)throws Exception{
        if(x<0 || y<0 || x>=frame.getWidth() || y>=720)throw new IOException("未确认目标位置，已取消点击");
        if(!host.nativeMode())x=area.x(x);
        y=area.y(y);
        lastOperation="点击 "+x+","+y;
        lastAction=SystemClock.elapsedRealtime();
        checkpoint();
        host.taskTap(x,y);
    }
    private void swipe(int from,int to,int ms)throws Exception{
        lastOperation="滑动 y="+from+" → "+to;
        lastAction=SystemClock.elapsedRealtime();
        int inset=map.listInset();
        if(inset<0)throw new IOException("未确认配方栏位置，已取消滑动");
        int x=(from==165?200:190)+inset;
        if(!host.nativeMode())x=area.x(x);
        checkpoint();
        host.taskRecipeScroll(x,area.y(from),x,area.y(to),ms);
    }
    private void send(Send action,int x,int y)throws Exception{
        if(!guard.begin(action,readOnly))throw new IOException("操作重复或结果尚未确认，已停止本轮");
        if(Diagnostics.enabled())Diagnostics.event("transaction.begin "+action+" station="+currentDept);
        pressPending(action,x,y);
    }
    // Retries share one pending operation. Only the result records a claim or production.
    private boolean pressPending(Send action,int x,int y)throws Exception{
        host.checkTaskCancellation();
        if(!host.matchesProfile(prefs))throw new IOException("分身入口已改变");
        if(readOnly || guard.pending!=action)throw new IllegalStateException("待确认操作不一致");
        try{
            tap(x,y);
            guard.dispatched=true;
            return true;
        }catch(FrameChanged refused){
            if(!host.matchesProfile(prefs))throw new IOException("操作未发送，分身入口已改变",refused);
            host.progress(Main.DEPT[currentDept]+" · "+(action==Send.CLAIM?"领取":action==Send.START?"开工":"补料")+"未发送，重新读取画面");
            return false;
        }
    }
    private void confirm(Send action){
        guard.confirm(action);
        if(Diagnostics.enabled())Diagnostics.event("transaction.confirmed "+action+" station="+currentDept);
    }
    private void accepted(String step){
        confirmed=step;observed=step;
        trace.policy.sample(Diagnostics.recording(),false,SystemClock.elapsedRealtime());
        checkpoint();
        if(Diagnostics.enabled())Diagnostics.event("scene.ok step="+step+" frame="+stamp[0]+" "+map.describe());
    }
    private boolean reward()throws Exception{return map.reward();}
    private Scene scene()throws Exception{
        Scene value;
        ImageSearch.Hit close=map.close;
        if(close==ImageSearch.Hit.AMBIGUOUS)value=new Scene(Page.UNKNOWN);
        else if(close.found()){
            HudFrame.EntryModal modal=map.entryModal();
            if(modal==HudFrame.EntryModal.WARFARE){
                value=new Scene(Page.MODE_CONFIRM,-1,map.entryX(),map.entryY());
            }else if(modal==HudFrame.EntryModal.UNCERTAIN){
                value=new Scene(Page.UNKNOWN);
            }else{
                // Material sheets are possible on manual start, but not immediately after mode selection.
                Page overlay=entering || !map.sheetVisible()?Page.NOTICE:Page.SHEET;
                value=new Scene(overlay,-1,close.x,close.y);
            }
        }else if(map.sheetVisible())value=new Scene(Page.UNKNOWN);
        else if(reward())value=new Scene(Page.REWARD);
        else if(overview())value=new Scene(Page.OVERVIEW,-1,map.grid());
        else{
            int dept=java.util.Arrays.asList(Main.DEPT).indexOf(map.heading());
            if(dept>=0)value=new Scene(map.command()==Command.RUNNING?Page.RUNNING:Page.STATION,dept,map.listInset());
            else if(map.lobby()>=0)value=new Scene(Page.LOBBY,-1,map.lobby());
            else if(map.mode()>=0)value=new Scene(Page.MODE,-1,map.mode());
            else value=new Scene(Page.UNKNOWN);
        }
        if(value.dept>=0)observeBalance();
        if(value.page==Page.UNKNOWN)unknownFrame=stamp[0];
        if(value.page==Page.OVERVIEW || value.dept>=0)entering=false;
        observed=value.dept>=0?Main.DEPT[value.dept]+value.page.label:value.page.label;
        if(Diagnostics.enabled())Diagnostics.event("scene.probe expected="+expected+" actual="+observed
                +" entering="+entering+" pending="+guard.pending+" dept="+currentDept+" frame="+stamp[0]+" "+map.describe());
        checkpoint();
        int recording=Diagnostics.recording();
        if(trace.policy.sample(recording,value.page==Page.UNKNOWN,SystemClock.elapsedRealtime(),launching))
            host.reportStall(trace,recording,trace.snapshot(),trace.state());
        return value;
    }
    private void navigate(Action action)throws Exception{
        if(!guard.move())throw new IOException("画面恢复次数已达上限 · "+observed);
        if(Diagnostics.enabled())Diagnostics.event("scene.recover "+action+" "+observed);
        switch(action){
            case DISMISS_NOTICE:
            case CLOSE_SHEET: tap(map.close.x,map.close.y);break;
            case DISMISS_REWARD:
                // The title was stable on two frames. The footer can still be fading in.
                tap(640+middle(),676);break;
            case BACK: anchoredTap(28,31,map.left(),false);break;
            case RESCAN: throw new Recheck();
            default:throw new IOException("无法安全返回制造总览");
        }
        host.progress("已识别"+observed+" · 正在恢复"+expected);
    }
    private String waitReason="";
    // A transient frame is not a reason to change course. Only navigate on two distinct frames.
    private void await(Target target,String step,long timeout,FrameCondition condition)throws Exception{
        await(target,step,timeout,condition,null);
    }
    private void await(Target target,String step,long timeout,FrameCondition condition,FrameCondition priceChange)throws Exception{
        long start=SystemClock.elapsedRealtime();
        expected=step;observed="等待新画面";checkpoint();
        Diagnostics.step("wait.begin",step);
        long nextReport=start+3000, nextProbe=start+(target==Target.DISMISS?350:1600),previousId=-1;
        int interval=180;
        Scene previous=null,acted=null;
        StationRetry station=target==Target.START || target==Target.CLAIM?new StationRetry(target,start+timeout):null;
        boolean retrySheet=target==Target.SHEET && !host.nativeMode();
        boolean previousMatch=false, dismissed=false;
        while(true){
            host.checkTaskCancellation();
            Thread.sleep(interval);
            refresh();
            checkWarehouse();
            long now=SystemClock.elapsedRealtime();
            waitReason="";
            if(station!=null && !station.fresh(now)){
                if(now>=start+timeout)throw new IOException("等待"+step+"超时 · 未读取到新画面");
                continue;
            }
            if(target==Target.BUY && payment!=null && payment.fresh(stamp[0],stamp[1])
                    && verifyPayment(start+timeout)){
                previous=null;
                if(SystemClock.elapsedRealtime()>=start+timeout)
                    throw new IOException("二级密码验证超时");
                continue;
            }
            boolean expectsSheet=target==Target.SHEET || target==Target.QUOTE;
            if(((map.close==ImageSearch.Hit.NONE || expectsSheet) && condition.matches())
                    || station!=null && station.observe()){
                accepted(step);
                if(Diagnostics.enabled())Diagnostics.event("wait.ok ms="+(now-start));
                if(now-start>=3000)host.progress(step+"已确认 · 等待 "+(now-start)/1000+" 秒");
                return;
            }
            boolean expired=now-start>=timeout;
            boolean pendingQuote=false;
            if(priceChange!=null){
                try{pendingQuote=priceChange.matches();}
                catch(FrameChanged changed){
                    // The gesture was refused. Locate the button again on fresh frames.
                    payment.resetCandidate();
                    pendingQuote=true;
                    waitReason="画面已变化，正在重新识别补齐清单";
                }
                if(payment.skip!=null)return; // Leave the list open for the common close-and-skip path.
            }
            if(pendingQuote){
                previous=null;
                if(expired)throw new IOException("等待补齐结果超时 · "+waitReason);
            }else if(now>=nextProbe || expired){
                Scene current=scene();
                Action action=FlowRecovery.decide(current,target,currentDept,guard.pending,expired);
                boolean stable=current.same(previous) && previousId!=stamp[0];
                if(expired && stable && guard.pending==null &&
                        (current.page==Page.OVERVIEW && (target==Target.OVERVIEW || target==Target.PROGRESS)
                        || current.page==Page.STATION && current.dept==currentDept &&
                                (target==Target.RECIPE || target==Target.SHEET))){
                    throw new Deferred(step+"超时"+(waitReason.isEmpty()?"":" · "+waitReason));
                }
                boolean matches=retrySheet && !expired && current.page==Page.STATION
                        && current.dept==currentDept && map.command()==Command.REFILL;
                // The original screen can stay visible during a slow server round trip.
                if(action==Action.RESCAN && !expired && now-start<4000
                        && (current.page==Page.OVERVIEW || current.page==Page.STATION))stable=false;
                // Give an opening sheet the rest of its deadline on the correct page.
                if(action==Action.RESCAN && target==Target.SHEET && current.page==Page.STATION
                        && current.dept==currentDept && !expired && (!matches || !previousMatch))
                    action=Action.WAIT;
                if(stable && !current.same(acted) && action!=Action.WAIT && action!=Action.STOP
                        && (!expired || action==Action.RESCAN)){
                    // Retry the station button inside the original deadline.
                    if(action==Action.RESCAN && previousMatch && matches && sameRecipe(false)
                            && SystemClock.elapsedRealtime()-start<timeout){
                        retrySheet=false;
                        // 38 px inside the detected left edge in the 1280-wide design space.
                        anchoredTap(ACTION_LEFT_INSIDE,662+map.actionOffset(),map.right(),true);
                        if(Diagnostics.enabled())Diagnostics.event("sheet.open retry=left");
                        previous=null;
                        nextProbe=SystemClock.elapsedRealtime()+1600;
                        continue;
                    }
                    if(action==Action.RESCAN){
                        if(station!=null && expired)host.progress(Main.DEPT[currentDept]+" · 等待"+step+"超时");
                        interruptOperation(target);
                        if(current.page==Page.RUNNING)guard.skipCraft=true;
                    }
                    navigate(action);
                    acted=action==Action.DISMISS_REWARD && !dismissed?null:current;
                    if(action==Action.DISMISS_REWARD)dismissed=true;
                    previous=null;
                    nextProbe=now+1800;
                }else{
                    previousMatch=matches;
                    previous=current;previousId=stamp[0];nextProbe=now+750;
                }
                if(expired){
                    String extra=waitReason.isEmpty()?"":" · "+waitReason;
                    throw new IOException("等待"+step+"超时（"+(now-start)/1000+" 秒） · 当前为"+observed+extra);
                }
            }
            if(now>=nextReport){
                host.progress("等待"+step+" · 已等待 "+(now-start)/1000+" 秒，正在重新识别");
                nextReport=now+5000;
            }
            interval=payment!=null && payment.confirmed && !payment.verified && now-payment.submitted<2000?120:(now-start<2000?200:450);
        }
    }
    private void observeBalance()throws InterruptedException{
        if(payment==null && guard.pending==null)balance.sample(frame,ocr,stamp[0],stamp[1]);
    }
    private boolean stationPage(int dept)throws Exception{
        boolean station=map.close==ImageSearch.Hit.NONE && Main.DEPT[dept].equals(map.heading()) && !map.sheetVisible() && !reward();
        if(station)observeBalance();
        return station;
    }
    private boolean priceSheet()throws Exception{return map.close.found() && map.sheetVisible();}
    private boolean sameRecipe()throws Exception{return sameRecipe(true);}
    private boolean sameRecipe(boolean recordUnits)throws Exception{
        int inset=map.listInset();
        if(inset<0){waitReason="未能定位配方栏";return false;}
        if(targetRecipe!=null)return verifyTarget(inset,recordUnits);
        // Materials-only mode discovers a product as it browses the catalog.
        // A full title may include an icon, the batch quantity or a status. Never let a
        // second, cropped read turn a known different model into a match for its prefix.
        Match result=Match.MISSING;
        int width=Math.min(300,20+selectedItem.codePoints().map(c->c<128?17:24).sum());
        for(int offset:new int[]{inset,0}){
            Match wide=recipeNames.match(selectedItem,map.detail(488,124,310,40,offset));
            if(wide!=Match.MISSING)result=wide;
            if(result==Match.OTHER || inset==0)break;
        }
        if(result==Match.MISSING){
            result=recipeNames.match(selectedItem,map.detail(521,132,width,31,inset));
            if(result==Match.MISSING && inset!=0)
                result=recipeNames.match(selectedItem,map.detail(521,132,width,31,0));
        }
        if(Diagnostics.enabled())Diagnostics.event("recipe.detail result="+result+" dx="+inset);
        if(result!=Match.TARGET)waitReason=result==Match.OTHER?"详情与目标配方不符":"详情未读到完整配方名";
        return result==Match.TARGET;
    }
    private boolean verifyTarget(int inset,boolean recordUnits)throws Exception{
        if(stamp[0]==selectionFrame){waitReason="等待选中后的新画面";return false;}
        RecipeView view=new RecipeView(frame,inset,this::readRegion,recipeScratch);
        RecipeView.Box selected=view.selected();
        if(selected==null){waitReason="未确认左侧选中行";return false;}
        if(!targetRecipe.row(view.row(selected))){
            waitReason="左侧选中项与目标配方不符";
            return false;
        }
        RecipeView.Box title=view.title();
        if(title==null){waitReason="详情未读到完整配方名";return false;}
        String first=view.detail(title,false),second=view.detail(title,true);
        int units=targetRecipe.verify(first,second);
        if(Diagnostics.enabled())Diagnostics.event("recipe.verify selected=true match="+(units>=0)
                +" quantityKnown="+(units>0)+" dx="+inset+" frame="+stamp[0]);
        if(units<0){
            waitReason=first.isEmpty() || second.isEmpty()?"详情未读到完整配方名":"详情与目标配方不符";
            return false;
        }
        if(!recordUnits)return true;
        // Different reads before and after refill cannot be combined into a count.
        if(batchUnits<0)batchUnits=units;
        else if(batchUnits!=units)batchUnits=ExactRecipe.UNKNOWN;
        return true;
    }
    private boolean recipeReady(int dept)throws Exception{
        if(!stationPage(dept))return false;
        Command command=map.command();
        if(command==Command.NONE || command==Command.RUNNING){
            waitReason=command==Command.RUNNING?"本站已在制造":"未确认制造或补齐按钮";
            return false;
        }
        return sameRecipe();
    }
    private static final class Recheck extends IOException {}
    private static final class Deferred extends IOException {
        Deferred(String reason){super(reason);}
    }
    private void refresh() throws Exception {
        readConnectedFrame();
    }
    private void enterOverview() throws Exception {
        expected="制造总览";
        long start=SystemClock.elapsedRealtime(),until=start+TRANSACTION_MS,nextReport=start+5000;
        long lastId=-1;
        Scene previous=null,lastTap=null;
        int changes=0;
        boolean confirmedMode=false;
        do{
            checkWarehouse();
            Scene here=scene();
            long now=SystemClock.elapsedRealtime();
            if(here.page==Page.OVERVIEW){
                accepted("制造总览");
                host.progress("已进入特勤处 · 制造总览识别成功");
                return;
            }
            // Require a clearly identified new screen before issuing another navigation tap.
            if(here.page!=Page.UNKNOWN && !here.same(lastTap) && here.same(previous) && stamp[0]!=lastId){
                if(here.page==Page.MODE || here.page==Page.MODE_CONFIRM || here.page==Page.LOBBY){
                    if(!guard.move())throw new IOException("返回制造总览次数过多");
                    if(here.page==Page.MODE_CONFIRM && (confirmedMode || currentDept>=0 || guard.pending!=null))
                        throw new IOException("出现额外的模式确认，请手动进入大厅");
                    int y=here.page==Page.MODE?650:here.page==Page.LOBBY?666:here.anchorY;
                    try{
                        tap(here.anchor,y);
                    }catch(FrameChanged noInput){
                        // Only these non-transactional entry taps may restart the two-frame check.
                        if(++changes>2)throw noInput;
                        host.progress("入口画面发生变化，未点击，正在重新识别");
                        previous=null;
                        Thread.sleep(450);
                        readConnectedFrame();
                        continue;
                    }
                    if(here.page==Page.MODE_CONFIRM){
                        confirmedMode=true;
                        host.progress("已核对烽火地带首次确认框 · 已点进入游戏");
                    }else if(here.page==Page.LOBBY)host.progress("已进入游戏大厅 · 正在打开特勤处");
                    else host.progress("已进入游戏 · 正在进入烽火地带");
                    entering=true;
                }else{
                    Action a=FlowRecovery.decide(here,Target.OVERVIEW,currentDept,guard.pending,false);
                    navigate(a);
                }
                lastTap=here;
                until=Math.min(start+100_000,now+(here.page==Page.MODE || here.page==Page.MODE_CONFIRM?45_000:TRANSACTION_MS));
            }
            previous=here;lastId=stamp[0];
            if(now>=nextReport){
                host.progress("等待进入制造总览 · 当前为"+observed);
                nextReport=now+5000;
            }
            Thread.sleep(450);readConnectedFrame();
        }while(SystemClock.elapsedRealtime()<until);
        throw new IOException("未能进入制造总览 · 当前为"+observed+" · 请检查游戏画面");
    }
    private long unknownFrame=-1;
    private void readConnectedFrame() throws Exception {
        grab();
        ImageSearch.Hit prompt=host.reconnect.find(frame);
        if(prompt==ImageSearch.Hit.NONE && !host.reconnect.pending())return;
        long until=android.os.SystemClock.elapsedRealtime()+90000;
        String previous="";
        long previousFrame=-1;
        while(true){
            if(android.os.SystemClock.elapsedRealtime()>=until)throw new IOException("网络尚未恢复，请检查手机网络");
            if(prompt!=ImageSearch.Hit.NONE){
                previous="";
                if(prompt.found())host.confirmReconnect(host.nativeMode()?prompt.x:area.x(prompt.x),area.y(prompt.y));
            }else{
                Scene candidate=scene();
                String page=candidate.page==Page.UNKNOWN?"":observed;
                if(!page.isEmpty() && page.equals(previous) && previousFrame!=stamp[0]){
                    host.reconnect.recovered();
                    host.progress("网络重连成功 · "+page);
                    return;
                }
                previous=page;previousFrame=stamp[0];
            }
            Thread.sleep(1000);
            grab();
            prompt=host.reconnect.find(frame);
            if(prompt==ImageSearch.Hit.NONE && !host.reconnect.pending())return;
        }
    }
    private void grab() throws Exception {
        grab(SystemClock.elapsedRealtime()+PAGE_MS,false);
    }
    private void grab(long deadline,boolean balanceOnly) throws Exception {
        // Retain the last analyzed frame while waiting for a new one. A stop may arrive here.
        Bitmap next;
        GameArea measured;
        while(true){
            host.checkTaskCancellation();
            next=balanceOnly?host.balanceFrame(stamp,deadline):host.taskFrame(stamp);
            try{host.checkTaskCancellation();}
            catch(InterruptedException stopped){
                if(next!=null && next!=source)Diagnostics.release(next);
                throw stopped;
            }
            if(next!=null && stamp[0]!=unknownFrame){
                try{
                    measured=host.nativeMode()?GameArea.nativeCanvas(next):GameArea.measure(next);
                    break;
                }catch(IOException invalidArea){
                    unknownFrame=stamp[0];
                    observed="等待完整游戏画面";
                }
            }
            if(next!=null && next!=source)Diagnostics.release(next);
            if(SystemClock.elapsedRealtime()>=deadline)throw new IOException("等待新画面超时 · "+observed);
            Thread.sleep(180);
        }
        unknownFrame=-1;
        if(frame!=source)Diagnostics.release(frame);
        Bitmap previous=source;
        source=next;frame=null;map=null;
        trace.track(host.nativeMode() || payment!=null?null:source,stamp[1],Diagnostics.enabled()?context():"");
        trace.release(previous);
        area=measured;
        frame=host.nativeMode()?source:area.normalized(source);
        map=new HudFrame(frame,this::readRegion,ocr::wordCenter,events.find(frame));
    }
    private String readRegion(String key,int x,int y,int w,int h,int shift)throws Exception{
        host.checkTaskCancellation();
        if(!Diagnostics.enabled())return ocr.read(frame,x,y,w,h);
        long start=SystemClock.elapsedRealtime();
        String value=ocr.read(frame,x,y,w,h);
        Diagnostics.event("ocr key="+key+" region="+x+","+y+","+w+","+h+" dx="+shift
                +" ms="+(SystemClock.elapsedRealtime()-start)+" frame="+stamp[0]
                +" chars="+(value==null?0:value.length())+" match="+DebugStore.match(key,value));
        return value;
    }
    private RecipeNames recipeNames;
    private final RecipeView.Scratch recipeScratch=new RecipeView.Scratch();
    private ExactRecipe targetRecipe;
    private int batchUnits;
    private long selectionFrame;
    private RecipeNames stationNames(int dept)throws IOException{
        // Use both dictionaries for disambiguation only. This never adds choices to a plan.
        java.util.Set<String> labels=new LinkedHashSet<>(host.recipeCatalog().get(dept));
        labels.addAll(prefs.getStringSet("marketRecipes:"+dept,java.util.Collections.emptySet()));
        return new RecipeNames(labels);
    }
    private List<int[]> listLines()throws Exception{
        List<int[]> lines=new ArrayList<>();
        int inset=map.listInset();
        if(inset<0)return lines;
        int start=-1,last=-1;
        int[] row=new int[309];
        for(int y=134;y<689;y++){
            frame.getPixels(row,0,row.length,113+inset,y,row.length,1);
            int hits=0;
            for(int pixel:row)
                if(((pixel>>16)&255)>117 && ((pixel>>8)&255)>117 && (pixel&255)>117)hits++;
            if(hits>=3 && hits<200){if(start<0)start=y;last=y;}
            if(start>=0 && (y-last>=4 || y==688)){
                if(last-start>=7 && last-start<=35)lines.add(new int[]{start,last});
                start=-1;
            }
        }
        return lines;
    }
    private final class RecipePage implements FrameCondition {
        final List<String> names=new ArrayList<>();
        final List<Integer> columns=new ArrayList<>();
        final List<Integer> centers=new ArrayList<>();
        final List<String> previous;
        final long started=SystemClock.elapsedRealtime();
        RecipePage(List<String> previous){this.previous=previous;}
        public boolean matches()throws Exception{
            // An empty action area is normal until the player selects a blueprint.
            if(!stationPage(currentDept) || map.command()==Command.RUNNING)return false;
            names.clear();centers.clear();columns.clear();
            if(targetRecipe!=null){
                RecipeView view=new RecipeView(frame,map.listInset(),CollectTask.this::readRegion,recipeScratch);
                for(RecipeView.Box row:view.rows()){
                    String name=view.row(row);
                    if(name.isEmpty())continue;
                    names.add(name);
                    columns.add(row.x());
                    centers.add(row.y());
                }
            }else for(int[] line:listLines()){
                String item=map.list("recipe.row",111,line[0]-3,315,line[1]-line[0]+7).trim();
                if(item.length()<2 || item.matches("[0-9]+|已解锁|未解锁"))continue;
                names.add(item);
                centers.add((line[0]+line[1])/2);
            }
            if(Diagnostics.enabled())Diagnostics.event("recipe.list rows="+names.size()+" "+map.describe());
            // A scroll can take a few frames to move. Never swipe on a blank or still-loading list.
            return !names.isEmpty() && (!names.equals(previous) || SystemClock.elapsedRealtime()-started>=1500);
        }
        int find(String requested,java.util.Set<String> tried)throws IOException{
            int found=-1;
            String wanted=tried==null?requested:null;
            for(int i=0;i<names.size();i++){
                String raw=names.get(i);
                if(wanted==null){
                    String name=recipeNames.row(raw);
                    if(name.isEmpty() || tried.contains(RecipeNames.key(name)))continue;
                    wanted=name;
                }
                boolean matches=targetRecipe!=null?targetRecipe.row(raw):recipeNames.match(wanted,raw)==Match.TARGET;
                if(!matches)continue;
                if(found!=-1)throw new Deferred("发现多个同名配方，无法确认目标位置");
                found=i;
            }
            return found;
        }
    }
    private RecipePage readRecipes(RecipePage previous,String step)throws Exception{
        RecipePage page=new RecipePage(previous==null?null:previous.names);
        await(Target.RECIPE,step,PAGE_MS,page);
        return page;
    }
    private RecipePage scroll(RecipePage page,boolean up)throws Exception{
        if(up)swipe(165,640,150);
        else swipe(590,330,750);
        Thread.sleep(up?750:450);
        return readRecipes(page,"配方列表加载");
    }
    private void tapRecipeRow(RecipePage page,int row,boolean available)throws Exception{
        if(available)anchoredTap(200,page.centers.get(row),map.listInset(),false);
        else tap(page.columns.get(row),page.centers.get(row));
    }
    private String selectedItem;
    private String selectRecipe(String recipe,int dept)throws Exception{
        selectedItem=recipe;
        boolean available=recipe.equals("仅用现有材料");
        targetRecipe=available?null:new ExactRecipe(recipe);
        recipeNames=available?stationNames(dept):null;
        batchUnits=available?ExactRecipe.UNKNOWN:-1;
        java.util.Set<String> tried=available?new java.util.HashSet<>():null;
        RecipePage page=readRecipes(null,Main.DEPT[dept]+"配方列表");
        boolean descending=false;
        int rewinds=0,pages=0;
        while(pages<90){
            int row=page.find(recipe,tried);
            if(row>=0){
                selectedItem=available?recipeNames.row(page.names.get(row)):recipe;
                selectionFrame=stamp[0];
                try{
                    tapRecipeRow(page,row,available);
                }catch(FrameChanged changed){
                    // Only a confirmed no-input response permits one fresh lookup.
                    page=readRecipes(null,"重新核对当前配方");
                    row=page.find(selectedItem,null);
                    if(row<0)throw changed;
                    selectionFrame=stamp[0];
                    tapRecipeRow(page,row,available);
                }

                Thread.sleep(300);
                await(Target.RECIPE,"配方详情与制造按钮",PAGE_MS,()->recipeReady(dept));
                // A previous row's restriction can linger during the selection animation.
                if(map.command()==Command.RESTRICTED || map.command()==Command.LOCKED){
                    long first=stamp[0];
                    await(Target.RECIPE,"核对配方限制",PAGE_MS,()->stamp[0]!=first && recipeReady(dept));
                }
                if(!available || map.command()==Command.START)return "";
                // A selection can reflow the list. Never reuse an earlier frame's row coordinates.
                tried.add(RecipeNames.key(selectedItem));
                if(tried.size()>=450)break;
                page=readRecipes(null,"返回配方列表");
                continue;
            }
            // Try visible rows first. Only rewind after a miss on a confirmed list.
            if(!descending){
                boolean fromTop=map.list("recipe.top",10,124,115,39).contains("已解锁");
                if(!fromTop && rewinds++<6){
                    RecipePage earlier=scroll(page,true);
                    if(!earlier.names.equals(page.names)){page=earlier;continue;}
                    page=earlier;
                }
                descending=true;
            }
            RecipePage next=scroll(page,false);
            if(next.names.equals(page.names)){
                next=scroll(next,false); // A dropped gesture cannot blacklist a recipe.
                if(next.names.equals(page.names)){
                    host.progress(recipe+" · 连续滑动后列表未变化，本轮未找到目标");
                    break;
                }
            }
            page=next;pages++;
        }
        return available?"未找到材料齐全的可生产配方":"列表中未识别到配方";
    }
    private String readQuote(int[] quote)throws Exception{
        if(quote==null)return "";
        int dx=quote[0]-640,dy=quote[1]-585;
        int left=760,right=510,top=600,bottom=568;
        for(int y=569;y<600;y++)for(int x=525;x<755;x++){
            int p=frame.getPixel(x+dx,y+dy),r=(p>>16)&255,g=(p>>8)&255,b=p&255;
            if(g>125 && g-r>60 && g-b>25){
                left=Math.min(left,x);right=Math.max(right,x);top=Math.min(top,y);bottom=Math.max(bottom,y);
            }
        }
        if(right-left<5 || bottom-top<8)return "";
        String label=readRegion("sheet.price",dx+left-2,dy+top-2,right-left+5,bottom-top+5,0);
        return label.matches("[0-9,，]+")?label.replace(",","").replace("，",""):label;
    }
    private String refill(int dept,boolean ranked)throws Exception{
        if(ranked && !host.market.usable(prices))return "行情已变化，已跳过补料";
        host.progress("材料不足 · 正在打开补齐清单");
        anchoredTap(1110,662+map.actionOffset(),map.right(),true);
        await(Target.SHEET,"补齐清单",PAGE_MS,this::priceSheet);
        host.progress("已进入补齐清单 · 正在核对确认按钮或报价");
        StableQuote quote=new StableQuote();
        await(Target.QUOTE,"补齐确认或报价",TRANSACTION_MS,quote);
        String skip=checkList(quote,ranked);
        if(skip!=null)return skipRefill(dept,skip);
        boolean inventory=quote.isConfirmation(quote.firstLabel);
        if(!inventory && !budget.reserve(dept,Long.parseLong(quote.firstLabel))){
            String reason=budget.left(dept)==0?"，本站本轮预算为 0，已跳过补料":" "+OVER_BUDGET+" "+budget.left(dept);
            return skipRefill(dept,"报价 "+quote.firstLabel+reason);
        }
        host.progress(inventory?"正在使用库存补齐材料":"已确认补齐金额 "+quote.firstLabel+" · 正在补齐材料");
        send(Send.BUY,quote.cx,quote.cy);
        FrameCondition ready=()->stationPage(dept) && map.command()==Command.START && sameRecipe();
        if(inventory){
            long sentFrame=stamp[0],sentTime=lastAction;
            await(Target.BUY,"补齐结果",PAYMENT_MS,
                ()->stamp[0]>sentFrame && stamp[1]>sentTime && ready.matches());
        }else{
            skip=awaitPayment(dept,ranked,ready);
            balance.afterPurchase();
            if(skip!=null){
                guard.confirm(Send.BUY); // Clear the pending step without reporting a successful refill.
                return skipRefill(dept,skip);
            }
        }
        confirm(Send.BUY);
        host.progress("材料已补齐");
        return "";
    }
    private String checkList(StableQuote quote,boolean ranked){
        if(quote.unavailable!=null)return quote.unavailable+"，已跳过补料";
        if(ranked && !host.market.usable(prices))return "行情已变化，已跳过补料";
        return null;
    }
    private String skipRefill(int dept,String reason)throws Exception{
        host.checkTaskCancellation();
        tap(map.close.x,map.close.y);
        await(Target.CLOSE_SHEET,"关闭补齐清单",PAGE_MS,()->stationPage(dept) && sameRecipe());
        host.progress(selectedItem+" · "+reason);
        return reason;
    }
    private String awaitPayment(int dept,boolean ranked,FrameCondition ready)throws Exception{
        host.paymentPrivacy(true);payment=new PendingPayment();
        payment.until=lastAction+PAYMENT_MS;
        payment.submitted(PendingPayment.Entry.LIST,stamp[0],lastAction);
        PriceChange changes=new PriceChange(stamp[0],lastAction,PAYMENT_MS);
        try{
            await(Target.BUY,"补齐结果",PAYMENT_MS,
                ()->payment.fresh(stamp[0],stamp[1]) && ready.matches(),
                ()->continueRefill(changes,dept,ranked));
            return payment.skip;
        }finally{payment=null;host.paymentPrivacy(false);}
    }
    // One budget reservation and deadline for the whole refill, including list retries.
    static final class PendingPayment {
        enum Entry { LIST, REQUOTE }
        Entry entry=Entry.LIST;
        private long frame,submitted;
        private PaymentDialog previous;
        private long previousId,previousTime;
        private int length;
        private boolean confirmed,verified;
        private long until,missingSince,lastCheck,checkedId;
        private StableQuote retryQuote;
        private String skip;
        private boolean verification;
        void submitted(Entry source,long id,long time){
            resetCandidate();
            entry=source;frame=id;submitted=time;
        }
        boolean fresh(long id,long time){return id>frame && time>submitted;}
        boolean reserveVerification(){
            if(verification)return false;
            verification=true;
            return true;
        }
        void resetCandidate(){retryQuote=null;missingSince=0;}
    }
    PendingPayment payment;

    private boolean verifyPayment(long until)throws Exception{
        PendingPayment p=payment;
        if(p.confirmed || guard.pending!=Send.BUY || readOnly)return false;
        PaymentDialog hit=PaymentDialog.read(frame,this::readRegion);
        if(hit==null){p.previous=null;return false;}
        p.resetCandidate();
        observed="二级密码安全验证";
        long now=SystemClock.elapsedRealtime();
        if(now>=until || now-stamp[1]>3000 || stamp[1]>now){p.previous=null;return true;}
        if(p.verification && !hit.masked(frame,p.length)){p.previous=null;return true;}
        boolean stable=hit.same(p.previous) && stamp[0]>p.previousId && stamp[1]>p.previousTime
                && stamp[1]-p.previousTime<=3000;
        p.previous=hit;p.previousId=stamp[0];p.previousTime=stamp[1];
        if(!stable)return true;
        p.previous=null;
        if(!p.verification){
            if(!host.hasGameSecret()){
                throw new IOException("尚未提交二级密码，请在更多选项中设置游戏二级密码");
            }
            if(!p.reserveVerification())return true;
            host.progress("正在核对游戏二级密码验证");
            tap(hit.x-344,hit.y-240);
            p.length=host.fillGameEditor();
            if(p.length<=0)throw new IOException("未能确认二级密码输入，请手动核对，未重复操作");
            p.frame=stamp[0];p.submitted=SystemClock.elapsedRealtime();
        }else{
            p.confirmed=true;
            tap(hit.x,hit.y);
            p.frame=stamp[0];p.submitted=lastAction;
            host.progress("二级密码已确认一次，正在核对补齐结果");
        }
        return true;
    }

    private void checkVerification(PendingPayment p)throws Exception{
        if(p.verified)return;
        int x=430+middle();
        String notice=readRegion("verify.notice",x,167,420,30,0);
        String purchase=readRegion("verify.purchase",x,195,420,30,0);
        if(notice.contains("验证失败") || notice.contains("密码错误")
                || purchase.contains("验证失败") || purchase.contains("密码错误"))
            throw new IOException("二级密码验证失败，请核对游戏账号和密码，未再次尝试");
        if(notice.contains("二级密码验证成功") || purchase.contains("二级密码验证成功")){
            p.verified=true;
            host.progress("已识别二级密码验证成功提示，正在核对材料");
        }
    }

    // The current recipe and list decide what to press. Only the first list reserves a budget.
    private boolean continueRefill(PriceChange changes,int dept,boolean ranked)throws Exception{
        PendingPayment p=payment;
        if(guard.pending!=Send.BUY || readOnly)return false;
        long now=SystemClock.elapsedRealtime();
        waitReason="正在重新识别补齐结果";
        if(now>=p.until || !p.fresh(stamp[0],stamp[1]) || stamp[0]<=p.checkedId || stamp[1]<=p.lastCheck
                || now<stamp[1] || now-stamp[1]>3000){
            p.resetCandidate();
            return true;
        }
        if(stamp[1]-p.lastCheck>3000)p.resetCandidate();
        p.checkedId=stamp[0];p.lastCheck=stamp[1];
        if(p.verification && !p.confirmed){
            waitReason="等待二级密码验证";
            return true;
        }
        if(p.confirmed){
            checkVerification(p);
            if(PaymentDialog.read(frame,this::readRegion)!=null){
                if(p.verified)throw new IOException("再次出现二级密码验证，请核对游戏账号和密码");
                p.resetCandidate();
                waitReason="等待二级密码验证";
                return true;
            }
        }
        PriceChange.Offer offer=PriceChange.read(frame,map.close,this::readRegion);
        boolean send=changes.ready(offer,stamp[0],stamp[1],SystemClock.elapsedRealtime());
        if(offer!=null){
            p.resetCandidate();
            observed="价格变动提醒";
            waitReason="等待价格变动提醒刷新";
            if(!send)return true;
        }else if(priceSheet()){
            p.missingSince=0;
            waitReason="补齐清单仍在，正在定位购买按钮";
            if(p.retryQuote==null)p.retryQuote=new StableQuote();
            if(!p.retryQuote.matches() || stamp[1]-p.submitted<1600)return true;
        }else{
            p.retryQuote=null;
            if(!stationPage(dept) || map.command()!=Command.REFILL || !sameRecipe(false)){
                p.missingSince=0;
                return p.confirmed && !p.verified;
            }
            waitReason="配方仍缺材料，正在重新打开清单";
            if(p.missingSince==0)p.missingSince=stamp[1];
            if(stamp[1]-p.missingSince<2200)return true;
        }
        host.checkTaskCancellation();
        if(!host.matchesProfile(prefs))throw new IOException("分身入口已改变");
        if(p.retryQuote==null && ranked && !host.market.usable(prices))throw new IOException("行情已变化，未继续补料");
        now=SystemClock.elapsedRealtime();
        if(now>=p.until || now-stamp[1]>3000)return true;
        if(offer!=null){
            tap(offer.x,offer.y);
            p.submitted(PendingPayment.Entry.REQUOTE,stamp[0],lastAction);
            host.progress("价格变动 · 已确认购买，等待补齐结果");
        }else if(p.retryQuote!=null){
            p.skip=checkList(p.retryQuote,ranked);
            if(p.skip!=null)return true;
            boolean inventory=p.retryQuote.isConfirmation(p.retryQuote.firstLabel);
            tap(p.retryQuote.cx,p.retryQuote.cy);
            p.submitted(PendingPayment.Entry.LIST,stamp[0],lastAction);
            host.progress(inventory?"已确认使用库存补齐材料":"补齐清单仍在，已再次点击购买");
        }else{
            anchoredTap(1110,662+map.actionOffset(),map.right(),true);
            p.resetCandidate();
            p.frame=stamp[0];p.submitted=lastAction;
            host.progress("配方仍缺材料，正在重新打开补齐清单");
        }
        return true;
    }
    // A price can cover only the purchasable rows. The same list can also show
    // "确认" when nothing is for sale. Read only the three visible status lines.
    private String unavailableMaterial(int[] quote)throws Exception{
        int cx=quote[0],dy=quote[1]-585;
        int right=Math.min(cx+355,frame.getWidth()-177);
        for(int row=0;row<3;row++){
            int y=dy+128*row;
            String status=readRegion("sheet.status",right,179+y,177,34,0);
            String item="第"+(row+1)+"项材料";
            if(status.contains("已售罄") || status.contains("已售空"))return item+"已售罄";
            if(status.contains("局内拾取") || status.contains("局内获取"))return item+"需在对局内拾取";
            String source=readRegion("sheet.source",cx-340,197+y,215,31,0);
            if(source.contains("暂无售卖"))return item+"暂无售卖";
        }
        return null;
    }
    private final class StableQuote implements FrameCondition {
        private String unavailable;
        private String firstLabel="";
        private long since,firstFrame=-1;
        private int cx,cy;
        private ImageSearch.Hit close;
        boolean isConfirmation(String label){
            return "确认".equals(label) || "确定".equals(label);
        }
        public boolean matches()throws Exception{
            int[] quote=priceSheet()?HudGeometry.quote(frame):null;
            if(quote==null){firstFrame=-1;return false;}
            if(firstFrame<0 || !map.close.near(close) || Math.abs(cx-quote[0])>3 || Math.abs(cy-quote[1])>3){
                cx=quote[0];cy=quote[1];close=map.close;
                firstFrame=stamp[0];since=SystemClock.elapsedRealtime();
                firstLabel="";
                unavailable=unavailableMaterial(quote);
                return false;
            }
            if(firstFrame==stamp[0] || SystemClock.elapsedRealtime()-since<500)return false;
            cx=quote[0];cy=quote[1];
            // The list is static until an interaction. Each new list has its own reader.
            if(!firstLabel.isEmpty())return true;
            String latest=unavailableMaterial(quote);
            if(latest!=null && !latest.equals(unavailable)){
                unavailable=latest;firstFrame=stamp[0];since=SystemClock.elapsedRealtime();
                return false;
            }
            unavailable=latest;
            if(unavailable!=null)return true;
            String label=readQuote(quote);
            if(!isConfirmation(label) && !label.matches("[1-9][0-9]{0,8}"))return false;
            firstLabel=label;
            return true;
        }
    }
    private String levelSkip(int dept,String recipe)throws InterruptedException{
        host.checkTaskCancellation();
        StationLevel.markLocked(prefs,host.activePackage,dept,recipe);
        return StationLevel.LOCKED;
    }
    private void returnToOverview(int dept)throws Exception{
        if(overview())return;
        if(!stationPage(dept))await(Target.STATION,"返回制造页",PAGE_MS,()->stationPage(dept));
        anchoredTap(28,31,map.left(),false);
        await(Target.OVERVIEW,"返回制造总览",PAGE_MS,this::overview);
    }
    private static final String OVER_BUDGET="超过本站剩余预算";
    private String craft(int dept,int dx,int dy,String recipe,String requested,boolean ranked)throws Exception{
        if(!StationLevel.allowed(prefs,dept,StationLevel.current(prefs,dept),recipe))
            return levelSkip(dept,recipe);
        // A timed manual run can outlive the one-hour cache. Don't wait on its display quote.
        if(!ranked && !requestedIncome && host.market!=null && BatchIncome.current(host.market)==null){
            requestedIncome=true;
            try{host.market.request(MarketGate.Trigger.DEMAND);}
            catch(java.util.concurrent.RejectedExecutionException ignored){}
        }
        host.progress(Main.DEPT[dept]+" · 正在选择配方 "+recipe);
        if(SystemClock.elapsedRealtime()-stamp[1]>1500)
            await(Target.IDLE,Main.DEPT[dept]+"空闲",PAGE_MS,()->overview() && map.card("card.state",229+dx,269+dy,81,35).contains("空闲"));
        anchoredTap(269+dx,260+dy+map.cardOffset(),map.grid(),false);
        String outcome=selectRecipe(recipe,dept);
        if(outcome.isEmpty()){
            Command action=map.command();
            if(action==Command.LOCKED){
                host.progress("配方等级限制 · "+recipe);
                returnToOverview(dept);
                return levelSkip(dept,recipe);
            }
            if(action==Command.RESTRICTED){host.progress("配方限制 · "+recipe);outcome=RecipeAccess.BLOCKED;}
            else if(action==Command.REFILL)outcome=refill(dept,ranked);
            if(outcome.isEmpty() && map.command()==Command.START){
                host.progress(Main.DEPT[dept]+" · 已核对配方，正在制造 "+selectedItem);
                ProfitPlan atStart=BatchIncome.current(host.market);
                // First attempt uses the usual center on both displays.
                send(Send.START,anchoredX(1110,map.right(),true),662+map.actionOffset());
                await(Target.START,"开工倒计时",TRANSACTION_MS,()->{
                    if(overview()){
                        if(!CLOCK.matcher(map.card("card.timer",189+dx,290+dy,100,32)).find())return false;
                        String item=overviewItem(dx,dy,false);
                        return targetRecipe!=null?targetRecipe.title(item)>=0:recipeNames.match(selectedItem,item)==Match.TARGET;
                    }
                    return stationPage(dept) && FlowRecovery.runningTimer(map.timer(),map.action());
                });
                confirm(Send.START);
                startedIncome=BatchIncome.quote(atStart,dept,StationLevel.current(prefs,dept),selectedItem);
                outcome="已开始制造";
                stationProgress=selectedItem+" · "+outcome;
                String produced=recipe.equals("仅用现有材料")?selectedItem:recipe;
                Production.confirmed(prefs,dept,produced,requested,batchUnits,startedIncome.net);
                host.runOnUiThread(host.desk::productionChanged);
                rememberItem(dept,selectedItem);
            }else if(outcome.isEmpty())throw new IOException("制造按钮未确认 · "+selectedItem);
        }
        returnToOverview(dept);
        return selectedItem+" · "+outcome;
    }
    private void checkWarehouse()throws Exception{
        String notice=readRegion("warehouse.title",555+middle(),185,168,45,0);
        if(notice.matches(".*(空间不足|仓库已满|容量不足|空间不够).*")){
            observed="仓库空间不足";throw new IOException(observed);
        }
        if(notice.contains("无法领取")){observed="游戏提示无法领取";throw new IOException(observed);}
    }
    private boolean overview()throws Exception{return map.close==ImageSearch.Hit.NONE && map.overview() && !map.sheetVisible() && !reward();}
    // Completion animation can hide both the badge and the moving highlight.
    // Look for two long gold rails, relative to the outside of the same card.
    static final class Completion {
        private long first=-1,since;
        boolean confirmed;
        void reset(){first=-1;confirmed=false;}
        boolean observe(Bitmap image,int x,int y,long id,long now){
            if(x<0 || !rail(image,x,y+204,-1) || !rail(image,x,y+328,1)){
                reset();
                return false;
            }
            if(first<0 || now-since>3000){
                first=id;
                since=now;
                return confirmed=false;
            }
            return confirmed=id!=first && now-since>=500;
        }
        private static boolean rail(Bitmap image,int x,int y,int direction){
            for(int row=y-4;row<=y+4;row++){
                int hits=0;
                for(int col=x+170;col<x+370;col+=8){
                    int p=image.getPixel(col,row),outside=image.getPixel(col,row+direction*8);
                    int r=p>>16&255,g=p>>8&255,b=p&255;
                    if(r>g && g-b>=9 && r-b>=20 && g-(outside>>8&255)>=30)hits++;
                }
                if(hits>=18)return true;
            }
            return false;
        }
    }
    // Independent of the animated badge and rails. A blank card can yield nonempty OCR.
    static final class ProductEvidence {
        private long lastId=-1,firstTime,lastTime;
        private int count;
        private String product="";
        boolean confirmed;
        void reset(){count=0;confirmed=false;product="";lastId=-1;}
        boolean observe(Bitmap image,int x,int y,String title,String timer,long id,long time){
            String key=RecipeNames.key(title);
            if(key.length()<2 || timer.matches(".*[0-9０-９:：].*")
                    || strokes(image,x+166,y+209,194,18,false)<12
                    || strokes(image,x+189,y+295,95,23,true)>=16){
                reset();
                return false;
            }
            if(!key.equals(product) || id<lastId || time<lastTime || time-lastTime>3000){
                reset();
                product=key;
                firstTime=time;
            }
            if(id==lastId)return false;
            lastId=id;
            lastTime=time;
            return confirmed=++count>=5 && time-firstTime>=2000;
        }
        // Count columns with local contrast. Uniform backgrounds are not text.
        private static int strokes(Bitmap image,int x,int y,int w,int h,boolean timer){
            int[] pixels=new int[w*h];
            image.getPixels(pixels,0,w,x,y,w,h);
            int columns=0;
            // Compare horizontally across digits to ignore the vertical sweep of gold light.
            for(int col=0;col<(timer?w-4:w);col++){
                int low=255,high=0;
                for(int i=col;i<pixels.length;i+=w){
                    int green=pixels[i]>>8&255;
                    if(timer){
                        if(Math.abs(green-(pixels[i+4]>>8&255))>32){columns++;break;}
                    }else{
                        low=Math.min(low,green);
                        high=Math.max(high,green);
                    }
                }
                if(!timer && high-low>32)columns++;
            }
            return columns;
        }
    }
    private boolean ready(int dx,int dy){
        int inset=map.grid();
        if(inset<0)return false;
        int count=0;
        for(int y=195+dy;y<216+dy;y++)for(int x=368+dx;x<392+dx;x++){
            int p=frame.getPixel(x+inset,y+map.cardOffset()),r=(p>>16)&255,g=(p>>8)&255,b=p&255;
            if(r>190 && g>150 && r-b>65)count++;
        }
        if(Diagnostics.enabled())Diagnostics.event("color key=card.ready region="+(368+dx+inset)+","+(195+dy)
                +",24,21 dx="+inset+" hits="+count+" match="+(count>55));
        return count>55;
    }
    private final class StationRetry {
        final Target target;
        final long deadline;
        final int dx=(currentDept%2)*258,dy=(currentDept/2)*270;
        final Completion rails=new Completion();
        final ProductEvidence item=new ProductEvidence();
        long frameId=stamp[0],captured=stamp[1],candidateSince=-1,idleSince=-1;
        boolean running,tryLeft=true;
        StationRetry(Target target,long deadline){this.target=target;this.deadline=deadline;}
        void reset(){
            candidateSince=idleSince=-1;
            rails.reset();item.reset();
        }
        boolean fresh(long now){
            if(stamp[0]<=frameId || stamp[1]<=captured || stamp[1]<=lastAction
                    || stamp[1]>now || now-stamp[1]>3000)return false;
            if(stamp[1]-captured>3000)reset();
            frameId=stamp[0];captured=stamp[1];
            return true;
        }
        boolean stable(){
            if(candidateSince<0)candidateSince=captured;
            long now=SystemClock.elapsedRealtime();
            return captured-candidateSince>=500 && captured-lastAction>=4000
                    && now<deadline && now-captured<=3000;
        }
        // Called only when the normal receipt (reward or production timer) was absent.
        boolean observe()throws Exception{
            if(target==Target.START){
                if(running || !stationPage(currentDept)){reset();return false;}
                Command command=map.command();
                // The stop button can precede the timer. Never tap a subsequent flash of the old button.
                if(command==Command.RUNNING)running=true;
                if(command!=Command.START || map.right()<0 || captured-lastAction<3000 || !sameRecipe(false)){
                    reset();return false;
                }
                if(stable()){
                    int x=anchoredX(tryLeft?ACTION_LEFT_INSIDE:1110,map.right(),true);
                    if(pressPending(Send.START,x,662+map.actionOffset()))
                        host.progress(Main.DEPT[currentDept]+" · 同一配方仍可制造，已再次点击开工");
                    tryLeft=!tryLeft;
                    reset();
                }
                return false;
            }
            if(!overview() || map.grid()<0){reset();return false;}
            String state=map.card("card.state",229+dx,269+dy,81,35);
            String timer=map.card("card.timer",189+dx,290+dy,100,32);
            if(state.contains("未解锁") || timer.contains(":") || timer.contains("：")){
                reset();return false;
            }
            boolean badge=ready(dx,dy);
            if(state.contains("空闲")){
                // A missed reward popup can leave the same card as an entrance to the recipe page.
                candidateSince=-1;rails.reset();item.reset();
                if(badge){idleSince=-1;return false;}
                if(idleSince<0)idleSince=captured;
                return captured-idleSince>=500;
            }
            idleSince=-1;
            int x=map.grid()+dx,y=map.cardOffset()+dy;
            boolean complete=badge || rails.observe(frame,x,y,frameId,captured)
                    || item.observe(frame,x,y,map.card("card.product",160+dx,205+dy,207,24),timer,frameId,captured);
            if(!complete){candidateSince=-1;return false;}
            if(stable()){
                if(pressPending(Send.CLAIM,anchoredX(269+dx,map.grid(),false),260+dy+map.cardOffset()))
                    host.progress(Main.DEPT[currentDept]+" · 产物仍可领取，已再次点击领取");
                reset();
            }
            return false;
        }
    }
    private String claim(int dept,int x,int y)throws Exception{
        host.progress(Main.DEPT[dept]+" · 正在领取产物");
        send(Send.CLAIM,anchoredX(x,map.grid(),false),y+map.cardOffset());
        await(Target.CLAIM,"领取反馈",TRANSACTION_MS,this::reward);
        confirm(Send.CLAIM);
        stationProgress="已领取";
        rememberItem(dept,"");
        await(Target.DISMISS,"奖励关闭并返回总览",PAGE_MS,()->!reward() && overview());
        host.progress(Main.DEPT[dept]+" · 领取成功，已返回总览");
        return "已领取";
    }
    private void checkLaunchNetwork()throws Exception{
        int dx=middle();
        String message=readRegion("launch.network",450+dx,269,380,42,0);
        if(!message.contains("网络异常") || !message.contains("重试"))return;
        if(!readRegion("launch.retry",594+dx,476,112,38,0).contains("确定"))return;
        int x=ocr.wordCenter("确定");
        if(x<0)return;
        observed="游戏启动网络异常";
        try{host.confirmReconnect(host.nativeMode()?x:area.x(x),area.y(495));}
        catch(FrameChanged ignored){unknownFrame=stamp[0];}
    }
    // Optional read-only navigation. Never enter the station recovery or reconnect loops.
    private boolean nextBalanceFrame(long until)throws Exception{
        long previous=stamp[0];
        while(SystemClock.elapsedRealtime()<until){
            Thread.sleep(240);
            grab(until,true);
            if(stamp[0]!=previous)return true;
        }
        return false;
    }
    private boolean visitDepartment()throws Exception{
        anchoredTap(28,31,map.left(),false);
        long until=SystemClock.elapsedRealtime()+5000;
        int entry=-1;
        while(nextBalanceFrame(until)){
            entry=map.departmentEntry();
            if(entry>=0)break;
        }
        if(entry<0)return false;
        tap(entry,666);

        HaffBalance.Observer reading=new HaffBalance.Observer(prefs,host.activeEntry);
        until=SystemClock.elapsedRealtime()+5000;
        while(nextBalanceFrame(until)){
            if(!map.departmentPage())continue;
            boolean saved=reading.sample(frame,ocr,stamp[0],stamp[1]);
            if(!saved && SystemClock.elapsedRealtime()+240<until)continue;
            // Even on OCR failure, return once if this fresh frame is the department page.
            anchoredTap(28,31,map.left(),false);
            long backUntil=SystemClock.elapsedRealtime()+5000;
            while(nextBalanceFrame(backUntil))if(map.lobby()>=0)return saved;
            break;
        }
        return false;
    }
    private void finishBalance()throws InterruptedException{
        try{
            if(visitDepartment())return;
        }catch(InterruptedException cancelled){
            throw cancelled;
        }catch(Exception unavailable){
            // The original task is already complete.
        }
        host.progress("哈夫币识别失败");
    }
    String run(boolean inspectOnly,boolean flowTest)throws Exception{
        if(Diagnostics.enabled())Diagnostics.event("collect.start inspect="+inspectOnly+" flowTest="+flowTest);
        readOnly=inspectOnly || flowTest;
        StringBuilder report=new StringBuilder();
        String department="";
        try{
            host.progress("正在检测游戏画面");
            refresh();
            if(host.waitForGame){
                host.waitForGame=false;
                launching=true;
                expected="游戏加载";
                long loadingSince=android.os.SystemClock.elapsedRealtime();
                long nextReport=loadingSince;
                while(scene().page==Page.UNKNOWN){
                    checkWarehouse();
                    checkLaunchNetwork();
                    long now=android.os.SystemClock.elapsedRealtime();
                    if(now-loadingSince>=150_000)throw new IOException("游戏加载超时 · "+observed);
                    if(now>=nextReport){
                        host.progress(("游戏启动网络异常".equals(observed)?observed:"等待游戏加载")+" · 已等待 "+((now-loadingSince)/1000)+" 秒");
                        nextReport=now+15_000;
                    }
                    Thread.sleep(1000);refresh();
                }
                launching=false;
            }
            enterOverview();
            if(flowTest){
                finishBalance();
                return "流程测试成功 · 已确认特勤处制造总览";
            }
            for(int i=0;i<Main.DEPT.length;i++){
                department=Main.DEPT[i];
                host.progress("正在检查"+department);
                stationProgress=null;
                startedIncome=null;
                currentDept=i;
                guard=new FlowRecovery.Guard();
                while(true){
                    try{
                        String result=scanStation(i,readOnly);
                        host.progress(result);
                        report.append(result).append("\n");
                        break;
                    }catch(Deferred local){
                        if(guard.pending!=null)throw local;
                        returnToOverview(i);
                        host.checkTaskCancellation();
                        String state=(stationProgress==null?"":stationProgress+" · ")+"待复查";
                        prefs.edit().putString("state"+i,state).putLong("end"+i,0).apply();
                        String result=department+" "+state+"（"+local.getMessage()+"）";
                        host.progress(result);
                        report.append(result).append("\n");
                        break;
                    }catch(FrameChanged changed){
                        unknownFrame=stamp[0];
                        interruptOperation(Target.OVERVIEW);
                        if(!guard.retry())throw changed;
                        host.progress("画面已变化，正在重新识别"+department);
                        readConnectedFrame();
                        enterOverview();
                    }catch(Recheck failure){
                        if(!guard.retry())throw new IOException("多次无法恢复"+department+" · 当前为"+observed);
                        host.progress("已识别"+observed+" · 返回总览重新核对"+department);
                        enterOverview();
                    }
                }
            }
            if(!inspectOnly && readOnly)
                return "已暂停：本轮操作结果未确认，其余站点仅查看，下次启动将重新识别四站\n"+report.toString().trim();
            if(inspectOnly)finishBalance();
            return report.toString().trim();
        }catch(InterruptedException cancelled){
            throw cancelled;
        }catch(Exception failure){
            Diagnostics.error("collect",failure);
            failureEpoch=Diagnostics.recording();
            if(failureEpoch>=0)failureFrame=trace.snapshot();
            String detail=failure.getMessage()==null?failure.getClass().getSimpleName():failure.getMessage();
            String reason=department.isEmpty()?detail:department+"："+detail;
            if(stationProgress!=null)report.append(department).append(" ").append(stationProgress).append("\n");
            return "已暂停："+reason+(report.length()==0?"":"\n"+report.toString().trim());
        }finally{
            if(frame!=source)Diagnostics.release(frame);
            trace.release(source);
            host.runOnUiThread(host.desk::refreshStrategy);
        }
    }
    private void interruptOperation(Target target){
        if(!readOnly && guard.dispatched && guard.pending!=null && guard.pending!=Send.BUY){
            readOnly=true;
            host.progress("本轮领取或开工结果未确认，其余站点仅查看");
        }
        guard.interrupted(target);
    }
    private void loadPrices()throws Exception{
        if(host.market.usable(prices))return;
        try{
            prices=host.market.request(MarketGate.Trigger.DEMAND).get();
        }catch(java.util.concurrent.ExecutionException e){
            prices=host.market.peek();
            if(!host.market.usable(prices))throw new IOException(e.getCause().getMessage(),e.getCause());
        }
        host.checkTaskCancellation();
        if(!host.market.usable(prices))throw new IOException("没有有效行情");
        prices.value.cacheNames(prefs);
        host.runOnUiThread(()->{host.desk.marketError="";host.desk.displayMarket();});
    }
    // Existing installations may have saved recipes but no level metadata yet.
    private void ensureLevelCache(int dept)throws InterruptedException{
        if(triedLevelCache || prefs.contains(StationLevel.tier(dept,1)))return;
        triedLevelCache=true;
        try{loadPrices();}
        catch(InterruptedException cancelled){throw cancelled;}
        catch(Exception unavailable){host.progress("配方等级暂不可用，将核对游戏内按钮");}
        host.checkTaskCancellation();
    }
    private String scanStation(int i,boolean inspectOnly)throws Exception{
        int dx=(i%2)*258,dy=(i/2)*270;
        // The lock label replaces both the level and the central idle caption.
        // A missing level alone is never evidence that a station is locked.
        Completion completion=new Completion();
        ProductEvidence product=new ProductEvidence();
        boolean[] locked={false};
        long[] lockFrame={-1};
        int previousLevel=StationLevel.current(prefs,i);
        StationLevel.Reading reading=new StationLevel.Reading(previousLevel);
        await(Target.OVERVIEW,Main.DEPT[i]+"状态",PAGE_MS,()->{
            if(!overview()){completion.reset();product.reset();lockFrame[0]=-1;return false;}
            boolean badge=ready(dx,dy);
            if(!badge){
                String caption=map.card("card.state",229+dx,269+dy,81,35);
                if(!caption.contains("空闲")){
                    String timer=map.card("card.timer",189+dx,290+dy,100,32);
                    if(caption.contains("未解锁") || map.card("card.lock",204+dx,159+dy,60,26).contains("未解锁")){
                        if(!CLOCK.matcher(timer).find()){
                            if(lockFrame[0]==-1)lockFrame[0]=stamp[0];
                            locked[0]=lockFrame[0]!=stamp[0];
                            return locked[0];
                        }
                    }
                    lockFrame[0]=-1;
                    if(!CLOCK.matcher(timer).find()){
                        if(timer.contains(":") || timer.contains("：") || map.grid()<0){
                            completion.reset();
                            product.reset();
                            return false;
                        }
                        int x=map.grid()+dx,y=map.cardOffset()+dy;
                        if(completion.observe(frame,x,y,stamp[0],SystemClock.elapsedRealtime())){
                            product.reset();
                        }else if(!product.observe(frame,x,y,map.card("card.product",160+dx,205+dy,207,24),
                                timer,stamp[0],stamp[1]))return false;
                        return reading.accept(map.card("card.level",204+dx,161+dy,74,33));
                    }
                }
            }
            completion.reset();
            product.reset();
            return reading.accept(map.card("card.level",204+dx,161+dy,74,33));
        });
        if(locked[0]){
            host.checkTaskCancellation();
            prefs.edit().putString("state"+i,"未解锁").putLong("end"+i,0)
                    .remove(StationStatus.itemKey(host.activePackage,i)).apply();
            return Main.DEPT[i]+" 未解锁";
        }
        host.checkTaskCancellation();
        int selectedLevel=reading.level;
        if(selectedLevel!=previousLevel){
            StationLevel.choose(prefs,host.activePackage,i,selectedLevel);
            host.progress(Main.DEPT[i]+" · 等级已校正 Lv."+previousLevel+" → Lv."+selectedLevel);
            host.runOnUiThread(host.desk::refreshStrategy);
        }
        String state;
        if(completion.confirmed || product.confirmed || ready(dx,dy)){
            if(product.confirmed)host.progress(Main.DEPT[i]+" · 连续至少5帧、2秒确认同一物品且无倒计时");
            if(completion.confirmed)host.progress(Main.DEPT[i]+" · 未见角标，多帧确认完成边框");
            rememberItem(i,overviewItem(dx,dy,true));
            state=inspectOnly || !guard.canClaim()?"待领取":claim(i,269+dx,260+dy);
        }
        else if(map.card("card.state",229+dx,269+dy,81,35).contains("空闲")){
            rememberItem(i,"");
            state="已领取".equals(stationProgress)?"已领取":"空闲";
            if(guard.skipCraft && (guard.sent(Send.START) || guard.sent(Send.BUY)))state+="，制造待复查";
        }
        else {
            String time=map.card("card.timer",189+dx,290+dy,100,32);
            if(!CLOCK.matcher(time).find())throw new IOException("部门状态未确认");
            state="制造中 "+time;
            rememberItem(i,overviewItem(dx,dy,false));
        }
        String preset=prefs.getString("manufacturingPreset","");
        String recipe=prefs.getString("recipe"+i,"");
        boolean ranked=preset.equals("联机最高时薪") || recipe.equals("最高时薪");
        boolean legacyQueue=recipe.equals("自定义队列");

        if(ranked && recipe.isEmpty())recipe="最高时薪";
        boolean idle=state.equals("空闲") || state.equals("已领取");
        boolean planned=!recipe.isEmpty() && !recipe.equals(Production.NONE);
        if(idle && planned && !ranked && !legacyQueue && selectedLevel<3){
            ensureLevelCache(i);
            if(!StationLevel.allowed(prefs,i,selectedLevel,recipe)){
                levelSkip(i,recipe);
                return inspectOnly?Main.DEPT[i]+" · "+recipe+" 未解锁":StationLevel.skipMessage(Main.DEPT[i],recipe);
            }
        }
        if(!inspectOnly && planned && idle && !guard.skipCraft && !guard.sent(Send.START)){
            await(Target.IDLE,Main.DEPT[i]+"空闲",PAGE_MS,()->overview() && map.card("card.state",229+dx,269+dy,81,35).contains("空闲"));
            if(ranked || legacyQueue){
                LinkedHashSet<String> candidates=new LinkedHashSet<>();
                if(legacyQueue){
                    String queue=prefs.getString("queue"+i,"");
                    for(String candidate:queue.split("\n"))if(!candidate.trim().isEmpty())candidates.add(candidate.trim());
                    state=candidates.isEmpty()?"队列为空":"无可用队列配方";
                }else{
                    try{loadPrices();}
                    catch(InterruptedException | java.util.concurrent.CancellationException cancelled){throw cancelled;}
                    catch(Exception error){throw new Deferred("收益快照不可用，本站未制造");}
                    candidates.addAll(prices.value.candidates(i,selectedLevel));
                    state="无可用收益配方";
                }
                List<String> usable=RecipeAccess.remaining(prefs,host.activePackage,selectedLevel,i,candidates);
                for(String candidate:usable){
                    if(ranked && !host.market.usable(prices)){state="行情已变化，已跳过补料";break;}
                    state=craft(i,dx,dy,candidate,recipe,ranked);
                    if(StationLevel.LOCKED.equals(state)){
                        host.progress(candidate+" 等级不足，继续检查下一配方");
                        continue;
                    }
                    host.checkTaskCancellation();
                    if(state.endsWith(" · "+RecipeAccess.BLOCKED)){
                        RecipeAccess.exclude(prefs,host.activePackage,selectedLevel,i,candidate);
                        host.progress(candidate+" 无法制造，继续检查下一配方");
                        host.runOnUiThread(host.desk::refreshStrategy);
                        state=legacyQueue?"无可用队列配方":"无可用收益配方";
                    }
                    else if(!state.endsWith("列表中未识别到配方") && !state.endsWith("材料不足") && !state.endsWith("已跳过补料") && !state.contains(OVER_BUDGET))break;
                }
            }else{
                boolean excluded=RecipeAccess.blocked(prefs,host.activePackage,selectedLevel,i,recipe);
                if(!excluded){
                    state=craft(i,dx,dy,recipe,recipe,false);
                    if(StationLevel.LOCKED.equals(state))return StationLevel.skipMessage(Main.DEPT[i],recipe);
                    host.checkTaskCancellation();
                    if(state.endsWith(" · "+RecipeAccess.BLOCKED)){
                        RecipeAccess.exclude(prefs,host.activePackage,selectedLevel,i,recipe);
                        excluded=true;
                    }
                }
                if(excluded){
                    host.progress(Main.DEPT[i]+" · "+recipe+" 无法制造");
                    state="空闲"; // Render the reason from the exclusion so resetting clears it immediately.
                }
            }
        }
        String time=state.startsWith("制造中 ")?state.substring(4):"";
        if(state.endsWith("已开始制造")){
            await(Target.PROGRESS,"总览更新制造倒计时",PAGE_MS,()->overview() && CLOCK.matcher(map.card("card.timer",189+dx,290+dy,100,32)).find());
            time=map.card("card.timer",189+dx,290+dy,100,32);
        }
        java.util.regex.Matcher clock=CLOCK.matcher(time);
        long end=0;
        if(clock.find())end=System.currentTimeMillis()+1000L*(Integer.parseInt(clock.group(1))*3600+Integer.parseInt(clock.group(2))*60+Integer.parseInt(clock.group(3)));
        host.checkTaskCancellation();
        SharedPreferences.Editor edit=prefs.edit().putLong("end"+i,end)
                .putString("state"+i,state.contains(" · ")?state.substring(state.indexOf(" · ")+3):state);
        BatchIncome.record(prefs,edit,host.activePackage,i,end,startedIncome);
        edit.apply();
        return Main.DEPT[i]+" "+state;
    }
}
