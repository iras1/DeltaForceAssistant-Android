package local.delta.collector;

import android.graphics.Bitmap;
import android.os.SystemClock;
import java.io.*;
import java.util.*;
import java.util.zip.*;

/** Owns at most three copies of frames already handed to the game recognizer. No screen capture API. */
final class DebugFrames {
    private static final class Sample {
        final Bitmap image;
        final long when=System.currentTimeMillis(),elapsed=SystemClock.elapsedRealtime(),number;
        final String display,step;
        final boolean flat;
        Sample(Bitmap image,long number,boolean primary,String step){
            this.image=image;this.number=number;this.step=step;
            display=primary?"原生屏":"虚拟屏";
            flat=uniformSamples(image);
        }
        // Keep a previous rendered scene when the latest sample is a blank transition.
        private static boolean uniformSamples(Bitmap image){
            int w=image.getWidth(),h=image.getHeight();
            int sample=image.getPixel(w/2,h/2);
            for(int row=1;row<6;row++)for(int col=1;col<10;col++)
                if(image.getPixel(w*col/10,h*row/6)!=sample)return false;
            return true;
        }
    }
    private Sample latest,earlier,action;
    private String task="-",step="等待游戏画面",lastInput="";
    private boolean frozen,pinned;
    // Reuse the earlier-frame slot. Never allocate another bitmap or capture outside the game.
    synchronized void pinWarning(){
        if(frozen || pinned || latest==null)return;
        Sample old=earlier;
        earlier=latest.flat && old!=null && !old.flat?old:latest;
        pinned=true;
        retire(old);
    }
    synchronized void begin(String task){
        if(frozen)return;
        clear();this.task=task;
        step="等待游戏画面";lastInput="";
    }
    synchronized void progress(String s){
        if(frozen)return;
        String safe=DebugStore.safeRun(s).trim();
        if(!safe.isEmpty())step=safe.substring(0,Math.min(200,safe.length()));
    }
    private void retire(Sample old){
        if(old!=null && old!=latest && old!=earlier && old!=action)Diagnostics.release(old.image);
    }
    synchronized void remember(String id,String pkg,Bitmap image,long frame,boolean primary){
        if(frozen || !task.equals(id) || "-".equals(id) || !GuidePolicy.GAME.equals(pkg) ||
                image==null || image.isRecycled() || latest!=null && latest.number==frame)return;
        if(image.getWidth()>2560 || image.getHeight()>1440)return;
        Sample next;
        try{
            Bitmap copy=image.copy(Bitmap.Config.ARGB_8888,false);
            if(copy==null)return;
            next=new Sample(copy,frame,primary,step);
        }catch(OutOfMemoryError | RuntimeException unavailable){return;}
        Sample old=earlier,previous=latest;
        if(!pinned && previous!=null && (earlier==null || (!previous.flat &&
                (next.flat || earlier.flat || next.elapsed-earlier.elapsed>=1500))))earlier=previous;
        latest=next;
        retire(previous);retire(old);
    }
    private long shotAt=-1,shotNumber=-1;
    private int[] shotGrid;
    long shotFrame(){return shotNumber;}
    /** A smaller copy of the latest picture. An unchanged one is left out unless a tap follows. */
    synchronized Bitmap shot(boolean tap){
        if(frozen || latest==null || latest.number==shotNumber || !tap && shotAt>=0 && latest.elapsed-shotAt<1500)return null;
        Bitmap from=latest.image,small=Bitmap.createScaledBitmap(from,Math.round(from.getWidth()*540f/from.getHeight()),540,true);
        if(small==from)small=from.copy(Bitmap.Config.ARGB_8888,false);
        int[] grid=new int[32*18];
        long change=0;
        for(int i=0;i<grid.length;i++){
            int c=grid[i]=small.getPixel((i%32*2+1)*small.getWidth()/64,(i/32*2+1)*small.getHeight()/36);
            if(shotGrid!=null)change+=Math.abs((c>>8&255)-(shotGrid[i]>>8&255));
        }
        if(!tap && shotGrid!=null && change<grid.length*2L){small.recycle();return null;}
        shotGrid=grid;shotAt=latest.elapsed;shotNumber=latest.number;
        return small;
    }
    synchronized void beforeInput(String id,int x,int y,int ex,int ey,int duration){
        if(frozen || !task.equals(id) || latest==null)return;
        Sample old=action;action=latest;retire(old);
        lastInput="请求触控 ("+x+", "+y+") → ("+ex+", "+ey+")，"+duration+" ms，是否送达见日志";
    }
    synchronized void freeze(){frozen=true;}
    synchronized boolean empty(){return latest==null;}
    synchronized void clear(){
        for(Sample s:new Sample[]{latest,earlier,action})if(s!=null)Diagnostics.release(s.image);
        latest=earlier=action=null;pinned=false;
        task="-";
    }
    synchronized void append(ZipOutputStream zip)throws IOException{
        StringBuilder index=new StringBuilder("任务 ").append(task).append("。仅使用本轮识别过的游戏帧，时间为设备时间。\n");
        if(latest==null)index.append("没有可用的游戏识别帧，未补拍当前屏幕。\n");
        Sample[] samples={latest,action,earlier};
        String[] paths={"screen.png","frames/before-input.png","frames/earlier.png"};
        String[] titles={"最近识别帧","请求触控前",pinned?"首次警告附近":"较早识别帧"};
        for(int i=0;i<samples.length;i++){
            Sample s=samples[i];
            if(s==null)continue;
            int match=i;
            for(int j=0;j<i;j++)if(samples[j]!=null && s.image.sameAs(samples[j].image)){match=j;break;}
            index.append(titles[i]).append("  ").append(paths[match]).append("  ").append(s.display)
                    .append("  ").append(s.image.getWidth()).append("×").append(s.image.getHeight())
                    .append("  帧号 ").append(s.number).append("  ")
                    .append(java.time.Instant.ofEpochMilli(s.when).atZone(java.time.ZoneId.systemDefault()))
                    .append("  ").append(s.step).append(s.flat?"  [采样点同色，可能是转场或黑屏]":"").append('\n');
            if(i==1)index.append(lastInput).append('\n');
            if(match!=i)continue;
            zip.putNextEntry(new ZipEntry(paths[i]));
            if(!s.image.compress(Bitmap.CompressFormat.PNG,100,zip))throw new IOException("frame export");
            zip.closeEntry();
        }
        SessionFiles.text(zip,"frames/index.txt",index.toString());
    }
}
