package local.delta.collector;

import android.graphics.Bitmap;
import android.os.SystemClock;

/** The fake game's "paid" counter counts all presses on the list's submit button. */
final class RefillChecks {
    private static class Host extends Main {
        final boolean nativeScreen;
        int paymentStarts,receiptFrames;
        long submitted,submitId;
        Host(boolean nativeScreen,long limit){
            super("exact",0);
            this.nativeScreen=nativeScreen;
            fields.put(StationBudget.key(0),limit);
        }
        @Override boolean nativeMode(){return nativeScreen;}
        @Override void paymentPrivacy(boolean active){if(active)paymentStarts++;}
        @Override void taskTap(int x,int y)throws CollectTask.FrameChanged{
            if(fields.containsKey("unsettled"))throw new AssertionError("persistent operation marker");
            if(page.equals("START") && receiptFrames<7)throw new AssertionError("stale receipt");
            super.taskTap(x,y);
            if(page.equals("START") && paid==1){
                submitted=SystemClock.now;
                submitId=frame;
            }
        }
        @Override Bitmap taskFrame(long[] stamp)throws Exception{
            Bitmap result=super.taskFrame(stamp);
            if(page.equals("START")){
                // Disabled sheet, then old recipe frames, then a fresh result.
                if(++receiptFrames<=4)return new Bitmap("BLANK_SHEET");
                if(receiptFrames==5)stamp[0]=submitId;
                if(receiptFrames==6)stamp[1]=submitted;
            }
            return result;
        }
    }
    private static void nextCandidate(boolean nativeScreen,boolean soldOut)throws Exception{
        Host host=new Host(nativeScreen,soldOut?100:0){
            @Override void taskTap(int x,int y)throws CollectTask.FrameChanged{
                if(page.equals("HOME") && closed==1 && opens==1 && x==269 && y==260){
                    opens++;
                    item="备选";
                    Bitmap.selected=0;
                    page="LIST";
                    return;
                }
                super.taskTap(x,y);
            }
        };
        host.fields.put("recipe0","自定义队列");
        LineReader reader=new LineReader(){
            @Override String read(Bitmap b,int x,int y,int w,int h){
                if(soldOut && host.opens==1 && b.page.equals("SHEET") && x==995 && y==307)return "（已售罄）";
                if(b.page.equals("SHEET") && x==523 && host.opens==2)return "确认";
                return super.read(b,x,y,w,h);
            }
        };
        String result=new CollectTask(host,reader,new TaskTrace()).run(false,false);
        if(host.closed!=1 || host.opens!=2 || host.paid!=1 || host.paymentStarts!=0 || host.orders!=1
                || Production.confirmed!=1 || !result.contains("备选 · 已开始制造") || !result.contains("防具台 空闲"))
            throw new AssertionError(result+" "+host.steps);
    }
    private static void material(boolean nativeScreen,int row,String button,String status,String source,
                                 String timing,boolean skip)throws Exception{
        Host host=new Host(nativeScreen,button.equals("100")?100:0);
        LineReader reader=new LineReader(){
            int reads;
            @Override String read(Bitmap b,int x,int y,int w,int h){
                if(b.page.equals("SHEET")){
                    if(x==523)return button;
                    if(x==995 && y==179+128*row){
                        reads++;
                        if(timing.equals("late") && reads==1 || timing.equals("flash") && reads>1)return "";
                        return status;
                    }
                    if(x==300 && y==197+128*row)return source;
                }
                return super.read(b,x,y,w,h);
            }
        };
        String result=new CollectTask(host,reader,new TaskTrace()).run(false,false);
        int submit=skip?0:1;
        if(host.fields.containsKey("unsettled") || host.closed!=(skip?1:0) || host.paid!=submit || host.orders!=submit || Production.confirmed!=submit
                || host.paymentStarts!=(button.equals("100")?submit:0) || !result.contains("防具台 空闲")
                || skip!=result.contains("第"+(row+1)+"项材料") || skip!=result.contains("已跳过补料")
                || RecipeAccess.blocked(host.prefs,host.activePackage,3,0,host.item))
            throw new AssertionError(row+" "+button+" "+status+" "+source+" "+timing+" "+result);
    }
    private static void replay(boolean nativeScreen,long limit,String label,
                               int presses,int payments,int closes)throws Exception{
        Host host=new Host(nativeScreen,limit);
        LineReader reader=new LineReader(){
            @Override String read(Bitmap b,int x,int y,int w,int h){
                if(b.page.equals("SHEET") && x==523){host.quotes++;return label;}
                return super.read(b,x,y,w,h);
            }
        };
        String result=new CollectTask(host,reader,new TaskTrace()).run(false,false);
        boolean invalid=presses==0 && closes==0;
        if(host.fields.containsKey("unsettled") || (invalid?host.quotes<1:host.quotes!=1) || host.paid!=presses || host.paymentStarts!=payments || host.closed!=closes
                || host.orders!=presses || Production.confirmed!=presses
                || (invalid?!result.contains("补齐确认或报价超时"):!result.contains("防具台 空闲")))
            throw new AssertionError(nativeScreen+"/"+limit+"/"+label+" "+result+" "+host.steps);
    }
    // Presses are not receipts. Simulate a server that ignores several purchase inputs.
    private static void retry(boolean nativeScreen,String mode)throws Exception{
        Bitmap.off=nativeScreen?101:58;
        class DelayedShop extends Main {
            long first,last;
            int reopen;
            DelayedShop(){super("exact",0);}
            @Override boolean nativeMode(){return nativeScreen;}
            @Override Bitmap taskFrame(long[] stamp)throws Exception{
                Bitmap b=super.taskFrame(stamp);
                if(paid>0 && page.equals("SHEET")){
                    if(mode.equals("stale"))stamp[1]=first;
                    if(mode.equals("frozen"))stamp[0]=99;
                    if(mode.equals("cover") && SystemClock.now-first<2400)return new Bitmap("BLANK_SHEET");
                    if(mode.equals("slow") && SystemClock.now-first>=1300){page="START";return new Bitmap(page);}
                }
                return b;
            }
            @Override void taskTap(int x,int y)throws CollectTask.FrameChanged{
                if(page.equals("REFILL") && paid>0)reopen++;
                if(page.equals("SHEET") && y==585){
                    if(mode.equals("refused") && refused==0){refused++;throw new CollectTask.FrameChanged();}
                    if(paid==0)first=SystemClock.now;
                    else if(SystemClock.now-last<1600 || SystemClock.now-first>=60000)
                        throw new AssertionError("retry timing "+mode);
                    last=SystemClock.now;
                    if(mode.equals("cover") && paid>0 && last-first<2900)throw new AssertionError("covered list");
                    if(paid<2 || mode.equals("offline")){
                        paid++;
                        if(mode.equals("missing"))page="REFILL";
                        return;
                    }
                }
                super.taskTap(x,y);
            }
        }
        DelayedShop shop=new DelayedShop();
        shop.fields.put("unsettled","BUY · 0");
        LineReader reader=new LineReader(){
            @Override String read(Bitmap b,int x,int y,int w,int h){
                if(shop.paid>0 && b.page.equals("SHEET") && x==523)return shop.paid==1?"101":"102";
                return super.read(b,x,y,w,h);
            }
        };
        String result=new CollectTask(shop,reader,new TaskTrace()).run(false,false);
        boolean timeout=mode.matches("stale|frozen|offline");
        int count=mode.matches("stale|frozen|slow")?1:3;
        if((mode.equals("offline")?shop.paid<3:shop.paid!=count) || shop.reopen!=(mode.equals("missing")?2:0)
                || shop.orders!=(timeout?0:1) || Production.confirmed!=shop.orders || timeout!=result.contains("超时")
                || !timeout && !result.contains("防具台 空闲") || result.contains("上次操作待确认"))
            throw new AssertionError(mode+"/"+nativeScreen+" paid="+shop.paid+" orders="+shop.orders+" "+result+" "+shop.steps);
    }
    // A first purchase only filled some rows. The next list can contain just the unavailable ones.
    static void partial(boolean nativeScreen,int row,String button,String status,String timing,
                        boolean reopen,boolean queue,MarketGate<ProfitPlan> market)throws Exception{
        Bitmap.off=0;
        Host shop=new Host(nativeScreen,100){
            @Override void taskTap(int x,int y)throws CollectTask.FrameChanged{
                if(page.equals("HOME") && closed==1 && opens==1 && x==269 && y==260){
                    opens++;item="备选";Bitmap.selected=0;page="LIST";return;
                }
                boolean first=page.equals("SHEET") && y==585 && paid==0;
                super.taskTap(x,y);
                if(first)page=reopen?"REFILL":"SHEET";
            }
        };
        shop.market=market;
        if(queue)shop.fields.put("recipe0",market==null?"自定义队列":"最高时薪");
        LineReader reader=new LineReader(){
            int reads;
            @Override String read(Bitmap b,int x,int y,int w,int h){
                if(b.page.equals("SHEET")){
                    if(shop.opens==2 && x==523)return "确认";
                    if(shop.opens==1 && shop.paid>0){
                        if(x==523)return button;
                        boolean source=status.equals("暂无售卖");
                        if(x==(source?300:995) && y==(source?197:179)+128*row){
                            reads++;
                            if(timing.equals("late") && reads==1 || timing.equals("flash") && reads>1)return "";
                            return status;
                        }
                    }
                }
                return super.read(b,x,y,w,h);
            }
        };
        CollectTask task=new CollectTask(shop,reader,new TaskTrace());
        String result=task.run(false,false);
        boolean skip=!timing.equals("flash");
        int started=queue || !skip?1:0;
        if(result.startsWith("已暂停") || !result.contains("防具台 空闲") || task.payment!=null
                || shop.closed!=(skip?1:0) || shop.paid!=1+started || shop.orders!=started
                || shop.paymentStarts!=1 || Production.confirmed!=started || shop.opens!=(queue?2:1)
                || java.util.Collections.frequency(shop.steps,"材料已补齐")!=started
                || queue && !result.contains("备选 · 已开始制造")
                || !queue && skip && !result.contains("第"+(row+1)+"项材料")
                || RecipeAccess.blocked(shop.prefs,shop.activePackage,3,0,"测试配方"))
            throw new AssertionError(status+"/"+row+"/"+button+"/"+timing+" "+result+" "+shop.steps);
    }
    static void run()throws Exception{
        for(boolean nativeScreen:new boolean[]{false,true}){
            for(int row=0;row<3;row++)for(String button:new String[]{"确认","确定","101"})
                for(String status:new String[]{"已售空","已售罄","对局内拾取获得","暂无售卖"})
                    partial(nativeScreen,row,button,status,"stable",true,false,null);
            partial(nativeScreen,0,"确认","已售罄","stable",false,true,null);
            partial(nativeScreen,1,"101","暂无售卖","late",true,true,null);
            partial(nativeScreen,2,"101","已售罄","flash",true,false,null);
            partial(nativeScreen,0,"","仅限局内获取","stable",true,false,null);
        }
        System.out.println("PASS 80 partial refill replays, all rows, inventory/price, queue, transient and late availability");
        for(boolean nativeScreen:new boolean[]{false,true})
            for(String mode:new String[]{"list","missing","refused","cover","slow","stale","frozen","offline"})retry(nativeScreen,mode);
        System.out.println("PASS 16 native/virtual refill retries, repeated shortages, stale/covered lists, timeout and legacy BUY");
        Bitmap.off=0;
        for(boolean nativeScreen:new boolean[]{false,true}){
            nextCandidate(nativeScreen,false);
            nextCandidate(nativeScreen,true);
            for(String button:new String[]{"100","确认","确定"}){
                for(int row=0;row<3;row++){
                    material(nativeScreen,row,button,"（已售罄）","购买途径暂未解锁","stable",true);
                    material(nativeScreen,row,button,"已售空","","stable",true);
                    material(nativeScreen,row,button,"〔对局内拾取获得）","","stable",true);
                    material(nativeScreen,row,button,"","军需处/交易行暂无售卖","stable",true);
                }
                material(nativeScreen,1,button,"已售罄","","late",true);
                material(nativeScreen,1,button,"已售罄","","flash",false);
                material(nativeScreen,0,button,"已售","购买途径暂未解锁","stable",false);
                material(nativeScreen,0,button,"0","前去兑换","stable",false);
            }
            for(String label:new String[]{"确认","确定"}){
                replay(nativeScreen,0,label,1,0,0);
                replay(nativeScreen,100,label,1,0,0);
            }
            replay(nativeScreen,0,"380,247",0,0,1);
            replay(nativeScreen,100,"100",1,1,0);
            replay(nativeScreen,100,"101",0,0,1);
            replay(nativeScreen,380247,"380，247",1,1,0);
            for(String invalid:new String[]{"","0","确认支付","确，认","确认100"})
                replay(nativeScreen,0,invalid,0,0,0);
        }
        System.out.println("PASS 126 refill replays on native and virtual screens");
    }
}
