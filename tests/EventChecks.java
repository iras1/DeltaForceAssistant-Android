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
    private static int count;
    private static void check(boolean ok){
        if(!ok)throw new AssertionError("image check "+(count+1));
        count++;
    }
    private static void expect(ImageSearch.Hit hit,int x,int y){
        check(hit.found() && Math.abs(hit.x-x)<=1 && Math.abs(hit.y-y)<=1);
    }
    public static void main(String[] args){
        Bitmap close=read(args[0]),left=read(args[1]),right=read(args[2]);
        Bitmap title=read(args[3]),button=read(args[4]);
        EventNotice events=new EventNotice(close);
        ReconnectPrompt reconnect=new ReconnectPrompt(title,button);
        Bitmap frame=Bitmap.createBitmap(1280,720,Bitmap.Config.ARGB_8888);
        Canvas canvas=new Canvas(frame);
        long begin=android.os.SystemClock.elapsedRealtime();
        canvas.drawColor(Color.BLACK);
        check(events.find(frame)==ImageSearch.Hit.NONE);
        for(int dx:new int[]{0,19,37,60,65,70,93,112}){
            canvas.drawColor(Color.BLACK);
            canvas.drawBitmap(close,1172-dx,20,null);
            expect(events.find(frame),1200-dx,48);
        }
        // Neither arrow, either arrow, both arrows. Their offsets do not have to agree.
        for(int i=0;i<4;i++){
            canvas.drawColor(Color.GRAY);
            if((i&1)!=0)canvas.drawBitmap(left,31+i*63,180+i*78,null);
            if((i&2)!=0)canvas.drawBitmap(right,1010+i*33,192+i*52,null);
            check(events.find(frame)==ImageSearch.Hit.NONE);
            int x=660+i*132,y=520-i*148;
            canvas.drawBitmap(close,x-28,y-28,null);
            expect(events.find(frame),x,y);
        }
        canvas.drawBitmap(close,1172,20,null);
        check(events.find(frame)==ImageSearch.Hit.AMBIGUOUS);
        canvas.drawColor(Color.WHITE);
        canvas.drawBitmap(close,120,400,null);
        check(events.find(frame)==ImageSearch.Hit.NONE);
        canvas.drawBitmap(close,1030,40,null);
        expect(events.find(frame),1058,68);
        for(int y=40;y<96;y++)for(int x=1030;x<1088;x++){
            int g=90+Color.green(frame.getPixel(x,y))/2;
            frame.setPixel(x,y,Color.rgb(g,g,g));
        }
        expect(events.find(frame),1058,68);
        Bitmap glyph=Bitmap.createBitmap(close,13,14,30,28);
        Bitmap enlarged=Bitmap.createScaledBitmap(glyph,36,34,true);
        glyph.recycle();
        canvas.drawColor(Color.DKGRAY);
        canvas.drawBitmap(enlarged,1040,192,null);
        expect(events.find(frame),1058,209);
        enlarged.recycle();

        for(int dx:new int[]{0,73,-227}){
            int dy=dx/2;
            canvas.drawColor(Color.BLACK);
            canvas.drawBitmap(button,750+dx,477+dy,null);
            check(reconnect.find(frame)==ImageSearch.Hit.NONE);
            canvas.drawBitmap(title,455+dx,210+dy,null);
            expect(reconnect.find(frame),799+dx,494+dy);
            check(reconnect.pending());reconnect.recovered();
            Bitmap copy=frame.copy(Bitmap.Config.ARGB_8888,false);
            expect(reconnect.findAndRelease(copy),799+dx,494+dy);
            check(copy.isRecycled());reconnect.recovered();
        }
        canvas.drawColor(Color.BLACK);
        canvas.drawBitmap(title,455,310,null);
        check(reconnect.find(frame)==ImageSearch.Hit.NONE);
        canvas.drawBitmap(button,750,140,null);
        check(reconnect.find(frame)==ImageSearch.Hit.NONE);
        canvas.drawBitmap(button,750,470,null);
        check(!reconnect.find(frame).found() && !reconnect.pending());
        reconnect.recovered();
        canvas.drawColor(Color.BLACK);
        canvas.drawBitmap(title,455,310,null);
        canvas.drawBitmap(button,750,470,null);
        for(int y=470;y<505;y++)for(int x=750;x<849;x++){
            int g=Color.green(frame.getPixel(x,y));
            frame.setPixel(x,y,Color.rgb(g,g,g));
        }
        check(!reconnect.find(frame).found() && !reconnect.pending());
        for(int i=5;i<args.length;i++){
            Bitmap capture=read(args[i]);
            check(events.find(capture).found()==args[i].endsWith("-poster.png"));
            capture.recycle();
        }
        long elapsed=android.os.SystemClock.elapsedRealtime()-begin;
        System.out.println("PASS "+count+" dynamic close keys, optional arrows and reconnect checks in "+elapsed+" ms");
        frame.recycle();left.recycle();right.recycle();title.recycle();button.recycle();close.recycle();
    }
}
