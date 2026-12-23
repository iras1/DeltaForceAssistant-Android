// Local Delta Assistant adapter, 2026-12-21. Prefer Maa's new primary frame,
// retaining the original guarded raw/PNG capture for fallback and the system picker.
package local.delta.collector;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.PixelFormat;
import android.os.SystemClock;
import java.io.*;
import java.nio.ByteBuffer;
import java.util.Timer;
import java.util.TimerTask;
import java.util.concurrent.Callable;

/** One in-memory primary-display capture. Use captured dimensions for gameplay and fixed dimensions for picker samples. */
final class NativeCapture {
    private static final Timer TIMEOUTS=new Timer("native-frame-deadline",true);
    private volatile Process active;
    private volatile boolean cancelled;
    private boolean png,retryPng;
    private final Callable<Bitmap> mirror;
    private final Runnable stopMirror;

    NativeCapture(){this(null,null);}
    NativeCapture(Callable<Bitmap> mirror,Runnable stopMirror){
        this.mirror=mirror;
        this.stopMirror=stopMirror;
    }

    void cancel(){
        cancelled=true;
        Process child=active;
        if(child!=null)child.destroy();
        if(stopMirror!=null)stopMirror.run();
    }

    private static int little(DataInputStream in)throws IOException{
        return Integer.reverseBytes(in.readInt());
    }

    // Accept only the measured packed, little-endian RGBA8888/sRGB layout. No full
    // second byte array, no nearest-neighbour sampling, no change to OCR scaling.
    static Bitmap raw(InputStream stream,int width,int height)throws IOException{
        DataInputStream in=new DataInputStream(new BufferedInputStream(stream,65536));
        int w=little(in),h=little(in);
        if(width==0 && height==0){width=w;height=h;}
        else if(w!=width || h!=height)throw new IOException("屏幕尺寸已变化");
        if(little(in)!=PixelFormat.RGBA_8888 || little(in)!=1)return null;
        if(width<1 || height<1 || width>8192 || (long)width*height>16777216L)
            throw new IOException("原生屏画面尺寸无效");
        Bitmap out=Bitmap.createBitmap(width,height,Bitmap.Config.ARGB_8888);
        Bitmap strip=null;
        boolean complete=false;
        try{
            int rows=Math.min(32,height);
            strip=Bitmap.createBitmap(width,rows,Bitmap.Config.ARGB_8888);
            if(strip.getRowBytes()!=width*4)return null;
            ByteBuffer data=ByteBuffer.allocate(width*4*rows);
            Canvas canvas=new Canvas(out);
            for(int y=0;y<height;y+=rows){
                in.readFully(data.array(),0,width*4*Math.min(rows,height-y));
                data.rewind();
                strip.copyPixelsFromBuffer(data);
                // Canvas clips the last strip to the true height.
                canvas.drawBitmap(strip,0,y,null);
            }
            if(in.read()!=-1)return null;
            complete=true;
            return out;
        }finally{
            if(strip!=null)strip.recycle();
            if(!complete)out.recycle();
        }
    }

    // A null result requests a new, fully guarded capture in PNG format. A
    // truncated stream, changed dimensions, timeout or cancellation fails closed.
    Bitmap take(int width,int height)throws Exception{
        if(cancelled)throw new InterruptedIOException();
        if(mirror!=null && !retryPng && width==0 && height==0){
            Bitmap fresh=mirror.call();
            if(cancelled){
                if(fresh!=null)fresh.recycle();
                throw new InterruptedIOException();
            }
            if(fresh!=null)return fresh;
        }
        retryPng=false;
        Process child=png?new ProcessBuilder("/system/bin/screencap","-p").start()
                         :new ProcessBuilder("/system/bin/screencap").start();
        active=child;
        TimerTask timeout=new TimerTask(){public void run(){child.destroy();}};
        long started=SystemClock.elapsedRealtime();
        TIMEOUTS.schedule(timeout,4200);
        Bitmap result=null;
        try(InputStream in=child.getInputStream()){
            if(cancelled)throw new InterruptedIOException();
            result=png?BitmapFactory.decodeStream(in):raw(in,width,height);
            if(!png && result==null && !cancelled && SystemClock.elapsedRealtime()-started<4200){
                png=true;
                retryPng=true;
                return null;
            }
            if(result==null || (width>0 && (result.getWidth()!=width || result.getHeight()!=height)) ||
                    child.waitFor()!=0 || cancelled || SystemClock.elapsedRealtime()-started>=4200)
                throw new IOException("原生屏取图失败");
            Bitmap ready=result;
            result=null;
            return ready;
        }finally{
            timeout.cancel();
            active=null;
            child.destroy();
            if(result!=null)result.recycle();
        }
    }
}
