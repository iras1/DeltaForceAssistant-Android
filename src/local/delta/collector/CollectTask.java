package local.delta.collector;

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
    private final SharedPreferences prefs;
    private Bitmap frame;
    Bitmap failureFrame;
    private final StationBudget budget;
    private MarketGate.Snapshot<ProfitPlan> prices;
    private boolean triedLevelCache;
    private final EventNotice events;
    CollectTask(Main host,LineReader ocr) throws IOException {
        this.host=host;this.ocr=ocr;this.prefs=host.getPreferences(0);
        budget=new StationBudget(prefs);
        events=new EventNotice(host.getAssets());
    }

    private void rememberItem(int dept,String name)throws InterruptedException{
        host.checkTaskCancellation();
        prefs.edit().putString(StationStatus.itemKey(host.activePackage,dept),name).apply();
    }
    private String overviewItem(int dx,int dy,boolean completed)throws Exception{
        // The completed badge overlaps the upper-right corner of the product card.
        String name=read(160+dx,205+dy,completed?207:228,24).trim();
        return name.isEmpty()?"名称待识别":name;
    }


    private boolean scanning, purchaseSent;
    private String unconfirmedAction, stationProgress;
    private static final long PAGE_MS=15_000, TRANSACTION_MS=30_000;
    private static final java.util.regex.Pattern CLOCK=java.util.regex.Pattern.compile(
            "(\\d{1,3})[:：]([0-5]\\d)[:：]([0-5]\\d)");
    private interface FrameCondition {
        boolean matches() throws Exception;
    }

    // Poll the result of a single action. A delayed response must never replay the action.
    private void await(String step,long timeout,FrameCondition condition)throws Exception{
        long start=SystemClock.elapsedRealtime();
        Diagnostics.step("wait.begin",step);
        long nextReport=start+3000;
        int interval=180;
        while(true){
            host.checkTaskCancellation();
            Thread.sleep(interval);
            refresh();
            checkWarehouse();
            long now=SystemClock.elapsedRealtime();
            if(condition.matches()){
                if(Diagnostics.enabled())Diagnostics.event("wait.ok ms="+(now-start));
                if(now-start>=3000)host.progress(step+"已确认 · 等待 "+(now-start)/1000+" 秒");
                return;
            }
            if(now-start>=timeout)throw new IOException("等待"+step+"超时（"+(now-start)/1000+" 秒）");
            if(now>=nextReport){
                host.progress("等待"+step+" · 已等待 "+(now-start)/1000+" 秒，正在重新识别");
                nextReport=now+5000;
            }
            interval=now-start<2000?200:450;
        }
    }

    private boolean stationPage(int dept)throws Exception{
        return read(49,12,155,44).contains(Main.DEPT[dept]);
    }
    private boolean priceSheet()throws Exception{
        return read(76,54,260,51).contains("补齐");
    }
    private boolean sameRecipe(String item)throws Exception{
        String expected=normalize(item);
        if(normalize(read(488,124,310,40)).contains(expected))return true;
        // Exclude the quality diamond and the list icon beside short recipe titles.
        int width=Math.min(300,16+item.codePoints().map(c->c<128?17:24).sum());
        return normalize(read(521,132,width,31)).contains(expected);
    }
    private boolean recipeReady(String item)throws Exception{
        if(!sameRecipe(item))return false;
        String action=manufactureAction();
        return StationLevel.lockedAction(action) || canManufacture(action) || action.contains("补齐") || RecipeAccess.restricted(action);
    }
    private static final class LeftStation extends IOException {}
    private boolean inLobby() throws Exception {
        return read(528,642,100,50).contains("特勤处");
    }
    private boolean modeSelection() throws Exception {
        return read(27,612,270,75).contains("前往游玩") && read(14,127,330,102).contains("烽火地带");
    }
    private void refresh() throws Exception {
        readConnectedFrame();
        if(scanning && (inLobby() || modeSelection())){
            if(unconfirmedAction!=null)throw new IOException(unconfirmedAction+"结果未确认，已离开特勤处");
            throw new LeftStation();
        }
    }
    private void enterOverview() throws Exception {
        boolean enteredMode=false, closedNotice=false, tappedStation=false;
        boolean previous=false;
        long until=SystemClock.elapsedRealtime()+TRANSACTION_MS;
        long nextReport=SystemClock.elapsedRealtime()+5000;
        do {
            if(overview()){
                host.progress("已进入特勤处 · 制造总览识别成功");
                return;
            }
            boolean notice=!tappedStation && events.visible(frame);
            if(notice){
                if(!closedNotice && previous){
                    host.taskTap(EventNotice.CLOSE_X,EventNotice.CLOSE_Y);
                    host.progress("连续两帧识别到活动关闭键，已点关闭");
                    closedNotice=true;
                    until=SystemClock.elapsedRealtime()+TRANSACTION_MS;
                }
            }else if(inLobby() && !tappedStation){
                host.progress("已进入游戏大厅 · 正在打开特勤处");
                host.taskTap(575,666);
                tappedStation=true;
                until=SystemClock.elapsedRealtime()+TRANSACTION_MS;
            }else if(!enteredMode && !tappedStation && modeSelection()){
                host.progress("已进入游戏 · 正在进入烽火地带");
                host.taskTap(195,650);
                enteredMode=true;
                until=SystemClock.elapsedRealtime()+45_000;
            }
            previous=notice;
            if(SystemClock.elapsedRealtime()>=nextReport){
                host.progress(tappedStation?"等待特勤处制造总览":"等待进入游戏大厅");
                nextReport=SystemClock.elapsedRealtime()+5000;
            }
            Thread.sleep(450);readConnectedFrame();
        }while(android.os.SystemClock.elapsedRealtime()<until);
        if(tappedStation)throw new IOException("已点击大厅特勤处入口，未确认制造总览");
        if(closedNotice)throw new IOException("已点关闭活动公告，未确认大厅入口");
        throw new IOException(enteredMode?"已点前往游玩，未确认大厅入口":"未确认模式选择、大厅或特勤处总览");
    }
    private void readConnectedFrame() throws Exception {
        grab();
        boolean prompt=host.reconnect.visible(frame);
        if(!prompt && !host.reconnect.pending())return;
        long until=android.os.SystemClock.elapsedRealtime()+90000;
        String previous="";
        while(true){
            if(android.os.SystemClock.elapsedRealtime()>=until)throw new IOException("网络尚未恢复，请检查手机网络");
            if(prompt){
                previous="";
                host.confirmReconnect();
            }else{
                String page=recoveryPage();
                if(!page.isEmpty() && page.equals(previous)){
                    host.reconnect.recovered();
                    host.progress("网络重连成功 · "+page);
                    return;
                }
                previous=page;
            }
            Thread.sleep(1000);
            grab();
            prompt=host.reconnect.visible(frame);
        }
    }
    private String recoveryPage() throws Exception {
        if(!scanning && events.visible(frame))return "大厅活动公告";
        if(overview())return "特勤处总览";
        if(read(555,104,177,60).contains("获得奖励"))return "获得奖励";
        if(read(76,54,260,51).contains("补齐"))return "补齐清单";
        String heading=read(49,12,155,44);
        for(String department:Main.DEPT)if(heading.contains(department))return department;
        if(read(528,642,100,50).contains("特勤处"))return "大厅";
        if(read(27,612,270,75).contains("前往游玩"))return "模式选择";
        return "";
    }
    private void grab() throws Exception {
        if(frame!=null)frame.recycle();
        frame=host.taskFrame();
        if(frame==null)throw new IOException("无可用画面");
    }
    private String read(int x,int y,int w,int h)throws Exception{
        host.checkTaskCancellation();
        if(!Diagnostics.enabled())return ocr.read(frame,x,y,w,h);
        long start=SystemClock.elapsedRealtime();
        String value=ocr.read(frame,x,y,w,h);
        Diagnostics.event("ocr region="+x+","+y+","+w+","+h+" ms="+(SystemClock.elapsedRealtime()-start)
                +" chars="+(value==null?0:value.length()));
        return value;
    }
    private String manufactureAction()throws Exception{return read(1056,637,134,47);}
    private static boolean canManufacture(String action){
        return !StationLevel.lockedAction(action) && !RecipeAccess.restricted(action) && !action.contains("补齐") && (action.contains("生产") || action.contains("制造"));
    }
    private static String normalize(String text){return text.replace('．','.').replaceAll("\\s","").toLowerCase(java.util.Locale.ROOT).replaceFirst("^\\.(?=45acp)", "");}
    private List<int[]> listLines(){
        List<int[]> lines=new ArrayList<>();
        int start=-1,last=-1;
        for(int y=134;y<689;y++){
            int hits=0;
            for(int x=113;x<422;x++){
                int pixel=frame.getPixel(x,y);
                if(((pixel>>16)&255)>117 && ((pixel>>8)&255)>117 && (pixel&255)>117)hits++;
            }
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
        final List<Integer> centers=new ArrayList<>();
        final List<String> previous;
        final long started=SystemClock.elapsedRealtime();
        RecipePage(List<String> previous){this.previous=previous;}
        public boolean matches()throws Exception{
            names.clear();
            centers.clear();
            for(int[] line:listLines()){
                String item=read(111,line[0]-3,315,line[1]-line[0]+7);
                if(item.isEmpty())continue;
                names.add(item);
                centers.add((line[0]+line[1])/2);
            }
            // A scroll can take a few frames to move. Confirm an unchanged last page.
            return !names.isEmpty() && (!names.equals(previous) || SystemClock.elapsedRealtime()-started>=1500);
        }
    }
    private String selectedItem;
    private String selectRecipe(String recipe,int activeDept)throws Exception{
        selectedItem=recipe;boolean available=recipe.equals("仅用现有材料");
        java.util.Set<String> tried=new java.util.HashSet<>();
        List<String> previous=null;
        boolean fromTop=read(10,124,115,39).contains("已解锁");
        // Returning from a rejected candidate may reopen the list at its previous offset.
        for(int rewind=0;!fromTop && rewind<6;rewind++){
            host.taskGesture(200,165,200,640,150);
            Thread.sleep(750);
            refresh();
            if(!stationPage(activeDept))throw new IOException("未确认制造页");
            fromTop=read(10,124,115,39).contains("已解锁");
        }
        boolean reachedEnd=false;
        for(int page=0;page<90;page++){
            RecipePage current=new RecipePage(previous);
            await("配方列表加载",PAGE_MS,current);
            if(current.names.equals(previous)){
                // Retry once so a single dropped swipe cannot blacklist the requested recipe.
                host.taskGesture(190,590,190,330,750);
                Thread.sleep(450);
                await("确认配方列表末页",PAGE_MS,current);
                if(current.names.equals(previous)){reachedEnd=page>=2;break;}
            }
            for(int row=0;row<current.names.size();row++){
                String item=current.names.get(row);
                if(available ? item.length()>=2 && tried.add(item) : normalize(item).equals(normalize(recipe))){
                    host.taskTap(200,current.centers.get(row));
                    Thread.sleep(300);
                    await(item+"的详情与制造按钮",PAGE_MS,()->recipeReady(item));
                    if(available){
                        String action=manufactureAction();
                        if(StationLevel.lockedAction(action) || action.contains("补齐") || RecipeAccess.restricted(action))continue;
                        if(!canManufacture(action))throw new IOException("制造按钮未确认 · "+item);
                    }
                    selectedItem=item;
                    return "";
                }
            }
            previous=current.names;
            host.taskGesture(190,590,190,330,750);
            Thread.sleep(450);
        }
        if(!available && fromTop && reachedEnd){
            host.progress(recipe+" · 已解锁列表已查完，未找到该配方");
            return RecipeAccess.BLOCKED;
        }
        return available?"未找到材料齐全的可生产配方":"列表中未识别到配方";
    }
    private String readPrice()throws Exception{
        int left=760,right=510,top=600,bottom=568;
        for(int y=569;y<600;y++)for(int x=525;x<755;x++){
            int p=frame.getPixel(x,y),r=(p>>16)&255,g=(p>>8)&255,b=p&255;
            if(g>125 && g-r>60 && g-b>25){
                left=Math.min(left,x);right=Math.max(right,x);top=Math.min(top,y);bottom=Math.max(bottom,y);
            }
        }
        if(right-left<5 || bottom-top<8)return "";
        return read(left-3,top-3,right-left+7,bottom-top+7).replace(",","").replace("，","");
    }
    private String refill(int dept,boolean ranked)throws Exception{
        if(purchaseSent)throw new IOException("补齐结果未确认，当前配方仍需补料");
        if(budget.limited && budget.left(dept)==0)return "本站本轮预算为 0，已跳过补料";
        if(ranked && !host.market.usable(prices))return "行情已变化，已跳过补料";
        host.progress("材料不足 · 正在打开补齐清单");
        host.taskTap(1110,662);
        await("补齐清单",PAGE_MS,this::priceSheet);
        host.progress("已进入补齐清单 · 等待金额加载并核对报价");
        StableQuote quote=new StableQuote();
        await("补齐金额",TRANSACTION_MS,quote);
        String price=quote.previous;
        if(ranked && !host.market.usable(prices)){
            host.taskTap(1215,85);
            await("关闭补齐清单",PAGE_MS,()->!priceSheet() && sameRecipe(selectedItem));
            return "行情已变化，已跳过补料";
        }
        if(!budget.reserve(dept,Long.parseLong(price))){
            host.taskTap(1215,85);
            await("关闭补齐清单",PAGE_MS,()->!priceSheet() && sameRecipe(selectedItem));
            return "报价 "+price+" 超过本站剩余预算 "+budget.left(dept);
        }
        host.progress("已确认补齐金额 "+price+" · 正在补齐材料");
        purchaseSent=true;
        unconfirmedAction="补齐";
        host.taskTap(640,585);
        await("补齐结果",TRANSACTION_MS,()->!priceSheet() && sameRecipe(selectedItem) && canManufacture(manufactureAction()));
        unconfirmedAction=null;
        host.progress("材料已补齐");
        return "";
    }
    private final class StableQuote implements FrameCondition {
        private String previous="";
        private long since;
        public boolean matches()throws Exception{
            String current=priceSheet()?readPrice():"";
            if(!current.matches("[1-9][0-9]{0,8}")){
                previous="";
                return false;
            }
            if(!current.equals(previous)){
                previous=current;
                since=SystemClock.elapsedRealtime();
                return false;
            }
            return SystemClock.elapsedRealtime()-since>=500;
        }
    }
    private String levelSkip(int dept,String recipe)throws InterruptedException{
        host.checkTaskCancellation();
        StationLevel.markLocked(prefs,host.activePackage,dept,recipe);
        return StationLevel.LOCKED;
    }
    private void returnToOverview(int dept)throws Exception{
        if(!stationPage(dept))await("返回制造页",PAGE_MS,()->stationPage(dept));
        host.taskTap(28,31);
        await("返回制造总览",PAGE_MS,this::overview);
    }
    private String craft(int dept,int dx,int dy,String recipe,String requested,boolean ranked)throws Exception{
        if(!StationLevel.allowed(prefs,dept,StationLevel.current(prefs,dept),recipe))
            return levelSkip(dept,recipe);
        host.progress(Main.DEPT[dept]+" · 正在选择配方 "+recipe);
        host.taskTap(269+dx,260+dy);
        await(Main.DEPT[dept]+"制造页",PAGE_MS,()->stationPage(dept));
        String outcome=selectRecipe(recipe,dept);
        if(outcome.isEmpty()){
            String action=manufactureAction();
            if(StationLevel.lockedAction(action)){
                host.progress("配方等级限制 · "+recipe+" · "+action);
                returnToOverview(dept);
                return levelSkip(dept,recipe);
            }
            if(RecipeAccess.restricted(action)){host.progress("配方限制 · "+recipe+" · "+action);outcome=RecipeAccess.BLOCKED;}
            else if(action.contains("补齐")){outcome=recipe.equals("仅用现有材料")?"材料不足":refill(dept,ranked);action=manufactureAction();}
            if(outcome.isEmpty() && canManufacture(action)){
                host.progress(Main.DEPT[dept]+" · 已核对配方，正在制造 "+selectedItem);
                unconfirmedAction="开工";
                host.taskTap(1110,662);
                await("开工倒计时",TRANSACTION_MS,()->CLOCK.matcher(read(1003,571,242,45)).find());
                unconfirmedAction=null;
                outcome="已开始制造";
                stationProgress=selectedItem+" · "+outcome;
                String produced=recipe.equals("仅用现有材料")?selectedItem:recipe;
                Production.confirmed(prefs,dept,produced,requested);
                host.runOnUiThread(host.desk::productionChanged);
                rememberItem(dept,selectedItem);
            }else if(outcome.isEmpty())throw new IOException("制造按钮未确认 · "+selectedItem);
        }
        returnToOverview(dept);
        return selectedItem+" · "+outcome;
    }
    private void checkWarehouse()throws Exception{
        String notice=read(555,185,168,45);
        if(notice.matches(".*(空间不足|仓库已满|容量不足|空间不够).*"))throw new IOException("仓库空间不足");
        if(notice.contains("无法领取"))throw new IOException("游戏提示无法领取");
    }
    private boolean overview()throws Exception{return read(213,139,110,36).contains("技术中心");}
    private boolean ready(int dx,int dy){
        int count=0;
        for(int y=195+dy;y<216+dy;y++)for(int x=368+dx;x<392+dx;x++){
            int p=frame.getPixel(x,y),r=(p>>16)&255,g=(p>>8)&255,b=p&255;
            if(r>190 && g>150 && r-b>65)count++;
        }
        return count>55;
    }
    private String claim(int dept,int x,int y)throws Exception{
        host.progress(Main.DEPT[dept]+" · 正在领取产物");
        unconfirmedAction="领取";
        host.taskTap(x,y);
        await("领取反馈",TRANSACTION_MS,()->read(555,104,177,60).contains("获得奖励"));
        stationProgress="已领取";
        rememberItem(dept,"");
        host.taskTap(640,676);
        await("奖励关闭并返回总览",PAGE_MS,new FrameCondition(){
            private int dismissAttempts;
            public boolean matches()throws Exception{
                if(!read(555,104,177,60).contains("获得奖励"))return overview();
                if(++dismissAttempts%3==0 && read(552,663,185,39).contains("空白"))host.taskTap(640,681);
                return false;
            }
        });
        unconfirmedAction=null;
        host.progress(Main.DEPT[dept]+" · 领取成功，已返回总览");
        return "已领取";
    }
    String run(boolean inspectOnly,boolean flowTest)throws Exception{
        if(Diagnostics.enabled())Diagnostics.event("collect.start inspect="+inspectOnly+" flowTest="+flowTest);
        StringBuilder report=new StringBuilder();
        String department="";
        try{
            host.progress("正在检测游戏画面");
            refresh();
            if(host.waitForGame){
                host.waitForGame=false;
                long loadingSince=android.os.SystemClock.elapsedRealtime();
                long nextReport=loadingSince;
                while(!overview() && !inLobby() && !modeSelection() && !events.visible(frame)){
                    long now=android.os.SystemClock.elapsedRealtime();
                    if(now-loadingSince>=150_000)break;
                    if(now>=nextReport){
                        host.progress("等待游戏加载 · 已等待 "+((now-loadingSince)/1000)+" 秒");
                        nextReport=now+15_000;
                    }
                    Thread.sleep(1000);refresh();
                }
            }
            enterOverview();
            if(flowTest)return "流程测试成功 · 已确认特勤处制造总览";
            scanning=true;
            for(int i=0;i<Main.DEPT.length;i++){
                department=Main.DEPT[i];
                host.progress("正在检查"+department);
                stationProgress=null;
                purchaseSent=false;
                for(int attempt=0;;attempt++){
                    try{
                        String result=scanStation(i,inspectOnly);
                        host.progress(result);
                        report.append(result).append("\n");
                        break;
                    }catch(LeftStation failure){
                        if(attempt>=2)throw new IOException("多次离开特勤处");
                        host.progress("检测到误退，返回总览重新核对"+Main.DEPT[i]);
                        enterOverview();
                    }
                }
            }
            return report.toString().trim();
        }catch(InterruptedException cancelled){
            throw cancelled;
        }catch(Exception failure){
            Diagnostics.error("collect",failure);
            if(frame!=null && !frame.isRecycled()){failureFrame=frame;frame=null;}
            String detail=failure.getMessage()==null?failure.getClass().getSimpleName():failure.getMessage();
            String reason=department.isEmpty()?detail:department+"："+detail;
            if(stationProgress!=null)report.append(department).append(" ").append(stationProgress).append("\n");
            return "已暂停："+reason+(report.length()==0?"":"\n"+report.toString().trim());
        }finally{
            if(frame!=null)frame.recycle();
            host.runOnUiThread(host.desk::refreshStrategy);
        }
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
        boolean[] locked={false};
        int previousLevel=StationLevel.current(prefs,i);
        StationLevel.Reading reading=new StationLevel.Reading(previousLevel);
        await(Main.DEPT[i]+"状态",PAGE_MS,()->{
            if(!overview())return false;
            if(!ready(dx,dy)){
                String caption=read(229+dx,269+dy,81,35);
                if(!caption.contains("空闲")){
                    if(caption.contains("未解锁") || read(204+dx,159+dy,60,26).contains("未解锁")){
                        locked[0]=true;
                        return true;
                    }
                    if(!CLOCK.matcher(read(189+dx,290+dy,100,32)).find())return false;
                }
            }
            return reading.accept(read(204+dx,161+dy,74,33));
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
        if(ready(dx,dy)){
            rememberItem(i,overviewItem(dx,dy,true));
            state=inspectOnly?"待领取":claim(i,269+dx,260+dy);
        }
        else if(read(229+dx,269+dy,81,35).contains("空闲")){
            rememberItem(i,"");
            state="空闲";
        }
        else {
            String time=read(189+dx,290+dy,100,32);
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
        if(!inspectOnly && planned && idle){
            await(Main.DEPT[i]+"空闲",PAGE_MS,()->overview() && read(229+dx,269+dy,81,35).contains("空闲"));
            if(ranked || legacyQueue){
                LinkedHashSet<String> candidates=new LinkedHashSet<>();
                if(legacyQueue){
                    String queue=prefs.getString("queue"+i,"");
                    for(String candidate:queue.split("\n"))if(!candidate.trim().isEmpty())candidates.add(candidate.trim());
                    state=candidates.isEmpty()?"队列为空":"无可用队列配方";
                }else{
                    try{loadPrices();}
                    catch(InterruptedException cancelled){throw cancelled;}
                    catch(Exception error){throw new IOException("收益快照不可用 · "+error.getMessage(),error);}
                    candidates.addAll(prices.value.candidates(i,selectedLevel));
                    state="无可用收益配方";
                }
                List<String> usable=RecipeAccess.remaining(prefs,host.activePackage,selectedLevel,i,candidates);
                for(String candidate:usable){
                    if(ranked && !host.market.usable(prices)){state="行情已变化，已跳过补料";break;}
                    state=craft(i,dx,dy,candidate,recipe,ranked);
                    if(StationLevel.LOCKED.equals(state))return StationLevel.skipMessage(Main.DEPT[i],candidate);
                    host.checkTaskCancellation();
                    if(state.endsWith(" · "+RecipeAccess.BLOCKED)){
                        RecipeAccess.exclude(prefs,host.activePackage,selectedLevel,i,candidate);
                        host.progress(candidate+" 无法制造，继续检查下一配方");
                        host.runOnUiThread(host.desk::refreshStrategy);
                        state=legacyQueue?"无可用队列配方":"无可用收益配方";
                    }
                    else if(!state.endsWith("列表中未识别到配方") && !state.endsWith("材料不足") && !state.endsWith("已跳过补料") && !state.contains("超过剩余预算"))break;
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
            await("总览更新制造倒计时",PAGE_MS,()->overview() && CLOCK.matcher(read(189+dx,290+dy,100,32)).find());
            time=read(189+dx,290+dy,100,32);
        }
        java.util.regex.Matcher clock=CLOCK.matcher(time);
        long end=0;
        if(clock.find())end=System.currentTimeMillis()+1000L*(Integer.parseInt(clock.group(1))*3600+Integer.parseInt(clock.group(2))*60+Integer.parseInt(clock.group(3)));
        host.checkTaskCancellation();
        host.getPreferences(0).edit().putLong("end"+i,end).putString("state"+i,state.contains(" · ")?state.substring(state.indexOf(" · ")+3):state).apply();
        return Main.DEPT[i]+" "+state;
    }
}
