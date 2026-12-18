package local.delta.collector;

import android.graphics.Bitmap;
import android.os.SystemClock;
import java.util.ArrayList;

/** Scripted game screens only. No screenshot, model, network or real account is needed. */
final class PriceChangeChecks {
    private static int count;
    private static void check(boolean ok,String what){if(!ok)throw new AssertionError(what);count++;}
    private static final class Dialog extends Bitmap {
        final String kind;
        Dialog(String kind){super("REQUOTE");this.kind=kind;}
        @Override public int getPixel(int x,int y){
            if(y>=501 && y<515 && x>=453 && x<825 && x%6<4 && !kind.equals("noRed"))return 0xffb33735;
            int inset=kind.equals("lower")?12:0;
            if(y>=576 && y<593 && x>=615+inset && x<=690-inset && x%9<5 && !kind.equals("disabled"))return 0xff65dd91;
            return 0xff1c2128;
        }
    }
    private static final class Text extends LineReader {
        @Override String read(Bitmap b,int x,int y,int w,int h){
            if(!(b instanceof Dialog))return super.read(b,x,y,w,h);
            String kind=((Dialog)b).kind;
            if(y>=565 && y<605)throw new AssertionError("second budget OCR");
            if(y>=50 && y<90)return kind.equals("noTitle")?"购买成功":"价格变动提醒";
            if(y>=480 && y<513)return kind.equals("badText")?"购买成功":"部分数量的物品价格有变动，请确认是否购买";
            return "";
        }
    }
    private static final class Shop extends Main {
        final String kind;
        final ArrayList<Long> clicks=new ArrayList<>();
        int dialogFrames;
        long submitted=-1;
        Shop(String kind,int dept){
            // The first order consumes the full 100-unit budget.
            super("exact",dept);
            this.kind=kind;
            if(kind.equals("unlimited"))fields.put("budgetLimited",false);
        }
        @Override Bitmap taskFrame(long[] stamp)throws Exception{
            if(!page.equals("REQUOTE"))return super.taskFrame(stamp);
            if(++dialogFrames>120)throw new AssertionError("deadline extended");
            stamp[0]=kind.equals("frozen")?frame+1:++frame;
            stamp[1]=SystemClock.now-(kind.equals("old")?2500:0);
            if(kind.equals("flash") && dialogFrames>1)return new Dialog("noRed");
            if(kind.equals("interrupted") && dialogFrames%2==0)return new Dialog("disabled");
            if(kind.equals("again") && clicks.size()==1)return new Dialog("lower");
            return new Dialog(kind);
        }
        @Override void taskTap(int x,int y)throws CollectTask.FrameChanged{
            if(page.equals("REQUOTE")){
                if(x!=640 || y!=585 || submitted<0 || SystemClock.now-submitted>=30000)
                    throw new AssertionError("unexpected payment "+kind);
                clicks.add(SystemClock.now);
                if(kind.equals("focus"))throw new CollectTask.FrameChanged();
                if(kind.equals("stuck"))return;
                if(kind.equals("again") && clicks.size()<3)return;
                page=kind.equals("wrong")?"WRONGAFTER":"START";
                return;
            }
            boolean pay=page.equals("SHEET");
            super.taskTap(x,y);
            if(kind.equals("before") && page.equals("SHEET"))page="REQUOTE";
            if(pay){submitted=SystemClock.now;page="REQUOTE";}
        }
    }
    private static void replay(String kind,int dept)throws Exception{
        Bitmap.off=dept*32;
        Shop shop=new Shop(kind,dept);
        String result=new CollectTask(shop,new Text(),new TaskTrace()).run(false,false);
        String label=kind+"/"+dept+" "+shop.clicks+" "+result;
        boolean done=kind.matches("once|again|unlimited");
        check(shop.paid==(kind.equals("before")?0:1) && shop.closed==0,label);
        check(shop.orders==(done?1:0) && Production.confirmed==shop.orders,label);
        // Existing recovery rescans a different recipe without claiming a successful fill.
        if(kind.equals("wrong"))check(!shop.steps.contains("材料已补齐") && shop.opens==1,label);
        else check(done!=result.startsWith("已暂停"),label);
        int n=shop.clicks.size();
        if(kind.equals("stuck"))check(n>1 && n<=19 && result.contains("超时"),label);
        else check(n==(kind.equals("again")?3:done || kind.matches("wrong|focus")?1:0),label);
        for(int i=1;i<n;i++)check(shop.clicks.get(i)-shop.clicks.get(i-1)>=1600,label);
    }
    static void run()throws Exception{
        for(int dept=0;dept<4;dept++)for(String kind:new String[]{"once","again","unlimited","stuck",
                "before","noRed","noTitle","badText","disabled","frozen","old","flash","interrupted","wrong","focus"})
            replay(kind,dept);
        PriceChange gate=new PriceChange(1,1000,30000);
        PriceChange.Offer a=new PriceChange.Offer(640,585),b=new PriceChange.Offer(651,585);
        check(!gate.ready(a,2,1100,1100),"first");
        check(!gate.ready(a,2,1600,1600),"duplicate frame");
        check(!gate.ready(b,3,1700,1700),"moved");
        check(!gate.ready(b,4,2000,2000),"too soon");
        check(gate.ready(b,5,2100,2100),"stable");
        check(!gate.ready(b,6,2400,2400) && !gate.ready(b,7,3000,3000),"cooldown");
        check(!gate.ready(null,8,3950,3950) && !gate.ready(b,9,4100,4100),"disappeared");
        check(!gate.ready(b,10,30900,30900) && !gate.ready(b,11,31000,31000),"deadline");
        Bitmap.off=0;
        System.out.println("PASS 60 price-change replays, "+count+" assertions");
    }
}
