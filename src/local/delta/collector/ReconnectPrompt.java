package local.delta.collector;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.SystemClock;
import java.io.IOException;
import java.io.InputStream;

final class ReconnectPrompt {
    private final Patch title, button;
    private long lastTap;
    private int attempts;
    private boolean pending;
    ReconnectPrompt(Context context) {
        try(InputStream a=context.getAssets().open("disconnect_prompt.png");
            InputStream b=context.getAssets().open("reconnect_button.png")){
            title=new Patch(BitmapFactory.decodeStream(a),455,275);
            button=new Patch(BitmapFactory.decodeStream(b),750,477);
        }catch(IOException e){throw new IllegalStateException("缺少重连模板",e);}
    }

    static final class Patch {
        final int x,y,w,h;
        final int[] template, pixels;
        Patch(Bitmap reference,int x,int y){
            this.x=x;this.y=y;w=reference.getWidth();h=reference.getHeight();
            template=new int[w*h];pixels=new int[(w+4)*(h+4)];
            reference.getPixels(template,0,w,0,0,w,h);reference.recycle();
        }
        boolean matches(Bitmap frame){
            int stride=w+4;
            frame.getPixels(pixels,0,stride,x-2,y-2,stride,h+4);
            for(int dy=0;dy<=4;dy++)for(int dx=0;dx<=4;dx++){
                int both=0, either=0;
                for(int j=0;j<h;j+=2)for(int i=0;i<w;i+=2){
                    boolean expected=((template[j*w+i]>>8)&255)>70;
                    boolean seen=((pixels[(dy+j)*stride+dx+i]>>8)&255)>70;
                    if(expected||seen)either++;
                    if(expected&&seen)both++;
                }
                if(both>25 && both>either*0.60)return true;
            }
            return false;
        }
    }
    synchronized boolean visible(Bitmap frame){
        boolean match=frame!=null && frame.getWidth()==1280 && frame.getHeight()==720
                && button.matches(frame) && title.matches(frame);
        if(match)pending=true;
        if(!match && SystemClock.elapsedRealtime()-lastTap>15000)attempts=0;
        return match;
    }
    synchronized boolean pending(){return pending;}
    synchronized void recovered(){pending=false;attempts=0;}
    synchronized boolean reserveTap(){
        long now=SystemClock.elapsedRealtime();
        if(attempts>=3 || (lastTap!=0 && now-lastTap<10000))return false;
        lastTap=now;attempts++;return true;
    }
}
