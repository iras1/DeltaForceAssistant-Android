package local.delta.collector;
import android.graphics.Bitmap;
import android.content.SharedPreferences;
import java.lang.reflect.Proxy;
import java.util.*;

// Only compiled by collector.ps1. Advance a deterministic clock instead of sleeping.
// No Android process, network, credentials, or screen recordings are involved.
class Thread {
    static void sleep(long t){android.os.SystemClock.now+=t;}
}
class Diagnostics {
    static int recording(){return 1;}
    static void release(Bitmap b){if(b!=null)b.recycle();}
    static boolean enabled(){return true;}
    static void step(String label,String s){}
    static void event(String s){}
    static void error(String key,Throwable ex){}
}
class Production {
    static final String SAVED="manufacturingPresets";
    static int confirmed,units;
    static String NONE="不进行制造";
    static void confirmed(SharedPreferences p,int i,String item,String requested,int quantity,Long net){
        Main m=Main.active;
        if(m.market!=null && !Long.valueOf(600000L).equals(net))throw new AssertionError("wrong opening profit");
        if(i!=m.dept || !item.equals(m.item) || !requested.equals(m.fields.get("recipe"+m.dept)))
            throw new AssertionError("wrong station or queue confirmation");
        confirmed++;units+=quantity;
    }
}
class EventNotice {
    EventNotice(Object unused){}
    ImageSearch.Hit find(Bitmap b){
        switch(b.page){
            case "REQUOTE":return new ImageSearch.Hit(1216,85,960);
            case "CONFIRM":case "OTHER_MODE":case "NO_BORDER":return new ImageSearch.Hit(1077,98,949);
            case "SHEET":case "BLANK_SHEET":return new ImageSearch.Hit(1103-Bitmap.off,129,912);
            case "AD":return new ImageSearch.Hit(800+Bitmap.off,471,990);
            case "MULTI":return ImageSearch.Hit.AMBIGUOUS;
            case "JITTER":return new ImageSearch.Hit(1099,Main.active.frame%2==0?48:199,940);
        }
        return ImageSearch.Hit.NONE;
    }
}
class LineReader {
    int wordCenter(String word){
        if(word.equals("前往游玩"))return 195+Bitmap.off;
        if(word.equals("生产")||word.equals("制造")||word.equals("补齐"))return 1115-Bitmap.off;
        return 61+word.length()*14+Bitmap.off;
    }
    String read(Bitmap b,int x,int y,int w,int h){
        Main m=Main.active;
        int i=m.dept,off=Bitmap.off,cx=i%2*258,cy=i/2*270;
        String p=b.page,s=m.scenario;
        if(p.equals("UNKNOWN"))return "";
        if(x==555&&y==104&&p.equals("REWARD"))return "获得奖励";
        if(x==552&&p.equals("REWARD"))return "点击空白跳过";
        if(p.equals("MODE")){
            if(y==612&&Math.abs(x-27-off)<32)return "▶前往游玩◇";
            if(y==127&&Math.abs(x-14-off)<32)return "烽火地带(开放)";
            return "";
        }
        if(p.equals("LOBBY"))return y==646&&x==533+off?"★特勤处·活动":"";
        if(p.equals("AD")&&y==54){
            m.adTitleChecks++;
            return "一键补齐清单"; // unrelated ad text, skipped after a known entry action
        }
        if(p.equals("SHEET")){
            if(y==54)return "【补齐清单】";
            if(x==523){
                m.quotes++;
                if(s.equals("quoteBlur") && m.quotes==1)return "";
                return s.equals("badQuote")?"100?":"100";
            }
        }
        if(p.equals("HOME") || p.equals("PROGRESS")){
            if(x==42&&y==12)return "特勤处";
            if(x==205+off&&y==133)return "技术中心";
            if(x==463+off&&y==133)return "工作台";
            if((x==204+off || x==462+off) && (y==161 || y==431))return "3";
            if((x==229+off || x==487+off) && (y==269 || y==539))return x==229+cx+off&&y==269+cy&&p.equals("PROGRESS")?"":"空闲";
            if(x==189+cx+off && y==290+cy && p.equals("PROGRESS"))return "01:02:03";
            if(x==160+cx+off && y==205+cy)return "◆"+m.item+" × 150";
            return "";
        }
        if(p.equals("REWARD")||p.equals("AD")||p.equals("MULTI")||p.equals("JITTER")||p.equals("BLANK_SHEET"))return "";
        if(x==42&&y==12){
            if(p.equals("OTHER"))return Main.DEPT[(i+1)%4];
            if(p.equals("CONFLICT"))return Main.DEPT[i]+Main.DEPT[(i+1)%4];
            m.headings++;
            return "◆"+Main.DEPT[i]+" Lv.3";
        }
        if(x==10+off)return s.equals("rewind")?"":"已解锁";
        if(x==111+off || x==113+off){
            m.rows++;
            if(p.equals("DELAYED")||p.equals("NOVISIBLE"))return "";
            if(p.equals("LIST") && (s.equals("scroll") || s.equals("rewind")))return "其他物品";
            if(s.equals("available")&&y<250)return "其他物品";
            if(s.equals("variant")||s.equals("ambigVariant"))return "RAZOR";
            if(s.equals("mixedRows"))return y<250?m.item+"A1":m.item;
            if(s.equals("batch"))return "◆4.6×30mm APSX";
            if(s.equals("unlistedPrefix"))return m.item+"X";
            if(s.equals("wrongSelected") && m.choices>0)return "其他物品";
            return m.item;
        }
        if(x==488+off||x==521+off||x==488||x==521||x==518+off||x==501+off){
            if(p.equals("LIST"))return s.equals("preselected")?"其他物品":"";
            if(s.equals("wrongDetail")||p.equals("WRONGAFTER"))return "其他物品";
            if(s.equals("longer"))return m.item+"高级型";
            if(s.equals("variant"))return "RAZOR";
            if(s.equals("batch"))return "◆ 4．6x30mm AP SX × 150 ≡";
            if(s.equals("wrongAmmo"))return "4.6x30mm FMJ SX ×150";
            if(s.equals("mixedDetail") && x==501+off)return m.item+"A1 ×150";
            if(s.equals("narrow"))return w==310?"部分标题":"◆"+m.item;
            if(s.equals("unitsDisagree"))return m.item+(x==501+off?"*150":"*15");
            if(s.equals("afterChange"))return m.item+(m.paid==0?"*150":"*15");
            if(s.equals("newRecipe"))return m.item+"*4";
            if(s.equals("mixedRows"))return m.item+" ×150";
            if(s.equals("available") && m.choices==1)return "其他物品";
            return m.item;
        }
        if(y==637){
            if(p.equals("MAKING"))return s.equals("timerOnly")?"":"中止制造";
            if(p.equals("LIST"))return s.equals("preselected")?"生产":"";
            if(p.equals("RESTRICT"))return "前往查看";
            if(p.equals("LOCK"))return "等级2解锁";
            if(p.equals("REFILL"))return s.equals("batch")?"【一键补齐材料】":"一键补齐";
            if(p.equals("START")){
                if(s.equals("batch"))return "▶立即生产(1)";
                if(s.equals("noBorder"))return x==822?"◇立即制造":"制造";
                if(s.equals("negative"))return "暂不可补齐";
                if(s.equals("ambigAction"))return "补齐后生产";
                if(s.equals("startStopped"))return "中止制造(1)";
                if(s.equals("doubleAction"))return "制造制造";
            }
            if(p.equals("START")||p.equals("WRONGAFTER"))return "生产";
        }
        if(y==571)return p.equals("MAKING")?"剩余时间：01:02:03":"12:00:00";
        return "";
    }
}
class Main {
    int hiddenFrames,refused;boolean obscure,blocked;
    void paymentPrivacy(boolean active){}
    boolean hasGameSecret(){return false;}
    int fillGameEditor(){throw new AssertionError("unexpected editor");}
    boolean nativeMode(){return false;}
    static final String[] DEPT=FlowRecovery.STATIONS;
    String activePackage="game",activeEntry="game/Launcher";
    boolean waitForGame;
    Map<String,Object> fields=new HashMap<>();
    SharedPreferences prefs=(SharedPreferences)Proxy.newProxyInstance(Main.class.getClassLoader(),
            new Class[]{SharedPreferences.class,SharedPreferences.Editor.class},(proxy,m,a)->{
                String method=m.getName();
                if(method.equals("contains"))return fields.containsKey(a[0]);
                if(method.equals("getAll"))return new HashMap<>(fields);
                if(method.startsWith("get"))return fields.getOrDefault(a[0],a[1]);
                if(method.equals("edit"))return proxy;
                if(method.startsWith("put")){fields.put((String)a[0],a[1]);return proxy;}
                if(method.equals("remove")){fields.remove(a[0]);return proxy;}
                if(method.equals("commit"))return true;
                if(method.equals("apply"))return null;
                throw new UnsupportedOperationException(method);
            });
    SharedPreferences getPreferences(int x){return prefs;}
    boolean matchesProfile(SharedPreferences candidate){return candidate==prefs && this==active;}
    Object getAssets(){return null;}
    List<List<String>> recipeCatalog(){
        if(!scenario.equals("available"))throw new AssertionError("known target queried the catalog");
        return Collections.nCopies(4,Arrays.asList("测试配方","测试配方高级型","4.6x30mm AP SX",
                "4.6x30mm FMJ SX","5.56x45mm M855","5.56x45mm M855A1"));
    }
    MarketGate<ProfitPlan> market;
    Main desk=this,reconnect=this;
    String marketError="";
    void displayMarket(){}
    void productionChanged(){}
    void refreshStrategy(){}
    void runOnUiThread(Runnable a){a.run();}
    ImageSearch.Hit find(Bitmap b){
        return b.page.equals("RECONNECT")?new ImageSearch.Hit(742,525,990):ImageSearch.Hit.NONE;
    }
    boolean pending(){return pendingReconnect;}
    boolean pendingReconnect;
    void recovered(){pendingReconnect=false;}
    void confirmReconnect(int x,int y)throws Exception{if(x!=742||y!=525)throw new AssertionError("reconnect center");pendingReconnect=true;page="HOME";}
    void checkTaskCancellation()throws InterruptedException{if(scenario.equals("cancelUnknown") && frame>=2)throw new InterruptedException();}
    int stalls;
    void reportStall(TaskTrace t,int e,Bitmap b,String s){if(b==null||e<0)throw new AssertionError("stall");stalls++;Diagnostics.release(b);}
    static Main active;
    String page,scenario,item="测试配方";
    int opens,choices,paid,orders,actions,swipes,adTitleChecks,headings,rows,quotes,closed,dept;
    long frame,created;
    String last;
    List<String> steps=new ArrayList<>();
    void progress(String s){steps.add(s);}
    Main(String scenario,int dept){
        active=this;
        this.scenario=scenario;this.dept=dept;
        switch(scenario){
            case "viaMode":page="MODE";break;
            case "viaLobby":page="LOBBY";break;
            case "jitter":page="JITTER";break;
            case "multiple":page="MULTI";break;
            case "reconnect":page="RECONNECT";break;
            default:page="HOME";
        }
        Bitmap.selected=0;Bitmap.dual=scenario.equals("dualSelection");
        Bitmap.two=scenario.equals("duplicate") || scenario.equals("available") || scenario.equals("mixedRows");
        if(scenario.equals("batch") || scenario.equals("wrongAmmo"))item="4.6x30mm AP SX";
        if(scenario.startsWith("mixed"))item="5.56x45mm M855";
        if(scenario.equals("newRecipe"))item="AB7X";
        Production.confirmed=0;Production.units=0;
        if(scenario.contains("ariant")){
            item="RAZ0R";
            Set<String> names=new HashSet<>();names.add(item);
            if(scenario.equals("ambigVariant"))names.add("RAZOR");
            fields.put("marketRecipes:"+dept,names);
        }
        fields.put("recipe"+dept,scenario.equals("available")?"仅用现有材料":scenario.equals("queue")?"自定义队列":item);
        fields.put("queue"+dept,item+"\n备选");
        fields.put("budgetLimited",true);
        fields.put(StationBudget.key(dept),scenario.equals("zero")?0L:scenario.equals("under")?99L:100L);
    }
    boolean rejectRow;
    void taskRecipeScroll(int... a){
        if(scenario.matches("ambigVariant|variant|unlistedPrefix")){swipes++;return;}
        if(!page.equals("LIST") || a[0]-Bitmap.off<185 || a[0]-Bitmap.off>205 || a[2]!=a[0])throw new AssertionError("unexpected scroll "+page+" "+scenario);
        if(scenario.equals("scroll") && !(a[1]==590&&a[3]==330))throw new AssertionError("wrong direction");
        if(scenario.equals("rewind") && !(a[1]==165&&a[3]==640))throw new AssertionError("wrong direction");
        if(++swipes>1)throw new AssertionError("extra gesture");
        page="MOVED";
    }
    Bitmap balanceFrame(long[] stamp,long deadline)throws Exception{return taskFrame(stamp);}
    Bitmap taskFrame(long[] stamp)throws Exception{
        if(++frame>230)throw new AssertionError("loop "+scenario+" "+page);
        if(scenario.equals("delayed")&&page.equals("DELAYED")&&frame-created>13)page="LIST";
        if(scenario.equals("disconnectFocus"))throw new java.io.IOException("控制服务已断开");
        stamp[0]=scenario.equals("staleFocus")?1:frame;
        stamp[1]=android.os.SystemClock.now;
        blocked=hiddenFrames-->0 || (scenario.equals("staleFocus") && frame==1)
                || scenario.equals("cancelUnknown") || scenario.equals("timeoutUnknown")
                || (scenario.equals("recoverFocus") && frame<3);
        return new Bitmap(blocked?"UNKNOWN":page);
    }
    void taskTap(int x,int y)throws CollectTask.FrameChanged{
        if(scenario.equals("recoverFocus") && page.equals("HOME") && x==28+Bitmap.off && y==31){
            actions++;page="UNKNOWN";return;
        }
        if(blocked)throw new AssertionError("input on unknown frame");
        if(rejectRow && page.equals("LIST") && x==200+Bitmap.off && refused==0){
            refused++;hiddenFrames=1;throw new CollectTask.FrameChanged();
        }
        if(scenario.equals("refusedStart") && page.equals("START") && x==1110-Bitmap.off){
            refused++;hiddenFrames=3;page="HOME";
            throw new CollectTask.FrameChanged();
        }
        int dx=Bitmap.off;
        last=page+" "+x+","+y;
        if(++actions>15)throw new AssertionError("too many actions");
        if(page.equals("MODE")&&x==195+dx&&y==650){page="AD";return;}
        if(page.equals("LOBBY")&&x==575+dx&&y==666){page="AD";return;}
        if(page.equals("AD")&&x==800+dx&&y==471){closed++;page="HOME";return;}
        if(page.equals("HOME")&&x==269+dept%2*258+dx&&y==260+dept/2*270){
            if(++opens>(scenario.equals("wrong")?3:1))throw new AssertionError("station reentered "+scenario);
            created=frame;
            switch(scenario){
                case "busy":case "timerOnly":page="MAKING";break;
                case "wrong":page="OTHER";break;
                case "conflict":page="CONFLICT";break;
                case "loading":page="NOVISIBLE";break;
                case "delayed":page="DELAYED";break;
                case "cover":page="MULTI";break;
                default:page="LIST";
            }
            return;
        }
        if((page.equals("LIST")||page.equals("MOVED")||page.equals("REFILL"))&&x==200+dx){
            int expectedY=scenario.equals("mixedRows") || (scenario.equals("available")&&choices>0)?303:201;
            if(y!=expectedY)throw new AssertionError("mis-click "+last);
            choices++;
            Bitmap.selected=scenario.equals("lostSelection")?0:y;
            if(scenario.equals("dualSelection"))Bitmap.two=true;
            switch(scenario){
                case "locked":page="LOCK";break;
                case "restricted":page="RESTRICT";break;
                case "batch":case "zero":case "under":case "exact":case "badQuote":case "quoteBlur":case "lostTitle":case "wrongAfter":case "afterChange":page="REFILL";break;
                case "available":page=choices==1?"REFILL":"START";break;
                default:page="START";
            }
            return;
        }
        if(page.equals("REFILL")&&x==1110-dx&&y==662){page=scenario.equals("lostTitle")?"BLANK_SHEET":"SHEET";return;}
        if(page.equals("SHEET")&&x==1103-dx&&y==129){closed++;page="REFILL";return;}
        if(page.equals("SHEET")&&x==640&&y==585){paid++;if(obscure)hiddenFrames=10;page=scenario.equals("wrongAfter")?"WRONGAFTER":"START";return;}
        if(page.equals("START")&&x==1110-dx&&y==662){orders++;if(obscure)hiddenFrames=10;page=scenario.equals("batch")?"PROGRESS":"MAKING";return;}
        if(x==28+dx&&y==31){page=page.equals("MAKING")?"PROGRESS":"HOME";return;}
        throw new AssertionError("unexpected tap "+last+" "+scenario);
    }
}
/** Drive the production collector with the same transitions for all four stations.
 * The fake game only accepts taps on its current targets. Assertions below cover both
 * excessive input and failure to reach a requested operation.
 */
