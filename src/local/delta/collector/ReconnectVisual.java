package local.delta.collector;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import java.io.IOException;
import java.io.InputStream;

final class ReconnectVisual {
    private final ImageSearch title,button;

    ReconnectVisual(Context context){
        try(InputStream a=context.getAssets().open("disconnect_prompt.png");
            InputStream b=context.getAssets().open("reconnect_button.png")){
            title=read(a);button=read(b);
        }catch(IOException e){throw new IllegalStateException("缺少重连模板",e);}
    }
    ReconnectVisual(Bitmap heading,Bitmap confirm){
        title=new ImageSearch(heading,.82);button=new ImageSearch(confirm,.82);
    }
    private static ImageSearch read(InputStream stream)throws IOException{
        Bitmap image=BitmapFactory.decodeStream(stream);
        if(image==null)throw new IOException("无法读取重连模板");
        try{return new ImageSearch(image,.82);}finally{image.recycle();}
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
                    return hit;
                }
            }
        }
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
}
