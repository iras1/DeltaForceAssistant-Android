package local.delta.collector;

import android.content.res.AssetManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import java.io.IOException;
import java.io.InputStream;

/** Only the close glyph is needed. Optional carousel arrows have no bearing on the result. */
final class EventNotice {
    private final ImageSearch normal,large;
    EventNotice(AssetManager assets)throws IOException{
        this(template(assets),true);
    }
    private static Bitmap template(AssetManager assets)throws IOException{
        try(InputStream in=assets.open("event_close.png")){
            Bitmap image=BitmapFactory.decodeStream(in);
            if(image==null)throw new IOException("无法读取活动关闭键模板");
            return image;
        }
    }
    EventNotice(Bitmap image){this(image,false);}
    private EventNotice(Bitmap image,boolean owned){
        // Ignore the box around the glyph. The material sheet uses the same mark at a larger size.
        Bitmap glyph=null,bigger=null;
        try{
            glyph=Bitmap.createBitmap(image,13,14,30,28);
            bigger=Bitmap.createScaledBitmap(glyph,36,34,true);
            normal=new ImageSearch(glyph,.82);
            large=new ImageSearch(bigger,.85);
        }finally{
            if(bigger!=null)bigger.recycle();
            if(glyph!=null)glyph.recycle();
            if(owned)image.recycle();
        }
    }
    ImageSearch.Hit find(Bitmap frame){
        if(frame==null || frame.isRecycled())return ImageSearch.Hit.NONE;
        int half=frame.getWidth()/2;
        ImageSearch.Hit hit=normal.find(frame,half);
        if(hit==ImageSearch.Hit.AMBIGUOUS)return hit;
        return hit.merge(large.find(frame,half));
    }
}
