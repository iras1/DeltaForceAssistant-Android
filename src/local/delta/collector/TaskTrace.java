package local.delta.collector;

import android.graphics.Bitmap;
import android.os.SystemClock;

/** The collector owns each bitmap. Borrow it only until release and copy only for an incident. */
final class TaskTrace {
    final String id=java.util.UUID.randomUUID().toString().substring(0,12).replace("-","");
    final IncidentPolicy policy=new IncidentPolicy();
    private Bitmap current;
    private int epoch=-1;
    private long received;
    private String status="服务准备或等待任务开始";
    synchronized void track(Bitmap frame,long time,String step){
        epoch=Diagnostics.recording();
        current=epoch<0?null:frame;
        received=time;
        status=step;
    }
    synchronized void update(String step){
        if(epoch>=0 && epoch==Diagnostics.recording())status=step;
    }
    synchronized String state(){
        if(epoch<0 || epoch!=Diagnostics.recording())return "当前调试时段暂无已识别帧";
        return status+"\n留档时最近识别帧距今ms="+(received<=0?-1:SystemClock.elapsedRealtime()-received);
    }
    synchronized Bitmap snapshot(){
        if(epoch<0 || epoch!=Diagnostics.recording() || current==null || current.isRecycled())return null;
        try{return current.copy(Bitmap.Config.ARGB_8888,false);}
        catch(RuntimeException | OutOfMemoryError unavailable){return null;}
    }
    synchronized void release(Bitmap frame){
        if(frame==current)current=null;
        Diagnostics.release(frame);
    }
    synchronized void reset(){
        current=null;
        epoch=-1;
        status="等待新一轮画面";
        policy.sample(Diagnostics.recording(),false,SystemClock.elapsedRealtime());
    }
}
