package local.delta.collector;

import android.content.Context;
import android.graphics.Bitmap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Pixels and text only. No retries, budgets, accounting or gestures here. */
final class LegacyVision implements AutoCloseable {
    private final LegacyOcr text;
    private final EventNotice notice;
    private final ReconnectVisual reconnect;
    private Bitmap image;
    HudFrame hud;
    ImageSearch.Hit confirm;
    int acceptX;
    private static final Pattern TIMER=Pattern.compile("(?<!\\d)(\\d{1,3})[:：]([0-5]\\d)[:：]([0-5]\\d)(?!\\d)");

    LegacyVision(Context app)throws Exception{
        notice=new EventNotice(app.getAssets());
        reconnect=new ReconnectVisual(app);
        text=new LegacyOcr(app);
    }
    String label(Bitmap image,int x,int y,int w,int h)throws Exception{return text.read(image,x,y,w,h);}
    void clear(){
        image=null;hud=null;confirm=null;acceptX=-1;
    }
    void begin(Bitmap frame)throws Exception{
        clear();
        image=frame;
        confirm=reconnect.find(frame);
        if(!confirm.found()){
            int dx=(frame.getWidth()-1280)/2;
            String msg=read(450+dx,269,380,42);
            if(msg.contains("网络异常") && msg.contains("重试") && read(594+dx,476,112,38).contains("确定"))
                acceptX=text.wordCenter("确定");
        }
        hud=new HudFrame(frame,(k,x,y,w,h,d)->read(x,y,w,h),text::wordCenter,notice.find(frame));
    }
    String read(int x,int y,int w,int h)throws Exception{
        return text.read(image,x,y,w,h);
    }
    private boolean free(){return hud.close==ImageSearch.Hit.NONE;}
    boolean overview()throws Exception{
        return free() && hud.overview() && !hud.sheetVisible() && !hud.reward();
    }
    boolean reward()throws Exception{return free() && hud.reward();}
    EntryMap.View navigation(Round.Frame f)throws Exception{
        if(hud.close.found()){
            if(hud.entryModal()==HudFrame.EntryModal.WARFARE)
                return new EntryMap.View(f,"Enter",hud.entryX(),hud.entryY());
            if(hud.sheetVisible())return new EntryMap.View(f,"Sheet",hud.close.x,hud.close.y);
            return null;
        }
        if(!free() || hud.sheetVisible())return null;
        String station=hud.heading();
        for(String name:FlowRecovery.STATIONS){
            if(name.equals(station) && hud.listInset()>=0)
                return new EntryMap.View(f,"Station",29+hud.listInset(),32,name);
        }
        int x=hud.lobby();
        if(x>=0)return new EntryMap.View(f,"Lobby",x,666);
        x=hud.mode();
        return x<0?null:new EntryMap.View(f,"Play",x,650);
    }
    // Only return definite states. An unreadable clock or missing caption is not a receipt.
    char card(int i,int dx,int dy,long[] ms)throws Exception{
        int x=dx+258*(i%2),y=dy+270*(i/2);
        String timer=read(x+189,y+290,100,32);
        Matcher m=TIMER.matcher(timer);
        if(m.find()){
            ms[i]=1000L*(3600L*Integer.parseInt(m.group(1))+60*Integer.parseInt(m.group(2))+Integer.parseInt(m.group(3)));
            return 'T';
        }
        String caption=read(x+229,y+269,81,35);
        if(caption.contains("未解锁"))return 'L';
        if(caption.contains("空闲"))return 'I';
        if(read(x+204,y+159,60,26).contains("未解锁"))return 'L';
        return '?';
    }
    boolean completed(int x,int y){
        if(x<0 || x+392>image.getWidth() || y+340>=720 || y+192<0)return false;
        if(rail(image,x,y+204,-1) && rail(image,x,y+328,1))return true;
        int count=0;
        for(int v=y+195;v<y+216;v++)for(int u=x+368;u<x+392;u++){
            int p=image.getPixel(u,v),r=p>>16&255,g=p>>8&255,b=p&255;
            if(r>190 && g>150 && r-b>65)count++;
        }
        return count>55;
    }
    private static boolean rail(Bitmap image,int x,int y,int direction){
        for(int row=y-4;row<=y+4;row++){
            int hits=0;
            for(int col=x+170;col<x+370;col+=8){
                int p=image.getPixel(col,row),outside=image.getPixel(col,row+direction*8);
                int r=p>>16&255,g=p>>8&255,b=p&255;
                if(r>g && g-b>=9 && r-b>=20 && g-(outside>>8&255)>=30)hits++;
            }
            if(hits>=18)return true;
        }
        return false;
    }
    public void close()throws Exception{clear();text.close();}
}
