package local.delta.collector;

import android.graphics.Bitmap;
import android.os.SystemClock;
import java.awt.image.BufferedImage;
import javax.imageio.ImageIO;
import java.io.File;

public class CompletionChecks {
    static void check(boolean ok,String msg){if(!ok)throw new AssertionError(msg);}
    static Bitmap card(String kind){
        return card(kind,2);
    }
    static Bitmap card(String kind,int station){
        return new Bitmap("HOME"){
            public int getPixel(int x,int y){
                x-=Bitmap.off+(station%2)*258;
                y+=270-(station/2)*270;
                if(kind.equals("badge") && x>=368 && x<392 && y>=465 && y<486)return 0xffffee00;
                if(kind.startsWith("product")){
                    if(x>=170 && x<=240 && y==484)return 0xffdddddd;
                    if(kind.equals("productBusy") && x>=193 && x<=250 && x%8<4 && y==574)return 0xffdddddd;
                    return 0xff323232;
                }
                if(kind.equals("blank"))return 0xff252527;
                if(x>=160 && x<=380 && (y==474 || y==598))return 0xff82714e;
                return 0xff40342d;
            }
        };
    }
    private static void replay(int station,boolean nativeScreen,String mode)throws Exception{
        Bitmap.off=nativeScreen?52:12;
        int dx=station%2*258,dy=station/2*270;
        class Host extends Main{
            int presses,dismissals;
            long first,last;
            boolean idle;
            Host(){super("empty",station);}
            @Override boolean nativeMode(){return nativeScreen;}
            @Override Bitmap taskFrame(long[] stamp)throws Exception{
                Bitmap b=super.taskFrame(stamp);
                if(!page.equals("HOME") || idle)return b;
                if(presses>0){
                    if(mode.equals("old"))stamp[1]=first;
                    if(mode.equals("frozen"))stamp[0]=99;
                    if(mode.equals("shift"))Bitmap.off=91;
                    if(mode.equals("cover") && SystemClock.now-first<4200)return new Bitmap("UNKNOWN");
                    if(mode.equals("slow") && SystemClock.now-first>=3500){page="REWARD";return new Bitmap(page);}
                    if(mode.equals("idle")){idle=true;return b;}
                }
                return card(mode.matches("product|gold")?mode:"badge",station);
            }
            @Override void taskTap(int x,int y)throws CollectTask.FrameChanged{
                if(!idle && page.equals("HOME")){
                    if(x!=269+dx+Bitmap.off || y!=260+dy)throw new AssertionError("claim location "+x+","+y);
                    if(presses==0)first=SystemClock.now;
                    else if(SystemClock.now-last<4000 || SystemClock.now-first>=30000)
                        throw new AssertionError("claim timing "+mode);
                    if(mode.equals("cover") && presses>0 && SystemClock.now-first<4700)throw new AssertionError("obscured");
                    last=SystemClock.now;
                    presses++;
                    if(mode.equals("refused") && presses<3)throw new CollectTask.FrameChanged();
                    if(presses>=3 && !mode.equals("blocked"))page="REWARD";
                    return;
                }
                if(page.equals("REWARD") && y==676){
                    dismissals++;idle=true;page="HOME";return;
                }
                if(mode.equals("craft") && idle){super.taskTap(x,y);return;}
                throw new AssertionError(mode+" unexpected "+x+","+y);
            }
        }
        Host shop=new Host();
        if(!mode.equals("craft"))shop.fields.remove("recipe"+station);
        LineReader reader=new LineReader(){
            @Override String read(Bitmap b,int x,int y,int w,int h){
                if(!shop.idle && b.page.equals("HOME")){
                    if(x==229+Bitmap.off+dx && y==269+dy)return "";
                    if(shop.presses>0 && mode.equals("timer") && x==189+Bitmap.off+dx && y==290+dy)return "01:02:03";
                }
                return super.read(b,x,y,w,h);
            }
        };
        String result=new CollectTask(shop,reader,new TaskTrace()).run(false,false);
        boolean timeout=mode.matches("blocked|old|frozen|timer");
        int count=mode.matches("slow|idle|old|frozen|timer")?1:3;
        check((mode.equals("blocked")?shop.presses>=6 && shop.last-shop.first>=24000:shop.presses==count)
                && shop.dismissals==(timeout || mode.equals("idle")?0:1)
                && shop.orders==(mode.equals("craft")?1:0) && Production.confirmed==shop.orders
                && shop.paid==0 && timeout==result.startsWith("已暂停")
                && (timeout || mode.equals("craft") || result.contains("已领取")),
                mode+"/"+nativeScreen+"/"+station+" "+shop.presses+" "+result+" "+shop.steps);
    }
    static void run()throws Exception{
        for(boolean nativeScreen:new boolean[]{false,true})for(int station=0;station<4;station++)
            for(String mode:new String[]{"badge","gold","product","shift","slow","cover","idle","blocked","old","frozen","timer","refused","craft"})
                replay(station,nativeScreen,mode);
        System.out.println("PASS 104 native/virtual claim retries, fresh position, missed popup, interruptions and craft");
        Bitmap.off=12;
        CollectTask.Completion gate=new CollectTask.Completion();
        Bitmap gold=card("gold");
        check(!gate.observe(gold,12,270,1,0) && !gate.observe(gold,12,270,1,600),"duplicate");
        check(!gate.observe(card("blank"),12,270,2,700) && !gate.observe(gold,12,270,3,900),"interrupted");
        CollectTask.ProductEvidence evidence=new CollectTask.ProductEvidence();
        Bitmap item=card("product");
        for(int i=1;i<=4;i++)check(!evidence.observe(item,12,270,"M2","",i,i*700),"too few");
        check(!evidence.observe(item,12,270,"M2","",4,3600),"repeat");
        check(!evidence.observe(item,12,270,"M3","",5,4000),"changed");
        for(int i=6;i<=9;i++)check(!evidence.observe(item,12,270,"M3","",i,4000+(i-5)*300),"too soon");
        check(evidence.observe(item,12,270,"M3","",10,6000),"elapsed");
        check(!evidence.observe(item,12,270,"M3","015",11,6400),"partial clock");
        for(String kind:new String[]{"product","productBusy","productInspect","blank","timer","idle","badge","inspect","gold"}){
            Main host=new Main(kind,2){
                Bitmap taskFrame(long[] stamp)throws Exception{
                    Bitmap b=super.taskFrame(stamp);
                    return page.equals("HOME")?card(kind):b;
                }
                void taskTap(int x,int y){
                    if((kind.equals("inspect") || kind.equals("productInspect")) && x==28+Bitmap.off && y==31){
                        actions++;page="UNKNOWN";return;
                    }
                    if(actions==0 && x==269+Bitmap.off && y==530)page="REWARD";
                    else if(actions==1 && y==676)page="HOME";
                    else throw new AssertionError(kind+" unexpected "+x+","+y);
                    actions++;
                }
            };
            host.fields.remove("recipe2");
            LineReader reader=new LineReader(){
                String read(Bitmap b,int x,int y,int w,int h){
                    if(x==229+Bitmap.off && y==539 && !kind.equals("idle"))return "";
                    if(x==189+Bitmap.off && y==560 && kind.equals("timer"))return "01:02:03";
                    return super.read(b,x,y,w,h);
                }
            };
            String result=new CollectTask(host,reader,new TaskTrace()).run(kind.equals("inspect") || kind.equals("productInspect"),false);
            boolean claim=kind.equals("product") || kind.equals("gold") || kind.equals("badge");
            String expected=claim?"已领取":(kind.equals("blank") || kind.equals("productBusy"))?"超时":kind.equals("timer")?"01:02:03":(kind.equals("inspect") || kind.equals("productInspect"))?"待领取":"空闲";
            check(result.contains(expected) && host.actions==(claim?2:expected.equals("待领取")?1:0) && host.orders==0 && host.paid==0,kind+result);
        }
        Bitmap.off=0;
        System.out.println("PASS completion fallback, claim once, inspect, badge, timer, idle, blank and duplicate");
    }
    // Local-only replay: path, preview rectangle, expected completion mask (station order).
    public static void main(String[] args)throws Exception{
        for(int n=0;n<args.length;n+=6){
            BufferedImage im=ImageIO.read(new File(args[n])).getSubimage(Integer.parseInt(args[n+1]),Integer.parseInt(args[n+2]),Integer.parseInt(args[n+3]),Integer.parseInt(args[n+4]));
            Bitmap b=new Bitmap("HOME"){
                public int getPixel(int x,int y){return im.getRGB(x*im.getWidth()/1280,y*im.getHeight()/720);}
            };
            String old="",rails="",fallback="";
            for(int i=0;i<4;i++){
                int dx=i%2*258,dy=i/2*270,hits=0;
                for(int x=368;x<392;x++)for(int y=195;y<216;y++){
                    int c=b.getPixel(x+dx,y+dy),r=c>>16&255;
                    if(r>190 && (c>>8&255)>150 && r-(c&255)>65)hits++;
                }
                CollectTask.Completion g=new CollectTask.Completion();
                g.observe(b,dx,dy,1,0);
                CollectTask.ProductEvidence evidence=new CollectTask.ProductEvidence();
                // Inject a stable false OCR title and erase every status including clocks.
                for(int j=0;j<6;j++)evidence.observe(b,dx,dy,"M2肌肉注射剂","",j,500*j);
                fallback+=evidence.confirmed?"1":"0";
                old+=hits>55?"1":"0";
                rails+=g.observe(b,dx,dy,2,600)?"1":"0";
            }
            System.out.println("badge="+old+" rails="+rails+" product="+fallback);
            if(args[n+5].equals("idle")){
                check((old+rails+fallback).equals("000000000000"),"false positive on idle card");
                continue;
            }
            check(rails.matches(args[n+5]),"sample "+n/6);
        }
    }
}
