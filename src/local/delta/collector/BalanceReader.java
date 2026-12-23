package local.delta.collector;

import android.graphics.Bitmap;

/** Only the first amount next to the silver icon. No price or spending decisions here. */
final class BalanceReader {
    private final HaffEvidence evidence=new HaffEvidence();
    private final int[] pixels=new int[HaffEvidence.W*HaffEvidence.H];
    private long seen=-1,next;
    private int height=12;
    long captured=-1;
    String value="";
    void invalidate(){
        next=0;evidence.reset();
    }
    boolean sample(Bitmap image,Round.Frame frame,long now,EntryMap.Graph graph)throws Exception{
        if(frame.id<=seen || frame.captured<next || now-frame.captured>3000)return false;
        seen=frame.id;
        next=frame.captured+180;
        int start=image.getWidth()-HaffEvidence.W;
        image.getPixels(pixels,0,HaffEvidence.W,start,0,HaffEvidence.W,HaffEvidence.H);
        String candidate=evidence.detect(pixels,(x,y,w,h)->{
            height=height==12?14:12;
            return OverviewSync.text(graph,start+x,y+h/2-height,w,2*height,image.getWidth());
        });
        if(!evidence.confirm(frame.id,frame.captured,now,candidate))return false;
        captured=frame.captured;value=candidate;next=now+10000;
        return true;
    }
}
