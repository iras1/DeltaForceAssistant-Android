// Local Delta Assistant adapter, 2026-12-21. Inject the session's Maa mirror +
// screenshot fallback without changing scaling, sequence or pre-input checks.
package local.delta.collector;

import android.graphics.Bitmap;
import android.os.SystemClock;
import java.io.*;

/** Primary display frames. No files or display overrides. */
final class NativeScreen {
    static final String CHANGED_BEFORE_INPUT="entry_frame_changed_no_input";
    private volatile boolean cancelled;
    private final MaaInput input;
    private final NativeCapture capture;
    NativeScreen(MaaInput input){this(input,new NativeCapture());}
    NativeScreen(MaaInput input,NativeCapture capture){this.input=input;this.capture=capture;}
    private int failure=1;
    static String reason(long code){
        return code==-7?"系统取图失败或超时，请检查后台与电池优化权限":"等待可用横屏画面超时或已取消";
    }
    private static final java.util.concurrent.atomic.AtomicLong IDS=new java.util.concurrent.atomic.AtomicLong();
    private long sequence, captured;
    private volatile int[] reference;
    // Retain only a sparse grid for the next gesture, never a second full-size bitmap.
    private int[] sample(Bitmap b){
        int[] grid=new int[((canvas+7)/8)*90];
        for(int y=0,i=0;y<720;y+=8)for(int x=0;x<canvas;x+=8)grid[i++]=b.getPixel(x,y);
        return grid;
    }
    private static final long INPUT_LIMIT_MS=4500;
    private String changed(long time,String detail){
        return CHANGED_BEFORE_INPUT+" "+detail+" ageMs="+(SystemClock.elapsedRealtime()-time)+" limitMs="+INPUT_LIMIT_MS;
    }
    private String difference(int[] before,int[] after,int x,int y,boolean recipeScroll){
        int diff=0,local=0,count=0,stride=(canvas+7)/8;
        for(int i=0;i<before.length;i++){
            int a=before[i],b=after[i];
            boolean changed=Math.abs((a&255)-(b&255))+Math.abs(((a>>8)&255)-((b>>8)&255))
                    +Math.abs(((a>>16)&255)-((b>>16)&255))>120;
            if(changed)diff++;
            if(Math.abs(i%stride*8-x)<72 && Math.abs(i/stride*8-y)<32){
                count++;if(changed)local++;
            }
        }
        if(diff*4<before.length && (recipeScroll || local*4<count))return null;
        String cause=diff*4>=before.length?(local*4>=count?"global_local":"global"):"local";
        return "reason="+cause+" global="+diff+"/"+before.length+" local="+local+"/"+count;
    }
    private int width,height,canvas;
    void cancel(){cancelled=true;reference=null;capture.cancel();}
    private static void require(boolean valid)throws IOException{
        if(!valid)throw new IOException("画面已失效");
    }
    Bitmap frame(long[] stamp){
        Bitmap raw=null;
        try{
            captured=0;reference=null;
            long now,deadline=SystemClock.elapsedRealtime()+10000;
            while(true){
                require(!cancelled && SystemClock.elapsedRealtime()<deadline);
                failure=7;
                now=SystemClock.elapsedRealtime();
                raw=capture.take(0,0);
                if(raw==null)continue; // Retry once in PNG format on an unsupported raw layout.
                failure=5;
                require(!cancelled && SystemClock.elapsedRealtime()<deadline);
                int w=raw.getWidth(),h=raw.getHeight();
                if(h>=360 && w*9>=h*16 && w*3<=h*8){
                    width=w;height=h;canvas=Math.round(w*720f/h);
                    break;
                }
                raw.recycle();raw=null;
                Thread.sleep(180);
            }
            Bitmap result=Bitmap.createScaledBitmap(raw,canvas,720,true);
            if(result==raw)raw=null;
            reference=sample(result);
            if(cancelled){reference=null;result.recycle();return null;}
            stamp[0]=sequence=IDS.incrementAndGet();stamp[1]=captured=now;
            return result;
        }catch(Exception e){stamp[0]=-failure;cancel();return null;}
        finally{if(raw!=null)raw.recycle();}
    }
    private int x(int v){return Math.round(v*width/(float)canvas);}
    private int y(int v){return Math.round(v*height/720f);}
    String gesture(long token,int a,int b,int c,int d,int ms){
        return gesture(token,a,b,c,d,ms,false);
    }
    String gesture(long token,int a,int b,int c,int d,int ms,boolean recipeScroll){
        return gesture(token,a,b,c,d,ms,recipeScroll,false);
    }
    static void spaceTaps(long started){
        // Count the first dispatch toward the game's roughly 100 ms double tap.
        long left=90-(SystemClock.elapsedRealtime()-started);
        if(left>0)SystemClock.sleep(left);
    }
    static void traceTaps(String mode,long start,long next){
        android.util.Log.i("MaaSort",mode+" intervalMs="+(next-start)+" dispatchMs="+(SystemClock.elapsedRealtime()-start));
    }
    String doubleTap(long token,int x,int y){
        return gesture(token,x,y,x,y,0,false,true);
    }
    private String gesture(long token,int a,int b,int c,int d,int ms,boolean recipeScroll,boolean twice){
        try{
            long time=captured;captured=0;
            require(time>0 && token==sequence && Math.min(a,c)>=0 && Math.max(a,c)<canvas
                    && Math.min(b,d)>=0 && Math.max(b,d)<720);
            int[] prior=reference;
            if(SystemClock.elapsedRealtime()-time>=INPUT_LIMIT_MS)return changed(time,"reason=expired_before_capture");
            int oldWidth=width,oldHeight=height;
            Bitmap current=frame(new long[2]);
            captured=0;
            require(current!=null);
            current.recycle();
            int[] fresh=reference;
            require(!cancelled && prior!=null && fresh!=null);
            reference=null;
            if(width!=oldWidth || height!=oldHeight)return changed(time,"reason=size old="+oldWidth+"x"+oldHeight+" new="+width+"x"+height);
            String delta=difference(prior,fresh,a,b,recipeScroll && ms>0 && a==c && b!=d);
            if(delta!=null)return changed(time,delta);
            require(!cancelled);
            if(SystemClock.elapsedRealtime()-time>=INPUT_LIMIT_MS)return changed(time,"reason=expired_after_capture");
            long started=SystemClock.elapsedRealtime();
            String first=input.send(0,x(a),y(b),x(c),y(d),ms,()->!cancelled);
            if(!twice || !first.isEmpty())return first;
            spaceTaps(started);
            if(cancelled)return "整理手势中断，结果待核对";
            long next=SystemClock.elapsedRealtime();
            String second=input.send(0,x(a),y(b),x(a),y(b),0,()->!cancelled);
            traceTaps("native",started,next);
            return second.isEmpty()?"":"整理手势中断，结果待核对";
        }catch(Exception e){cancel();return "原生屏已变化或画面过期，已停止操作";}
    }
}
