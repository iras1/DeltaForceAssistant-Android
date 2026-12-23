package local.delta.collector;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.SystemClock;
import java.io.IOException;
import java.io.InputStream;

final class ReconnectPrompt {
    private final ImageSearch title,button;
    private long lastTap;
    private int attempts;
    private boolean pending;

    ReconnectPrompt(Context context){
        try(InputStream a=context.getAssets().open("disconnect_prompt.png");
            InputStream b=context.getAssets().open("reconnect_button.png")){
            title=read(a);button=read(b);
        }catch(IOException e){throw new IllegalStateException("缺少重连模板",e);}
    }
    ReconnectPrompt(Bitmap heading,Bitmap confirm){
        title=new ImageSearch(heading,.82);button=new ImageSearch(confirm,.82);
    }
    private static ImageSearch read(InputStream stream)throws IOException{
        Bitmap image=BitmapFactory.decodeStream(stream);
        if(image==null)throw new IOException("无法读取重连模板");
        try{return new ImageSearch(image,.82);}finally{image.recycle();}
    }
    // Preview probes own a detached snapshot. Task probes instead reuse their normalized frame.
    ImageSearch.Hit findAndRelease(Bitmap source){
        if(source==null)return ImageSearch.Hit.NONE;
        Bitmap frame=null;
        try{
            GameArea area=GameArea.measure(source);
            frame=area.normalized(source);
            ImageSearch.Hit hit=find(frame);
            return hit.found()?new ImageSearch.Hit(area.x(hit.x),area.y(hit.y),hit.score):hit;
        }catch(IOException uncertain){return ImageSearch.Hit.NONE;}
        finally{
            if(frame!=null && frame!=source)frame.recycle();
            source.recycle();
        }
    }
    // Search the whole game area. Only the green confirmation below a matching title is actionable.
    synchronized ImageSearch.Hit find(Bitmap frame){
        ImageSearch.Hit hit=button.find(frame,0);
        if(hit!=ImageSearch.Hit.NONE){
            ImageSearch.Hit heading=title.find(frame,0);
            // Native resampling can soften the long heading while the green button stays sharp.
            if(heading==ImageSearch.Hit.NONE && hit.score>=900)heading=title.find(frame,0,.60);
            if(heading!=ImageSearch.Hit.NONE){
                if(!hit.found() || !heading.found())return ImageSearch.Hit.AMBIGUOUS;
                if(hit.y>heading.y+35 && Math.abs(hit.x-heading.x)<frame.getWidth()/3 && green(frame,hit)){
                    pending=true;
                    return hit;
                }
            }
        }
        if(SystemClock.elapsedRealtime()-lastTap>15000)attempts=0;
        return ImageSearch.Hit.NONE;
    }
    private static boolean green(Bitmap image,ImageSearch.Hit hit){
        if(hit.x<41 || hit.x+41>=image.getWidth() || hit.y<10 || hit.y+10>=image.getHeight())return false;
        int count=0;
        for(int y=hit.y-10;y<=hit.y+10;y+=2)for(int x=hit.x-41;x<=hit.x+41;x+=2){
            int p=image.getPixel(x,y),g=(p>>>8)&255;
            if(g>80 && g-((p>>>16)&255)>42 && g-(p&255)>15 && ++count>=22)return true;
        }
        return false;
    }
    synchronized boolean pending(){return pending;}
    synchronized void recovered(){pending=false;attempts=0;}
    synchronized boolean reserveTap(){
        long now=SystemClock.elapsedRealtime();
        if(attempts>=3 || (lastTap!=0 && now-lastTap<10000))return false;
        lastTap=now;attempts++;return true;
    }
}
