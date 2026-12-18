package local.delta.collector;

import android.graphics.Bitmap;
import android.graphics.Color;

/** Deterministic frames, no captured game content. Also test independent and conflicting anchors. */
public final class GeometryChecks {
    private static int n;
    private static final Bitmap b=Bitmap.createBitmap(1280,720,Bitmap.Config.ARGB_8888);
    private static void expect(boolean ok){if(!ok)throw new AssertionError("geometry case "+(n+1));n++;}
    private static void white(int x,int y){b.setPixel(x,y,Color.WHITE);}
    private static void arrow(int dx){
        for(int y=21;y<=43;y++){
            int left=16+Math.round(Math.abs(y-32.5f)*1.72f)+dx;
            b.setPixel(left,y,Color.GRAY);
            for(int x=left+1;x<=left+6;x++)white(x,y);
        }
    }
    private static void cards(int dx){
        for(int top:new int[]{126,396})for(int x:new int[]{146+dx,404+dx})
            for(int k=0;k<248;k++)white(x+k,top);
    }
    private static void action(int dx){
        for(int y=633;y<=690;y++){white(966-dx,y);white(1263-dx,y);}
        for(int x=966-dx;x<=1263-dx;x++)white(x,633);
    }
    private static void label(int center){
        for(int x=center-30;x<=center+30;x++)for(int y=657;y<676;y++)if((x%5)!=0)white(x,y);
    }
    private static void start(){
        for(int x=55;x<300;x+=6)for(int y=612;y<686;y++)white(x,y);
    }
    private static HudFrame frame(int dx,int right,boolean full){
        return new HudFrame(b,(key,x,y,w,h,shift)->{
            if(x<0 || y<0 || x+w>1280 || y+h>720)throw new AssertionError("invalid region");
            switch(key){
                case "overview.tech":return x==205+dx?"技术中心":"";
                case "overview.work":return x==463+dx?"工作台":"";
                case "station.heading":return x==42?(HudGeometry.cards(b)>=0?"特勤处":"工作台"):"";
                case "station.action":return x==1056-right?"生产":"";
                case "station.timer":return x==1003-right?"剩余 01:23:45":"";
                case "card.level":return x==204+dx?"Lv.3":"";
                case "recipe.row":return x==111+dx?"行":"";
                case "sheet.title":return full && x==60?"一键补齐清单":"";
                case "mode.start":return Math.abs(x-27-dx)<=28?"前往游玩":"";
                case "mode.title":return full && Math.abs(x-14-dx)<=28?"烽火地带":"烽火地";
                case "lobby.entry":return full && Math.abs(x-533-dx)<6?"特勤处":"其他";
                default:return "";
            }
        },word->word.equals("前往游玩")?190+dx:61+word.length()*14+dx,ImageSearch.Hit.NONE);
    }
    private static HudFrame letters(String title,int dx,String label,String timer){
        return new HudFrame(b,(key,x,y,w,h,d)->{
            switch(key){
                case "station.heading":return title;
                case "station.action":return x==822 || x==1048-dx?label:"";
                case "station.timer":return timer;
                case "overview.tech":return x==205+dx?"技术中心":"";
                case "overview.work":return x==463+dx?"工作台":"";
                case "recipe.row":return x==111+dx?"配方":"";
                default:return "";
            }
        },word->title.contains(word)?61+word.length()*14+dx:1115-dx,ImageSearch.Hit.NONE);
    }
    private static HudFrame indistinct(String first,String retry,String last,int delta){
        int[] cx={0};
        return new HudFrame(b,(key,x,y,w,h,d)->{
            if(!key.equals("station.action"))return "";
            if(w==448){cx[0]=1031;return first;}
            if(w==128 && x==967){cx[0]=1053;return retry;}
            if(w==118 && x==972){cx[0]=1053+delta;return last;}
            throw new AssertionError("unverified button crop "+x+"/"+w);
        },word->cx[0],ImageSearch.Hit.NONE);
    }
    private static void rejected(Bitmap input){
        try{GameArea.measure(input);throw new AssertionError("uncertain game area");}
        catch(java.io.IOException expected){n++;}
    }
    private static void scaling()throws Exception{
        for(int[] dims:new int[][]{{1280,720,0,0},{960,540,0,0},{1920,1080,0,0},{1440,720,80,0},{1280,800,0,40}}){
            int w=dims[0],h=dims[1],x=dims[2],y=dims[3];
            Bitmap input=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);
            if(x+y>0){
                input.eraseColor(Color.WHITE);
                rejected(input);
                input.eraseColor(Color.BLACK);
                rejected(input);
            }
            new android.graphics.Canvas(input).drawRect(x,y,w-x,h-y,whitePaint());
            GameArea area=GameArea.measure(input);
            expect(area.left==x && area.top==y && area.width==w-x*2 && area.height==h-y*2);
            expect(area.x(640)==w/2 && area.y(360)==h/2);
            expect(area.x(1200)==x+Math.round(1200*area.width/1280f) && area.y(48)==y+Math.round(48*area.height/720f));
            Bitmap out=area.normalized(input);
            expect(out.getWidth()==1280 && out.getHeight()==720 && Color.green(out.getPixel(0,0))>240);
            if(out!=input)out.recycle();
            input.recycle();
        }
    }
    private static android.graphics.Paint whitePaint(){
        android.graphics.Paint p=new android.graphics.Paint();p.setColor(Color.WHITE);return p;
    }
    private static void shifted()throws Exception{
        for(int w:new int[]{1280,1565,1600})for(int dy:new int[]{-24,-13,0,11,24}){
            Bitmap canvas=Bitmap.createBitmap(w,720,Bitmap.Config.ARGB_8888);
            android.graphics.Canvas pen=new android.graphics.Canvas(canvas);
            b.eraseColor(Color.BLACK);cards(47);
            pen.drawBitmap(b,0,dy,null);
            b.eraseColor(Color.TRANSPARENT);action(131);
            pen.drawBitmap(b,w-1280,-dy,null);
            HudFrame f=new HudFrame(canvas,(key,x,y,r,h,d)->{
                if(key.equals("card.state") && x==276 && Math.abs(y-269-dy)<=1)return "空闲";
                if(key.equals("station.action") && x==1056-131+w-1280 && y==637-dy)return "生产";
                return "";
            },word->-1,ImageSearch.Hit.NONE);
            expect(f.grid()==47 && Math.abs(f.cardOffset()-dy)<=1);
            expect(f.card("card.state",229,269,81,35).equals("空闲"));
            expect(f.right()==131 && f.actionOffset()==-dy && f.command()==HudFrame.Command.START);
            for(int dx:new int[]{-88,0,88}){
                canvas.eraseColor(Color.BLACK);
                int x=(w+1)/2+dx,y=585+dy;
                for(int k=-134;k<=134;k++)canvas.setPixel(x+k,y+24,Color.GREEN);
                expect(HudGeometry.quote(canvas)==null);
                for(int k=-23;k<24;k++){
                    canvas.setPixel(x-134,y+k,Color.GREEN);
                    canvas.setPixel(x+134,y+k,Color.GREEN);
                }
                int[] hit=HudGeometry.quote(canvas);
                expect(hit!=null && hit[0]==x && hit[1]==y);
            }
            canvas.recycle();
        }
    }
    public static void main(String[] args)throws Exception{
        shifted();
        for(int dx=0;dx<=HudGeometry.MAX;dx++){
            int right=HudGeometry.MAX-dx;
            b.eraseColor(Color.BLACK);arrow(dx);cards(dx);
            HudFrame a=frame(dx,right,true);
            expect(a.overview() && a.grid()==dx && Math.abs(a.left()-dx)<=1);
            expect(a.card("card.level",204,161,74,33).equals("Lv.3"));
            expect(a.detail(1200,1,100,1,dx).isEmpty());
            b.eraseColor(Color.BLACK);arrow(dx);action(right);
            a=frame(dx,right,true);
            expect(a.heading().equals("工作台") && a.list("recipe.row",111,256,315,32).equals("行"));
            expect(a.right()==right && a.timer().contains("01:23:45") && a.action().equals("生产"));
            expect(a.command()==HudFrame.Command.RUNNING);
            b.eraseColor(Color.BLACK);
            expect(frame(dx,right,true).sheetVisible());
            expect(!frame(dx,right,false).sheetVisible());
            for(String title:FlowRecovery.STATIONS){
                HudFrame empty=letters(title,dx,"","");
                expect(empty.left()<0 && empty.right()<0 && empty.heading().equals(title));
                expect(empty.listInset()==dx && empty.list("recipe.row",111,256,315,32).equals("配方"));
                expect(empty.command()==HudFrame.Command.NONE);
            }
            HudFrame textOnly=letters("特勤处",dx,"","");
            expect(textOnly.overview() && textOnly.grid()==dx);
            expect(letters("制药台",dx,"","剩余01:00:00").command()==HudFrame.Command.RUNNING);
            expect(letters("工作台",dx,"停止生产","").command()==HudFrame.Command.RUNNING);
            expect(letters("工作台",dx,"等级2解锁","").command()==HudFrame.Command.LOCKED);
            expect(letters("工作台",dx,"前往查看","").command()==HudFrame.Command.RESTRICTED);
            HudFrame start=letters("技术中心",dx,"生产","");
            expect(start.command()==HudFrame.Command.START && start.right()==dx);
            expect(letters("防具台",dx,"一键补齐","").command()==HudFrame.Command.REFILL);
            HudFrame decorated=letters("◆防具台 Lv.3",dx,"材料不足 · 一键补齐(1)","");
            expect(decorated.listInset()==dx && decorated.command()==HudFrame.Command.REFILL && decorated.right()==dx);
            expect(letters("制药台",dx,"▶立即生产×2","").command()==HudFrame.Command.START);
            expect(letters("工作台",dx,"中止制造（1）","").command()==HudFrame.Command.RUNNING);
            expect(letters("工作台",dx,"不可制造","").command()==HudFrame.Command.RESTRICTED);
            b.eraseColor(Color.BLACK);label(575+dx);
            expect(Math.abs(frame(dx,right,true).lobby()-(575+dx))<6);
            expect(frame(dx,right,false).lobby()<0);
            b.eraseColor(Color.BLACK);start();
            expect(frame(dx,right,true).mode()==190+dx);
            expect(frame(dx,right,false).mode()<0);
        }
        b.eraseColor(Color.BLACK);arrow(47);action(83);
        HudFrame independent=frame(47,83,true);
        expect(independent.listInset()==47 && independent.right()==83 && independent.action().equals("生产"));
        b.eraseColor(Color.BLACK);
        for(String label:new String[]{"请放入生产图纸","生产耗时","补齐清单","禁止补齐","暂不可补齐","不能生产",
                "一键补齐并制造","生产制造","制造制造","补齐补齐","一键补","立即制","请勿生产","中址制造","不生产","未制造"})
            expect(letters("工作台",47,label,"").command()==HudFrame.Command.NONE);
        HudFrame retry=indistinct("一青","一送补齐","一键补齐",-2);
        expect(retry.command()==HudFrame.Command.REFILL && retry.right()==84);
        expect(indistinct("一青","一送补齐","一青",0).command()==HudFrame.Command.NONE);
        expect(indistinct("一青","一键补齐","补齐",16).command()==HudFrame.Command.NONE);
        expect(indistinct("一青","补齐","生产",0).command()==HudFrame.Command.NONE);
        expect(indistinct("一青","补齐","中止制造",0).command()!=HudFrame.Command.REFILL);
        expect(indistinct("暂不可补齐","一键补齐","补齐",0).command()==HudFrame.Command.NONE);
        expect(indistinct("中止制造","立即制造","生产",0).command()==HudFrame.Command.RUNNING);
        expect(indistinct("","一键补齐","补齐",0).command()==HudFrame.Command.NONE);
        HudFrame disagree=new HudFrame(b,(k,x,y,w,h,d)->k.equals("station.action")?(x==822?"立即制造":"补齐"):"",
                word->1068,ImageSearch.Hit.NONE);
        expect(disagree.command()==HudFrame.Command.NONE);
        HudFrame duplicate=new HudFrame(b,(k,x,y,w,h,d)->"特勤处·特勤处",word->622,ImageSearch.Hit.NONE);
        expect(duplicate.lobby()<0);
        b.eraseColor(Color.BLACK);arrow(65);cards(0);
        expect(!frame(0,0,true).overview());
        b.eraseColor(Color.BLACK);arrow(0);arrow(70);expect(HudGeometry.back(b)<0);
        b.eraseColor(Color.BLACK);action(0);action(70);expect(HudGeometry.action(b)<0);
        int dim=Color.rgb(18,47,37),bg=Color.rgb(25,31,38);
        for(boolean mirror:new boolean[]{false,true}){
            b.eraseColor(bg);
            for(int x=507;x<=773;x++)b.setPixel(x,607,Color.GREEN);
            for(int y=587;y<607;y++){
                b.setPixel(507,y,mirror?Color.GREEN:dim);
                b.setPixel(773,y,mirror?dim:Color.GREEN);
            }
            int[] offer=HudGeometry.quote(b);
            expect(offer!=null && offer[0]==640 && offer[1]==583);
            for(int y=587;y<607;y++)b.setPixel(mirror?773:507,y,bg);
            expect(HudGeometry.quote(b)==null);
            for(int y=587;y<607;y++)b.setPixel(mirror?773:507,y,dim);
            for(int x=507;x<=773;x++)b.setPixel(x,629,Color.GREEN);
            expect(HudGeometry.quote(b)==null);
            b.eraseColor(bg);action(40);
            for(int y=634;y<=690;y++)b.setPixel((mirror?1263:966)-40,y,dim);
            expect(HudGeometry.action(b)==40);
            b.eraseColor(bg);
            for(int x=491;x<=789;x++){b.setPixel(x,332,Color.GREEN);b.setPixel(x,388,Color.GREEN);}
            for(int y=333;y<388;y++){
                b.setPixel(491,y,mirror?Color.GREEN:dim);
                b.setPixel(789,y,mirror?dim:Color.GREEN);
            }
            expect(HudGeometry.modeOutline(b,640,360));
            for(int y=333;y<388;y++)b.setPixel(mirror?491:789,y,dim);
            expect(!HudGeometry.modeOutline(b,640,360));
        }
        b.eraseColor(Color.BLACK);
        expect(letters("工作台 制药台",70,"","").heading().isEmpty());
        expect(letters("工作台 工作台",70,"","").listInset()<0);
        arrow(0);
        expect(letters("工作台",70,"","").listInset()<0);
        b.eraseColor(Color.BLACK);start();
        int[] pos={0};
        HudFrame conflict=new HudFrame(b,(key,x,y,w,h,d)->{
            pos[0]=190+d;return key.equals("mode.start")?"前往游玩":"烽火地带";
        },word->pos[0],ImageSearch.Hit.NONE);
        expect(conflict.mode()<0);
        b.eraseColor(Color.WHITE);expect(HudGeometry.lobbyLabels(b).length==0);
        b.eraseColor(Color.BLACK);
        HudFrame blank=letters("",0,"","");
        expect(blank.mode()<0 && !blank.overview() && blank.listInset()<0);
        expect(blank.detail(1220,1,80,36,0).isEmpty());
        Bitmap small=Bitmap.createBitmap(10,10,Bitmap.Config.ARGB_8888);
        expect(HudGeometry.cards(small)<0 && HudGeometry.back(small)<0 && HudGeometry.action(small)<0
                && HudGeometry.lobbyLabels(small).length==0);
        rejected(small);
        scaling();
        small.recycle();b.recycle();
        System.out.println("PASS "+n+" HUD geometry, offset, missing and conflicting anchors");
    }
}
