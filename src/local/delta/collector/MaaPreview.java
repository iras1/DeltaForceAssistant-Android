package local.delta.collector;

import android.graphics.Bitmap;
import android.os.SystemClock;

/** No idle reader is retained between ticks. Android runs probes and rounds on one worker. */
final class MaaPreview {
    interface Current {boolean check() throws Exception;}
    final GameFrames frames;
    private final PreviewLink link;
    private GameArea area;
    private String last="";
    MaaPreview(GameFrames frames,boolean timedOut){
        this.frames=frames;
        link=new PreviewLink(timedOut);
    }
    private EntryMap.View read(MaaReader reader)throws Exception{
        long[] stamp=new long[2];
        Bitmap source=frames.snapshot(stamp),image=null;
        if(source==null)return null;
        try{
            area=GameArea.measure(source);
            image=area.normalized(source);
            return reader.preview(image,stamp[0],stamp[1],link.watching());
        }finally{
            if(image!=null && image!=source)image.recycle();
            source.recycle();
        }
    }
    private String changed(String message){
        if(last.equals(message))return "";
        last=message;
        return message;
    }
    String tick(Main app,Current current,MaaReader.Host input)throws Exception{
        try(MaaReader reader=MaaInstall.open(app,RoundTerms.builtIn())){
            String expected=null;
            for(int i=0;i<2;i++){
                EntryMap.View v=read(reader);
                String page=v==null?"Stale":v.page;
                if(i==1 && !current.check())return "";
                long now=SystemClock.elapsedRealtime();
                if(v!=null && now-v.frame.captured>=Waits.frame)page="Stale";
                LinkGate.Decision d=link.sample(now,v==null?-1:v.frame.id,page,expected);
                if(d==LinkGate.Decision.EXPIRED)return changed("连接超时，已停止本次重连");
                if(d==LinkGate.Decision.RESUME)return changed("网络已恢复");
                if(link.stopped())return "";
                if(d==LinkGate.Decision.CONFIRM || d==LinkGate.Decision.OK){
                    String error=reader.click(v.frame.id,v.x,v.y,d==LinkGate.Decision.OK?0:link.radius(),
                            (x,y)->input.perform(area.x(x),area.y(y)));
                    if(!"".equals(error))return "重连操作结果待核对";
                    last="";
                    return d==LinkGate.Decision.OK?"已点网络异常确定":"已点确认重连";
                }
                if(i==0 && PreviewLink.button(page)){
                    expected=page;
                    continue;
                }
                return "Wait".equals(page)?changed("正在重新连接，等待游戏恢复"):"";
            }
            return "";
        }
    }
}
