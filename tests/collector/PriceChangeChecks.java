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
    private static final class Verification extends Bitmap {
        final int length;
        Verification(int length){super("VERIFY");this.length=length;}
        @Override public int getPixel(int x,int y){
            if(x>=781 && x<=821 && y>=566 && y<=584)return 0xff00dd99;
            if(x>=340 && x<=595 && y>=370 && y<=380)return 0xffffc020;
            if(x>=351 && x<351+length*12 && (x-351)%12<6 && y>=330 && y<=338)return 0xffeeeeee;
            return 0xff202020;
        }
    }
    private static final class Text extends LineReader {
        @Override String read(Bitmap b,int x,int y,int w,int h){
            Shop shop=(Shop)Main.active;
            if(b.page.equals("SHEET") && shop.paid==1 && shop.kind.contains("ResumeSoldOut")){
                if(x==523)return "确定";
                if(x==995 && y==307)return "已售空";
            }
            if(b.page.equals("SHEET") && x==523 && shop.paid==1 && shop.kind.contains("ResumeSuccessPrice"))
                {shop.textReads++;return "101";}
            if(b.page.equals("SHEET") && x==523 && shop.paid==1 && shop.kind.contains("ResumeText")){
                shop.textReads++;
                return "确认";
            }
            if(shop.confirmations>0 && x==430 && y==(shop.kind.contains("Rest")?195:167) && b.page.equals("REFILL"))
                return shop.kind.contains("Failed")?"二级密码验证失败":"二级密码验证成功";
            if(shop.confirmations>0 && x==430 && y==195 && shop.kind.contains("Bought"))return "购买成功";
            if(b instanceof Verification)return y==274?"当前账号已开启二级密码验证":y==559?"确定":"";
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
        CollectTask task;
        boolean reserved;
        int editors,confirmations,fieldsTapped,waiting,textReads;
        @Override boolean hasGameSecret(){return !kind.contains("Missing");}
        @Override int fillGameEditor(){check(++editors==1 && fieldsTapped==1,kind);return 4;}
        @Override boolean nativeMode(){return kind.endsWith("Native");}
        @Override Bitmap taskFrame(long[] stamp)throws Exception{
            if(page.equals("VERIFY")){
                stamp[0]=++frame;stamp[1]=SystemClock.now;
                if(kind.contains("Frozen"))stamp[0]=99;
                return new Verification(editors==0?0:kind.contains("Mismatch")?2:4);
            }
            if(page.equals("SHEET") && kind.contains("Resume")){
                super.taskFrame(stamp);
                return new Bitmap("SHEET"){
                    @Override public int getPixel(int x,int y){
                        if(y>=175 && y<204 && x>=1050 && x<1090){
                            if(paid==1 && kind.contains("ResumeSuccessPrice") && x>1070)return 0xff000000;
                            return 0xffffffff;
                        }
                        if(x>=220 && x<=222 && y==200 && paid==1 && kind.contains("Changed"))return 0xff000000;
                        return super.getPixel(x,y);
                    }
                };
            }
            if(page.equals("REFILL") && confirmations>0){
                if(kind.contains("Delayed") && ++waiting>=5)page="START";
                Bitmap b=super.taskFrame(stamp);
                if(kind.contains("Old"))stamp[1]-=3500;
                return b;
            }
            if(!page.equals("REQUOTE"))return super.taskFrame(stamp);
            if(kind.startsWith("verify") && (kind.contains("List") || clicks.size()==1)){
                CollectTask.PendingPayment order=task.payment;
                check(order.entry.name().equals(clicks.isEmpty()?"LIST":"REQUOTE"),"entry");
                check(order.reserveVerification()!=reserved,"one verification");
                reserved=true;
                if(kind.contains("Success") && dialogFrames>8){
                    page="START";
                    return super.taskFrame(stamp);
                }
            }
            if(++dialogFrames>240)throw new AssertionError("deadline extended");
            stamp[0]=kind.equals("frozen")?frame+1:++frame;
            stamp[1]=SystemClock.now-(kind.equals("old")?3500:0);
            if(kind.equals("flash") && dialogFrames>1)return new Dialog("noRed");
            if(kind.equals("interrupted") && dialogFrames%2==0)return new Dialog("disabled");
            if(kind.equals("again") && clicks.size()==1)return new Dialog("lower");
            return new Dialog(kind);
        }
        @Override void taskTap(int x,int y)throws CollectTask.FrameChanged{
            if(page.equals("VERIFY")){
                if(x==457 && y==335){fieldsTapped++;return;}
                check(x==801 && y==575 && ++confirmations==1 && editors==1,kind);
                if(kind.contains("Resume"))page="REFILL";else if(kind.contains("Success"))page="START";
                return;
            }
            if(page.equals("REQUOTE")){
                if(x!=640 || y!=585 || submitted<0 || SystemClock.now-submitted>=60000)
                    throw new AssertionError("unexpected payment "+kind);
                clicks.add(SystemClock.now);if(kind.startsWith("auth")){page="VERIFY";return;}
                if(kind.equals("focus") && clicks.size()==1)throw new CollectTask.FrameChanged();
                if(kind.equals("stuck") || kind.startsWith("verify"))return;
                if(kind.equals("again") && clicks.size()<3)return;
                page=kind.equals("wrong")?"WRONGAFTER":"START";
                return;
            }
            boolean pay=page.equals("SHEET") && y==585;
            super.taskTap(x,y);
            if(kind.equals("before") && page.equals("SHEET"))page="REQUOTE";
            if(pay && paid==2){
                if(kind.contains("Again"))page="VERIFY";
                return;
            }
            if(pay && !kind.startsWith("direct")){submitted=SystemClock.now;page=kind.startsWith("authList")?"VERIFY":"REQUOTE";}
        }
    }
    private static void replay(String kind,int dept)throws Exception{
        Bitmap.off=dept*32;
        Shop shop=new Shop(kind,dept);
        shop.task=new CollectTask(shop,new Text(),new TaskTrace());
        String result=shop.task.run(false,false);
        String label=kind+"/"+dept+" "+shop.clicks+" "+result;
        boolean done=kind.matches("once|again|focus|unlimited|direct.*|verify.*Success.*|auth.*Success.*|auth.*ResumeBought.*|auth.*ResumeText.*");
        boolean resumed=kind.contains("ResumeSuccess") || kind.contains("ResumeAgain") || kind.contains("ResumeBought") || kind.contains("ResumeText");
        boolean soldOut=kind.contains("ResumeSoldOut");
        check(shop.paid==(kind.equals("before")?0:resumed?2:1) && shop.closed==(soldOut?1:0),label);
        check(shop.orders==(done?1:0) && Production.confirmed==shop.orders,label);
        // Existing recovery rescans a different recipe without claiming a successful fill.
        if(kind.equals("wrong"))check(!shop.steps.contains("材料已补齐") && shop.opens==1,label);
        else if(soldOut)check(result.contains("第2项材料已售罄") && result.contains("防具台 空闲")
                && !shop.steps.contains("材料已补齐") && !result.startsWith("已暂停"),label);
        else check(done!=result.startsWith("已暂停"),label);
        if(kind.contains("Failed"))check(result.contains("二级密码验证失败") && result.contains("未再次尝试"),label);
        if(kind.contains("ResumeText"))check(shop.textReads==1 && shop.steps.contains("已确认使用库存补齐材料"),label);
        check(!shop.fields.containsKey("unsettled"),label);
        if(kind.contains("ResumeSuccessPrice"))check(shop.textReads==1,label);
        if(kind.contains("Missing"))check(result.contains("尚未提交二级密码"),label);
        if(kind.contains("ResumeSuccessChanged"))check(shop.paid==2 && shop.orders==1,label);
        int n=shop.clicks.size();
        if(kind.startsWith("auth")){
            check(n==(kind.startsWith("authList")?0:1),label);
            check(shop.editors==(kind.contains("Missing")||kind.contains("Frozen")?0:1),label);
            check(shop.confirmations==(done||kind.contains("Stuck")||kind.contains("Resume")?1:0),label);
        }
        else if(kind.startsWith("verify")){
            check(shop.reserved && n==(kind.contains("List")?0:1),label);
            check(shop.task.payment==null && (done || result.contains("超时")),label);
        }
        else if(kind.startsWith("direct"))check(n==0,label);
        else if(kind.equals("stuck"))check(n>1 && n<=19 && result.contains("超时"),label);
        else check(n==(kind.equals("again")?3:kind.equals("focus")?2:done || kind.equals("wrong")?1:0),label);
        for(int i=1;i<n;i++)check(shop.clicks.get(i)-shop.clicks.get(i-1)>=1600,label);
    }
    static void run()throws Exception{
        PriceChange slow=new PriceChange(1,1000,60000);
        PriceChange.Offer late=new PriceChange.Offer(640,585);
        check(!slow.ready(late,2,39000,41500) && slow.ready(late,3,41800,44300),"late 2.5s old frames");
        for(int dept=0;dept<4;dept++)for(String kind:new String[]{"once","again","unlimited","stuck",
                "before","noRed","noTitle","badText","disabled","frozen","old","flash","interrupted","wrong","focus"})
            replay(kind,dept);
        for(int dept=0;dept<4;dept++)for(String mode:new String[]{"","Native"})
            for(String kind:new String[]{"direct","verifyList","verifyChange","verifyListSuccess","verifyChangeSuccess"})
                replay(kind+mode,dept);
        for(String mode:new String[]{"","Native"})for(String entry:new String[]{"List","Change"})
            for(String outcome:new String[]{"Success","Missing","Frozen","Mismatch","Stuck","ResumeSuccess","ResumeSuccessPrice","ResumeText","ResumeSoldOut","ResumeSuccessChanged","ResumeOld","ResumeDelayedSuccess","ResumeFailed","ResumeAgain","ResumeBought","ResumeSuccessRest","ResumeFailedRest"})
                replay("auth"+entry+outcome+mode,0);
        CollectTask.PendingPayment payment=new CollectTask.PendingPayment();
        payment.submitted(CollectTask.PendingPayment.Entry.LIST,1,500);
        check(!payment.fresh(1,600) && !payment.fresh(2,500) && payment.fresh(2,600),"fresh result");
        check(payment.reserveVerification() && !payment.reserveVerification(),"one password attempt");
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
        System.out.println("PASS 60 price-change + 40 payment + 68 editor replays, "+count+" assertions");
    }
}
