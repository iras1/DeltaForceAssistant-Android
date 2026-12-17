package local.delta.collector;

import android.graphics.Bitmap;
import java.io.IOException;

/** OCR uses the 1280 x 720 design space. Input goes back through the same content rectangle. */
final class GameArea {
    static final int W=1280,H=720;
    private static final GameArea BASE=new GameArea(0,0,W,H);
    final int left,top,width,height;
    private GameArea(int x,int y,int w,int h){left=x;top=y;width=w;height=h;}
    static GameArea nativeCanvas(Bitmap b)throws IOException{
        if(b.getHeight()!=H || b.getWidth()<W || b.getWidth()>1920)throw new IOException("原生屏比例不支持");
        return new GameArea(0,0,b.getWidth(),H);
    }
    int x(int value){return left+Math.min(width-1,Math.round(value*width/(float)W));}
    int y(int value){return top+Math.min(height-1,Math.round(value*height/(float)H));}
    String describe(){return left+","+top+","+width+","+height;}

    static GameArea measure(Bitmap source)throws IOException{
        int w=source.getWidth(),h=source.getHeight();
        if(w==W && h==H)return BASE;
        int cw=Math.min(w,Math.round(h*16f/9)),ch=Math.min(h,Math.round(w*9f/16));
        int x=(w-cw)/2,y=(h-ch)/2;
        if(cw<640 || ch<360)throw new IOException("游戏区域过小，无法确认操作位置");
        // Extra width/height is not necessarily padding. Only accept symmetric black bars
        // with visible content at both inner edges; do not guess an offset for cropped frames.
        if(w!=cw && !padding(source,true,x,cw) || h!=ch && !padding(source,false,y,ch))
            throw new IOException("无法确认完整游戏区域，请检查虚拟屏画面是否被裁切");
        return new GameArea(x,y,cw,ch);
    }
    private static boolean padding(Bitmap b,boolean vertical,int start,int size){
        int span=vertical?b.getWidth():b.getHeight(),along=vertical?b.getHeight():b.getWidth();
        if(start<2 || span-start-size<2)return false;
        for(int edge=0;edge<2;edge++){
            int boundary=edge==0?start:start+size-1;
            int inside=0;
            for(int i=1;i<=32;i++){
                int p=i*along/33;
                for(int j=edge==0?0:span-1;j!=boundary;j+=edge==0?1:-1){
                    int color=vertical?b.getPixel(j,p):b.getPixel(p,j);
                    if(brightness(color)>10)return false;
                }
                int next=boundary+(edge==0?2:-2);
                if(brightness(vertical?b.getPixel(next,p):b.getPixel(p,next))>16)inside++;
            }
            if(inside<4)return false;
        }
        return true;
    }
    private static int brightness(int c){return Math.max((c>>>16)&255,Math.max((c>>>8)&255,c&255));}

    Bitmap normalized(Bitmap original){
        if(this==BASE)return original;
        Bitmap crop=Bitmap.createBitmap(original,left,top,width,height);
        if(width==W && height==H)return crop;
        try{return Bitmap.createScaledBitmap(crop,W,H,true);}
        finally{if(crop!=original)crop.recycle();}
    }
}
