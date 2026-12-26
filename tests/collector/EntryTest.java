package local.delta.collector;
import static local.delta.collector.EntryFlow.Move.*;
import static local.delta.collector.Pending.Send.*;

/** Virtual monotonic clock. All screen adapters receive the same policy. */
public final class EntryTest {
    private static int count;
    private static void check(boolean v){
        if(!v)throw new AssertionError("entry assertion #"+(count+1));
        count++;
    }
    private static EntryMap.View view(String page,long t,int w,int off){
        boolean target=!"Login Unknown Overview Wait OtherMode Full Error".contains(page);
        return new EntryMap.View(new Round.Frame(t,t,page,"----",new long[4],w,0,0),page,
                target?w/2+off:-1,target?551:-1);
    }
    private static EntryFlow fresh(Round.Mode mode){
        return new EntryFlow(0,mode,(t,ends)->t+1800000);
    }
    private static void action(EntryFlow e,String page,long t,int w,Pending.Send result){
        action(e,page,t,w,result,0);
    }
    private static void action(EntryFlow e,String page,long t,int w,Pending.Send result,int radius){
        check(e.step(t,view(page,t,w,0))==TAP);
        check(e.x==w/2 && e.radius==radius);
        check(!e.relocate(t,view(page,t,w,0)));
        check(e.relocate(t+2,view(page,t+2,w,17)));
        check(e.x==w/2+17 && e.radius==radius);
        e.ack(t+3,result);
    }
    private static void modeChecks(int width)throws Exception{
        Round.Frame frame=view("Unknown",1,width,0).frame;
        EntryMap.Hit miss=new EntryMap.Hit("Unknown",0,0);
        for(String scenario:new String[]{"template","select","ocr","hidden","other","moved","login","partial"}){
            EntryMap.View result=EntryMap.read(frame,(key,params)->{
                if(key.equals("NavFront")){
                    if(scenario.equals("login"))return new EntryMap.Hit("NavLogin",0,0);
                    if(scenario.equals("template") || scenario.equals("partial") || scenario.equals("select"))
                        return new EntryMap.Hit("NavPlay",scenario.equals("select")?450:150,624);
                }
                if(key.equals("NavModeTitle") && scenario.equals("template"))return new EntryMap.Hit("NavWar",0,0);
                if(key.equals("NavOtherCard") && scenario.equals("select"))return new EntryMap.Hit("NavWarCard",0,0);
                if(key.equals("NavModeTitle") && params.contains("threshold")){
                    check(params.contains("[0,0,"+width+",720]"));
                    if(params.contains("NavPlay"))
                        return scenario.equals("moved")?new EntryMap.Hit("NavPlay",900,310):new EntryMap.Hit("NavPlay",148,626);
                    return new EntryMap.Hit("NavWar",140,130);
                }
                if(!key.equals("CraftRead"))return miss;
                if(scenario.equals("template") || scenario.equals("select") || scenario.equals("login"))
                    throw new AssertionError("OCR displaced a known page");
                String text=params.contains(",352,106]")?(scenario.equals("other")?"全面战场":"烽火地带"):
                    (scenario.equals("hidden")?"前往":"前往游玩");
                return new EntryMap.Hit("CraftText",0,0,text);
            });
            if(scenario.equals("template") || scenario.equals("partial"))check(result.is("Play") && result.x==234);
            else if(scenario.equals("select"))check(result.is("Select"));
            else if(scenario.equals("login"))check(result.is("Login"));
            else if(scenario.equals("moved"))check(result.is("Play") && result.x==984 && result.y==333);
            else if(scenario.equals("ocr"))check(result.is("Play") && result.x==232);
            else check(!result.hasTarget());
        }
    }
    private static void observationChecks(int width)throws Exception{
        int[] pixels=new int[width*720];
        Round.Frame f=view("Unknown",10,width,0).frame;
        EntryMap.View empty=EntryMap.observation(f,pixels,(key,args)->{throw new AssertionError("empty frame OCR");});
        check(empty==null);
        int x=width/2+20,y=502;
        for(int v=y-8;v<=y+8;v++)for(int u=x-20;u<=x+20;u++)pixels[v*width+u]=0xff35bb78;
        for(String body:new String[]{"已进入观察期","安全风险，观察期内","网络异常，请重试","安全风险","观察期","是否中止生产",""})
            for(String button:new String[]{"确定","取消","确认",""}){
                EntryMap.View found=EntryMap.observation(f,pixels,(key,params)->
                        new EntryMap.Hit("CraftText",0,0,params.contains(",80,36]")?button:body));
                boolean hit=button.equals("确定") && (body.equals("已进入观察期") || body.equals("安全风险，观察期内"));
                check((found!=null)==hit);
                if(!hit)continue;
                check(found.x==x && found.y==y && found.is("Observation"));
                for(boolean sort:new boolean[]{false,true}){
                    EntryFlow e=fresh(Round.Mode.AUTO);
                    check(e.step(10,found,sort)==TAP && e.x==x && e.y==y);
                    e.ack(11,SENT);
                    check(e.step(12,found,sort)==WAIT);
                    check(e.step(13,view("Play",13,width,0),sort)==TAP && e.x==width/2 && e.y==551);
                    e.ack(14,SENT);
                    check(e.step(15,view("Overview",15,width,0),sort)==READY);
                }
            }
    }
    // Times of a real run: the picture was half a second younger than the tap and took 1.2 seconds to read.
    private static void noticeChecks(){
        EntryFlow e=fresh(Round.Mode.AUTO);
        check(e.step(1074,view("Notice",50,1280,0))==TAP);
        e.ack(1140,SENT);
        check(e.step(2885,view("Notice",1640,1280,0))==WAIT);
        check(e.step(4000,view("Lobby",3000,1280,0))==TAP);
        e=fresh(Round.Mode.AUTO);
        check(e.step(1074,view("Notice",50,1280,0))==TAP);
        e.ack(1140,SENT);
        check(e.step(4200,view("Notice",3139,1280,0))==WAIT);
        check(e.step(4400,view("Notice",3140,1280,0))==TAP && e.radius==2);
        e=fresh(Round.Mode.AUTO);
        check(e.step(1074,view("Notice",50,1280,0))==TAP);
        e.ack(1140,NOT_SENT);
        check(e.step(1500,view("Notice",1300,1280,0))==TAP);
    }
    public static void main(String[] args)throws Exception{
        ShortWaits.set();
        for(int width:new int[]{1280,1565,1920})observationChecks(width);
        for(int width:new int[]{1280,1565,1920})modeChecks(width);
        noticeChecks();
        for(Round.Mode mode:Round.Mode.values())for(int width:new int[]{1280,1565,1920}){
            boolean auto=mode==Round.Mode.AUTO;
            EntryFlow e=fresh(mode);
            action(e,"Select",0,width,UNKNOWN);
            check(e.step(1002,view("Select",1002,width,0))==WAIT);
            action(e,"Select",1003,width,SENT,4);
            action(e,"Play",29500,width,SENT);
            check(e.step(30000,view("OtherMode",30000,width,0))==WAIT);
            action(e,"Play",32000,width,UNKNOWN,6);
            check(e.step(59500,view("Play",59500,width,0))==END && e.end.contains("模式选择"));
            e=fresh(mode);
            check(e.step(0,null)==WAIT);
            check(e.step(90000,view("Unknown",90000,width,0))==WAIT);
            check(e.step(119999,null)==WAIT);
            check(e.step(120000,null)==END && e.end.contains("启动游戏") && e.end.contains("读取不到"));
            check(e.retryableFailure && e.retryAt==(auto?1920000:0));
            e=fresh(mode);
            check(e.step(1500,view("Login",1500,width,0))==WAIT);
            check(e.step(30000,view("Unknown",30000,width,0))==WAIT);
            check(e.step(31499,view("Login",31499,width,0))==WAIT);
            check(e.step(31500,view("Login",31500,width,0))==END);
            check(!e.retryableFailure && e.retryAt==0 && e.notice.contains("手动登录") && e.log.toString().contains("手动登录"));
            e=fresh(mode);
            check(e.step(1,view("Login",1,width,0))==WAIT);
            check(e.step(29999,null)==WAIT);
            check(e.step(30001,null)==END && e.notice.contains("手动登录") && e.retryAt==0);
            e=fresh(mode);
            action(e,"News",0,width,SENT);
            action(e,"Duty",650,width,SENT);
            check(e.step(802,view("News",802,width,0))==WAIT);
            action(e,"News",2003,width,SENT);
            check(e.step(2800,view("Overview",2800,width,0))==READY);
            e=fresh(mode);
            check(e.step(100,view("Login",100,width,0))==WAIT);
            check(e.step(40000,view("Unknown",40000,width,0))==WAIT);
            action(e,"Select",41000,width,SENT);
            action(e,"Play",42000,width,SENT);
            action(e,"Enter",43000,width,SENT);
            check(e.step(99000,view("Unknown",99000,width,0))==WAIT);
            action(e,"Duty",103000,width,SENT);
            action(e,"News",103100,width,SENT);
            action(e,"Notice",104000,width,SENT);
            action(e,"Reward",105000,width,SENT);
            action(e,"Lobby",106000,width,SENT);
            check(e.step(106800,view("Overview",106800,width,0))==READY);
            check(e.retryAt==0 && e.notice.isEmpty());
            e=fresh(mode);
            action(e,"Sheet",1,width,SENT);
            action(e,"Station",400,width,SENT);
            check(e.step(2800,view("Overview",2800,width,0))==READY);
            e=fresh(mode);
            action(e,"Upgrade",100,width,SENT);
            check(e.step(902,view("Upgrade",902,width,0))==WAIT);
            action(e,"Upgrade",903,width,SENT,4);
            check(e.step(2800,view("Overview",2800,width,0))==READY);
            check(e.log.toString().contains("升级制造"));
            e=fresh(mode);
            action(e,"FishPrompt",15,width,SENT);
            check(e.step(814,view("FishPrompt",814,width,0))==WAIT);
            action(e,"Upgrade",1800,width,SENT);
            check(e.step(2520,view("Overview",2520,width,0))==READY);
            e=fresh(mode);
            check(e.step(0,new EntryMap.View(view("Unknown",0,width,0).frame,"FishPrompt",-1,-1))==WAIT);
            check(e.step(30000,new EntryMap.View(view("Unknown",30000,width,0).frame,"FishPrompt",-1,-1))==END);
            check(e.log.toString().contains("钓鱼资源") && e.retryAt==(auto?1830000:0));
            e=fresh(mode);
            check(e.step(1,view("Upgrade",1,width,0))==TAP);
            check(!e.relocate(110,view("Overview",110,width,0)));
            e.ack(110,NOT_SENT);
            check(e.step(140,view("Overview",140,width,0))==READY);
            e=fresh(mode);
            action(e,"Lobby",0,width,SENT);
            check(e.step(1002,view("Lobby",1002,width,0))==WAIT);
            action(e,"Lobby",1003,width,SENT,4);
            check(e.step(22000,view("Unknown",22000,width,0))==WAIT);
            action(e,"Lobby",28000,width,SENT,4);
            check(e.step(30000,view("Lobby",30000,width,0))==END);
            check(e.retryableFailure && e.end.contains("大厅") && e.end.contains("页面未变化") && e.retryAt==(auto?1830000:0));
            e=fresh(mode);
            action(e,"Play",4000,width,SENT);
            action(e,"Play",6100,width,SENT,6);
            check(e.step(94002,view("Unknown",94002,width,0))==WAIT);
            check(e.step(94003,view("Unknown",94003,width,0))==END);
            check(e.end.contains("加载"));
            e=fresh(mode);
            action(e,"Enter",0,width,SENT);
            check(e.step(90002,null)==WAIT);
            check(e.step(90003,null)==END);
            e=fresh(mode);
            action(e,"Lobby",0,width,NOT_SENT);
            action(e,"Lobby",10,width,UNKNOWN);
            action(e,"Lobby",10000,width,UNKNOWN,4);
            check(e.step(30000,view("Lobby",30000,width,0))==END && e.end.contains("未确认"));
            e=fresh(mode);
            check(e.step(500,view("Play",500,width,0))==TAP);
            check(!e.relocate(800,view("Confirm",800,width,0)));
            e.ack(800,NOT_SENT);
            action(e,"Confirm",801,width,SENT);
            check(e.step(1100,view("Wait",1100,width,0))==WAIT);
            check(e.step(1600,view("Lobby",1600,width,0))==WAIT);
            check(e.step(1900,view("Confirm",1900,width,0))==WAIT);
            action(e,"Confirm",2801,width,SENT,6);
            check(e.step(90801,view("Wait",90801,width,0))==END);
            check(e.notice.contains("连接超时") && e.notice.contains("技术中心") && e.notice.contains("防具台"));
            check(e.retryAt==(auto?1890801:0));
            e=fresh(mode);
            action(e,"Exception",0,width,SENT);
            check(e.step(700,view("Exception",700,width,0))==WAIT);
            action(e,"Exception",2100,width,SENT);
            check(e.step(90000,view("Exception",90000,width,0))==END && e.end.equals("连接超时"));
            e=fresh(mode);
            check(e.step(0,view("Login",0,width,0))==WAIT);
            check(e.step(20000,view("Wait",20000,width,0))==WAIT);
            check(e.step(79500,view("Login",79500,width,0))==WAIT);
            check(e.step(80000,view("Login",80000,width,0))==WAIT);
            check(e.step(89999,view("Login",89999,width,0))==WAIT);
            check(e.step(90000,view("Login",90000,width,0))==END && e.notice.contains("手动登录") && e.retryAt==0);
            e=fresh(mode);
            action(e,"Lobby",0,width,SENT);
            check(e.step(20000,view("Wait",20000,width,0))==WAIT);
            check(e.step(79500,view("Lobby",79500,width,0))==WAIT);
            action(e,"Lobby",80000,width,SENT,4);
            check(e.step(90000,view("Lobby",90000,width,0))==END);
            e=fresh(mode);
            action(e,"Play",0,width,SENT);
            check(e.step(1000,view("Wait",1000,width,0))==WAIT);
            check(e.step(3200,view("Overview",3200,width,0))==WAIT);
            check(e.step(3800,view("Overview",3800,width,0))==READY);
            e=fresh(mode);
            check(e.step(1,view("Unknown",1,width,0))==WAIT);
            check(e.step(3010,view("Lobby",1,width,0))==WAIT);
            e.cancel(3011);
            check(e.step(4011,view("Play",4011,width,0))==END && e.retryAt==0);
        }
        System.out.println("PASS "+count+" entry assertions");
    }
}
