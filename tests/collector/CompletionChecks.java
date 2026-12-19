package local.delta.collector;

import android.graphics.Bitmap;
import java.awt.image.BufferedImage;
import javax.imageio.ImageIO;
import java.io.File;

public class CompletionChecks {
    static void check(boolean ok,String msg){if(!ok)throw new AssertionError(msg);}
    static Bitmap card(String kind){
        return new Bitmap("HOME"){
            public int getPixel(int x,int y){
                x-=Bitmap.off;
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
    static void run()throws Exception{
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
            check(result.contains(expected) && host.actions==(claim?2:0) && host.orders==0 && host.paid==0,kind+result);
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
