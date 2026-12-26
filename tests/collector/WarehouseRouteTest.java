package local.delta.collector;
import static local.delta.collector.WarehouseRoute.Step.*;
import static local.delta.collector.Pending.Send.*;

public final class WarehouseRouteTest {
    static int checks;
    static void ok(boolean v){if(!v)throw new AssertionError("warehouse "+checks);checks++;}
    static EntryMap.View view(long t,String name,int w){
        Round.Frame f=new Round.Frame(t,t,name,"----",new long[4],w,0,0);
        return new EntryMap.View(f,name,"Lobby".equals(name)?(w==1280?75:133):30,32);
    }
    static EntryMap.View marked(long t,String page,int w,String text){
        EntryMap.View v=view(t,page,w);
        return new EntryMap.View(v.frame,v.page,v.x,v.y,text);
    }
    static void openAndConfirm(int w){
        WarehouseRoute r=new WarehouseRoute(0,true);
        ok(r.step(1,marked(1,"Warehouse",w,"整理"),false)==TAP && r.sort.action==WarehouseSort.Action.OPEN);
        ok(r.x==w-316 && r.y==664 && r.radius==0);
        ok(r.relocate(2,marked(2,"Warehouse",w,"整理")) && r.x==w-316 && r.y==664);
        r.ack(3,SENT);
        ok(r.step(150,marked(150,"Warehouse",w,"整理"),false)==WAIT);
        ok(r.step(270,view(270,"Unknown",w),false)==WAIT);
        ok(r.step(500,view(500,"SortPanel",w),false)==WAIT);
        ok(r.step(650,marked(650,"SortPanel",w,"整理"),false)==TAP && r.sort.action==WarehouseSort.Action.CONFIRM);
        ok(r.x==w-118 && r.y==664);
        ok(r.relocate(700,marked(700,"SortPanel",w,"整理")) && r.x==w-118 && r.y==664);
        r.ack(710,SENT);
        ok(r.step(850,marked(850,"SortPanel",w,"整理"),false)==WAIT);
        ok(r.step(1000,view(1000,"Warehouse",w),false)==WAIT && "整理成功".equals(r.sort.result));
        ok(!r.sorting() && r.inReadingWindow(1000));
        ok(r.step(1200,marked(1200,"Warehouse",w,"整理"),true)==TAP && r.sort.action==null);
        ok(r.relocate(1250,view(1250,"Warehouse",w)) && r.x==30);
        r.ack(1300,SENT);
        ok(r.step(1500,view(1500,"Lobby",w),true)==END && r.result.contains("已刷新"));
    }
    static void sorting(int w)throws Exception{
        WarehouseRoute notice=new WarehouseRoute(0,true);
        ok(notice.step(0,new EntryMap.View(view(0,"Observation",w).frame,"Observation",-1,-1),false)==WAIT);
        EntryMap.View prompt=WarehouseRoute.locate(view(1,"Observation",w),null);
        ok(notice.step(1,prompt,false)==TAP);
        ok(!notice.relocate(2,view(2,"Lobby",w)));notice.ack(2,NOT_SENT);
        ok(notice.step(3,view(3,"Observation",w),false)==TAP);
        ok(notice.relocate(4,view(4,"Observation",w)));notice.ack(5,SENT);
        ok(notice.step(6,view(6,"Lobby",w),false)==TAP && notice.sorting());
        WarehouseRoute r=new WarehouseRoute(0,true);
        EntryMap.View sign=marked(1,"Warehouse",w,"整理");
        ok(r.step(1,sign,false)==TAP && !r.inReadingWindow(1));
        ok(!r.relocate(2,sign));r.ack(3,NOT_SENT);
        ok(r.step(4,marked(4,"Warehouse",w,"整理"),false)==TAP);
        ok(!r.relocate(5,marked(5,"Warehouse",w,"出售")));r.ack(6,NOT_SENT);
        ok(r.step(7,marked(7,"Warehouse",w,"整理"),false)==TAP);
        ok(r.relocate(8,marked(8,"Warehouse",w,"整理")));r.ack(9,UNKNOWN);
        ok(r.step(10,sign,false)==WAIT && r.sorting());
        ok(r.step(11,marked(11,"Warehouse",w,"整理"),false)==WAIT);
        ok(r.step(12,view(12,"Wait",w),false)==WAIT);
        ok(r.step(4000,view(4000,"Warehouse",w),false)==WAIT);
        ok(r.step(4600,view(4600,"Warehouse",w),false)==WAIT && r.sorting());
        ok(r.step(4601,marked(4601,"Warehouse",w,"整理成功"),false)==WAIT && !r.sorting());
        ok(r.inReadingWindow(9600) && !r.inReadingWindow(9601));
        ok(r.step(9602,view(9602,"Warehouse",w),false)==TAP && r.sort.action==null);
        WarehouseRoute slow=new WarehouseRoute(0,true);
        ok(slow.step(1,view(1,"Warehouse",w),false)==WAIT);
        ok(slow.step(29000,marked(29000,"Warehouse",w,"整理"),false)==TAP);
        slow.ack(29001,UNKNOWN);
        ok(slow.step(31000,marked(31000,"Warehouse",w,"整理"),false)==WAIT);
        ok(slow.step(31001,marked(31001,"Warehouse",w,"整理"),false)==TAP);
        ok(slow.relocate(31002,marked(31002,"Warehouse",w,"整理")));slow.ack(31003,SENT);
        ok(slow.step(39000,marked(39000,"Warehouse",w,"整理"),false)==WAIT && slow.sort.failed());
        WarehouseRoute panel=new WarehouseRoute(0,true);
        ok(panel.step(1,sign,false)==TAP);panel.ack(2,SENT);
        ok(panel.step(5,marked(5,"SortPanel",w,"整理"),false)==TAP);
        ok(panel.relocate(6,marked(6,"SortPanel",w,"整理")));panel.ack(7,SENT);
        ok(panel.step(2006,view(2006,"SortPanel",w),false)==WAIT);
        ok(panel.step(2007,marked(2007,"SortPanel",w,"整理"),false)==TAP && panel.sort.action==WarehouseSort.Action.CONFIRM);
        ok(panel.relocate(2008,marked(2008,"SortPanel",w,"整理")));panel.ack(2009,UNKNOWN);
        ok(panel.step(10005,view(10005,"SortPanel",w),false)==TAP && panel.sort.action==WarehouseSort.Action.BACK);
        ok(panel.relocate(10006,view(10006,"SortPanel",w)) && panel.x==30);panel.ack(10007,SENT);
        ok(panel.step(10400,view(10400,"SortPanel",w),false)==WAIT);
        ok(panel.step(10500,view(10500,"Warehouse",w),false)==WAIT && panel.sort.failed());
    }
    public static void main(String[] args)throws Exception{
        ShortWaits.set();
        for(int w:new int[]{1280,1565,1920}){
            openAndConfirm(w);
            sorting(w);
            for(boolean success:new boolean[]{true,false}){
                WarehouseRoute r=new WarehouseRoute(0);
                ok(r.step(1,view(1,"Overview",w),false)==TAP);
                ok(!r.relocate(3,view(3,"Lobby",w)));
                r.ack(4,NOT_SENT);
                ok(r.step(5,view(5,"Overview",w),false)==TAP);
                ok(r.relocate(6,view(6,"Overview",w)));
                r.ack(7,SENT);
                ok(r.step(2006,view(2006,"Overview",w),false)==WAIT);
                ok(r.step(2007,view(2007,"Overview",w),false)==TAP && r.radius==2);
                ok(r.relocate(2008,view(2008,"Overview",w)));
                r.ack(2009,UNKNOWN);
                // An uncertain send is retried from a new frame like any other.
                ok(r.step(4008,view(4008,"Overview",w),false)==WAIT);
                ok(r.step(4100,view(4100,"Overview",w),false)==TAP);r.ack(4101,NOT_SENT);
                ok(r.step(5100,view(5100,"Lobby",w),false)==TAP);
                ok(r.relocate(5200,view(5200,"Lobby",w)));
                r.ack(5300,SENT);
                ok(r.step(5500,view(5500,"Warehouse",w),false)==WAIT);
                ok(r.step(5750,view(5500,"Warehouse",w),false)==WAIT);
                ok(r.step(10499,view(10499,"Warehouse",w),false)==WAIT);
                ok(r.step(10500,view(10500,"Warehouse",w),success)==TAP);
                ok(!r.relocate(10501,view(10501,"Station",w)));
                r.ack(10501,NOT_SENT);
                ok(r.step(10502,view(10502,"Warehouse",w),success)==TAP);
                ok(r.relocate(10504,view(10504,"Warehouse",w)) && r.x==30 && r.y==32);
                r.ack(10505,SENT);
                ok(r.step(11000,view(11000,"Lobby",w),success)==END);
                ok(r.result.contains(success?"已刷新":"保留原记录"));
            }
            WarehouseRoute r=new WarehouseRoute(0);
            ok(r.step(400,view(400,"Wait",w),false)==WAIT);
            ok(r.step(900,view(900,"Confirm",w),false)==TAP);
            ok(!r.relocate(1000,view(1000,"Warehouse",w)));
            r.ack(1100,NOT_SENT);
            ok(r.step(90400,view(90400,"Wait",w),false)==END && r.result.contains("连接超时"));
            EntryMap.View bad=WarehouseRoute.locate(view(1,"Lobby",w),(k,p)->new EntryMap.Hit("CraftText",0,0,"部门"));
            ok(!bad.hasTarget());
            bad=WarehouseRoute.locate(view(2,"Station",w),(k,p)->{throw new AssertionError();});
            ok(!bad.hasTarget());
            r=new WarehouseRoute(0);
            ok(r.step(20,view(20,"Warehouse",w),false)==WAIT);
            ok(r.step(5019,null,false)==WAIT && r.inReadingWindow(5019));
            ok(r.step(5020,null,false)==WAIT && !r.inReadingWindow(5020));
            ok(r.step(5021,view(5021,"Unknown",w),false)==WAIT && r.deadline(5021)>5022);
            ok(r.step(5500,view(5500,"Warehouse",w),false)==TAP);
            ok(r.relocate(5510,view(5510,"Warehouse",w)));r.ack(5511,SENT);
            ok(r.step(5800,view(5800,"Lobby",w),false)==END && r.result.contains("识别失败"));
        }
        System.out.println("PASS "+checks+" warehouse navigation, missed balance and recovery assertions");
    }
}
