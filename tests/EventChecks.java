package local.delta.collector;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;

/** Android runtime checks. Optional local captures stay outside the app. */
public final class EventChecks {
    private static Bitmap read(String path){
        Bitmap b=BitmapFactory.decodeFile(path);
        if(b==null)throw new AssertionError("Unreadable test input");
        return b;
    }
    private static void expect(EventNotice events,Bitmap frame,boolean expected){
        if(events.visible(frame)!=expected)throw new AssertionError("Expected close key: "+expected);
        System.out.println("PASS close="+expected);
    }
    public static void main(String[] args){
        Bitmap close=read(args[0]);
        EventNotice events=new EventNotice(close);
        Bitmap frame=Bitmap.createBitmap(1280,720,Bitmap.Config.ARGB_8888);
        Canvas canvas=new Canvas(frame);
        canvas.drawColor(Color.BLACK);
        expect(events,frame,false);
        canvas.drawBitmap(close,1172,20,null);
        expect(events,frame,true);
        canvas.drawColor(Color.WHITE);
        canvas.drawBitmap(close,1174,18,null);
        expect(events,frame,true);
        canvas.drawColor(Color.GRAY);
        canvas.drawBitmap(close,1030,40,null);
        expect(events,frame,false);
        canvas.drawBitmap(read(args[1]),53,338,null);
        canvas.drawBitmap(read(args[2]),1180,338,null);
        expect(events,frame,false);
        canvas.drawBitmap(close,1172,20,null);
        expect(events,frame,true);
        for(int y=20;y<76;y++)for(int x=1172;x<1228;x++){
            int g=90+Color.green(frame.getPixel(x,y))/2;
            frame.setPixel(x,y,Color.rgb(g,g,g));
        }
        expect(events,frame,true);
        for(int i=3;i<args.length;i++){
            Bitmap capture=read(args[i]);
            expect(events,capture,args[i].endsWith("-poster.png"));
            capture.recycle();
        }
    }
}