public class CollectorChecks{
    static int n;
    static void test(int dept,int off,String scenario)throws Exception{
        Bitmap.off=off;
        Main m=new Main(scenario,dept);
        CollectTask c=new CollectTask(m,new LineReader(),new TaskTrace());
        String result=c.run(false,false);
        String fail=dept+"/"+off+"/"+scenario+" -> "+result+" page="+m.page+" last="+m.last+" opens="+m.opens+" choices="+m.choices+" swipes="+m.swipes+" paid="+m.paid+" orders="+m.orders+" count="+Production.confirmed+" "+m.steps;
        if(m.paid!=(scenario.matches("batch|exact|wrongAfter|afterChange|quoteBlur")?1:0))throw new AssertionError(fail);
        boolean shouldStart=scenario.matches("empty|scroll|rewind|preselected|delayed|noBorder|noArrow|available|queue|exact|viaMode|viaLobby|reconnect|batch|mixedRows|narrow|newRecipe|unitsDisagree|afterChange|quoteBlur");
        if(Production.units!=(scenario.matches("batch|mixedRows")?150:scenario.equals("newRecipe")?4:0))throw new AssertionError("quantity="+Production.units+" "+fail);
        if(m.orders!=(shouldStart?1:0)||Production.confirmed!=m.orders)throw new AssertionError(fail);
        if(shouldStart&&(result.startsWith("已暂停") || m.opens!=1 || m.choices!=(scenario.equals("available")?2:1)))throw new AssertionError(fail);
        if(scenario.matches("busy|timerOnly|wrong|loading|conflict|duplicate|cover|jitter|multiple|ambigVariant|variant|unlistedPrefix")&&m.choices>0)throw new AssertionError(fail);
        if(scenario.matches("scroll|rewind")&&m.swipes!=1)throw new AssertionError(fail);
        if(scenario.startsWith("via")&&(m.adTitleChecks>0 || m.closed!=1))throw new AssertionError(fail);
        if(scenario.matches("zero|under") && (m.quotes!=1 || m.closed!=1 || !result.contains("防具台")
                || !result.contains(scenario.equals("zero")?"预算为 0，已跳过补料":"超过本站剩余预算")))
            throw new AssertionError(fail);
        if(scenario.equals("locked")&&!StationLevel.LOCKED.equals(m.fields.get("state"+dept)))throw new AssertionError(fail);
        if(scenario.equals("restricted")&&!RecipeAccess.blocked(m.prefs,m.activePackage,3,dept,m.item))throw new AssertionError(fail);
        if(scenario.equals("lostTitle")&&m.closed!=0)throw new AssertionError(fail);
        if(scenario.matches("wrongAmmo|mixedDetail|longer")&&!result.contains("详情与目标配方不符"))throw new AssertionError(fail);
        if(scenario.equals("wrongDetail")&&!result.contains("详情与目标配方不符"))throw new AssertionError(fail);
        if(scenario.matches("dualSelection|lostSelection")&&!result.contains("未确认左侧选中行"))throw new AssertionError(fail);
        if(scenario.equals("wrongSelected")&&!result.contains("左侧选中项与目标配方不符"))throw new AssertionError(fail);
        if(scenario.matches("negative|doubleAction|ambigAction")&&!result.contains("未确认制造或补齐按钮"))throw new AssertionError(fail);
        if(scenario.matches("empty|preselected|delayed|noArrow")&&(m.swipes>0||m.rows==0||m.headings==0))throw new AssertionError(fail);
        n++;
    }
    static void separatedSuffix(){
        Bitmap.off=0;Bitmap.selected=201;Bitmap.two=Bitmap.dual=false;Bitmap.split=true;
        RecipeView.Scratch scratch=new RecipeView.Scratch();
        Bitmap image=new Bitmap("START");
        for(Bitmap.dimRails=1;Bitmap.dimRails<=3;Bitmap.dimRails++){
            boolean found=new RecipeView(image,0,(key,x,y,w,h,dx)->"",scratch).selected()!=null;
            if(found!=(Bitmap.dimRails!=3))throw new AssertionError("dim side rails "+Bitmap.dimRails);
        }
        Bitmap.dimRails=0;
        Bitmap.softBottom=true;
        RecipeView view=new RecipeView(image,0,(key,x,y,w,h,dx)->"",scratch);
        RecipeView.Box row=view.selected(),title=view.title();
        if(row==null || row.right<347 || title==null || title.right<744)
            throw new AssertionError("lost suffix after a wide space or rejected a soft lower edge");
        Bitmap.softTop=true;
        if(new RecipeView(image,0,(key,x,y,w,h,dx)->"",scratch).selected()!=null)
            throw new AssertionError("accepted two dim edges");
        Bitmap.split=Bitmap.softTop=Bitmap.softBottom=false;Bitmap.selected=0;
        if(new RecipeView(image,0,(key,x,y,w,h,dx)->"",scratch).selected()!=null)
            throw new AssertionError("selection persisted across frames");
        System.out.println("PASS separated suffixes, soft edges and scratch reuse");
    }
    public static void main(String[] args)throws Exception{
        HaffChecks.run();
        DepartmentChecks.run();
        separatedSuffix();
        SheetRetryChecks.run();
        StartPointChecks.run();
        for(String scenario:new String[]{"staleFocus","disconnectFocus","recoverFocus"}){
            Main host=new Main(scenario,0);
            String result=new CollectTask(host,new LineReader(),new TaskTrace()).run(false,true);
            if(host.actions!=(scenario.equals("recoverFocus")?1:0) || host.paid!=0 || host.orders!=0 ||
                    (scenario.equals("recoverFocus")?(!result.contains("成功") || host.frame<2):
                    !result.contains(scenario.equals("staleFocus")?"新画面":"已断开")))throw new AssertionError(scenario+result);
        }
        Main timeout=new Main("timeoutUnknown",0);
        String result=new CollectTask(timeout,new LineReader(),new TaskTrace()).run(false,true);
        if(!result.contains("未知画面") || timeout.actions!=0)throw new AssertionError(result);
        Main cancel=new Main("cancelUnknown",0);
        try{
            new CollectTask(cancel,new LineReader(),new TaskTrace()).run(false,true);
            throw new AssertionError("not cancelled");
        }catch(InterruptedException expected){if(cancel.actions!=0)throw new AssertionError();}
        Main row=new Main("exact",0);
        row.rejectRow=true;
        result=new CollectTask(row,new LineReader(),new TaskTrace()).run(false,false);
        if(row.refused!=1 || row.orders!=1 || row.paid!=1 || row.swipes!=0)throw new AssertionError(result);
        Main refused=new Main("refusedStart",0);
        result=new CollectTask(refused,new LineReader(),new TaskTrace()).run(false,false);
        if(result.startsWith("已暂停") || refused.refused!=1 || refused.paid!=0 || refused.orders!=0)
            throw new AssertionError("refused start replay "+result);
        Main interrupted=new Main("exact",0);
        interrupted.obscure=true;
        result=new CollectTask(interrupted,new LineReader(),new TaskTrace()).run(false,false);
        if(result.startsWith("已暂停") || interrupted.paid!=1 || interrupted.orders!=1)
            throw new AssertionError("transaction replay "+result);
        System.out.println("PASS stale/unknown, timeout, cancel, disconnect, fresh recovery and single buy/start");
        CompletionChecks.run();
        ColdStartChecks.run();
        PriceChangeChecks.run();
        RefillChecks.run();
        String[] cases={
            "empty","scroll","rewind","preselected","delayed","noBorder","noArrow",
            "available","queue","exact","viaMode","viaLobby","reconnect","variant",
            "locked","restricted","zero","under","busy","timerOnly","wrong","loading",
            "conflict","duplicate","cover","jitter","multiple","ambigVariant",
            "wrongDetail","longer","badQuote","quoteBlur","lostTitle","wrongAfter",
            "batch","wrongAmmo","mixedRows","mixedDetail","narrow","negative","ambigAction","startStopped","doubleAction",
            "unlistedPrefix","newRecipe","lostSelection","dualSelection","wrongSelected","unitsDisagree","afterChange"
        };
        for(int i=0;i<4;i++){
            for(int off:new int[]{0,32,34,60,65,70,90,112})for(String s:cases)test(i,off,s);
            System.out.println("PASS station "+i+": "+cases.length+" scenarios x 8 offsets");
        }
        System.out.println("PASS "+n+" controller replays");
    }
}
