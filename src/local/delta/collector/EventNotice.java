package local.delta.collector;

import android.content.res.AssetManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import java.io.IOException;
import java.io.InputStream;

/** Match only the close glyph in the lobby notice slot on the 1280 x 720 display. */
final class EventNotice {
    static final int CLOSE_X=1200, CLOSE_Y=48;
    private static final int W=30,H=28,PAD=2,STRIDE=W+2*PAD;
    private final int[] glyph=new int[W*H],pixels=new int[STRIDE*(H+2*PAD)];
    private final long sum,variance;

    EventNotice(AssetManager assets)throws IOException{
        this(template(assets));
    }
    private static Bitmap template(AssetManager assets)throws IOException{
        try(InputStream in=assets.open("event_close.png")){
            Bitmap image=BitmapFactory.decodeStream(in);
            if(image==null)throw new IOException("无法读取活动关闭键模板");
            return image;
        }
    }
    EventNotice(Bitmap image){
        // Original patch starts at (1172,20). Exclude the square border and background.
        image.getPixels(glyph,0,W,13,14,W,H);
        long total=0,squares=0;
        for(int i=0;i<glyph.length;i++){
            int g=(glyph[i]>>8)&255;
            glyph[i]=g;
            total+=g;squares+=g*g;
        }
        sum=total;
        variance=glyph.length*squares-sum*sum;
    }
    boolean visible(Bitmap frame){
        if(frame==null || frame.getWidth()!=1280 || frame.getHeight()!=720)return false;
        frame.getPixels(pixels,0,STRIDE,CLOSE_X-W/2-PAD,CLOSE_Y-H/2-PAD,STRIDE,H+2*PAD);
        // Normalized correlation tolerates brightness changes without using the poster or arrows.
        for(int dy=0;dy<=2*PAD;dy++)for(int dx=0;dx<=2*PAD;dx++){
            long total=0,squares=0,dot=0;
            for(int y=0;y<H;y++)for(int x=0;x<W;x++){
                int g=(pixels[(y+dy)*STRIDE+x+dx]>>8)&255;
                total+=g;squares+=g*g;dot+=g*glyph[y*W+x];
            }
            long v=glyph.length*squares-total*total;
            if(v<16L*16*glyph.length*glyph.length)continue;
            if(glyph.length*dot-sum*total>=0.82*Math.sqrt((double)v*variance))return true;
        }
        return false;
    }
}
