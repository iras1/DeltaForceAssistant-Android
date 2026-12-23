package local.delta.collector;

import com.aliothmoon.maafw.domain.GesturePoint;
import com.aliothmoon.maafw.domain.UnlockGesture;
import com.aliothmoon.maafw.domain.UnlockStep;
import com.aliothmoon.maafw.remote.internal.ScreenGeometry;
import com.aliothmoon.maafw.remote.internal.TouchCoordMapper;
import com.aliothmoon.maafw.remote.internal.TouchDeviceInfo;
import com.aliothmoon.maafw.remote.internal.TouchStroke;
import com.aliothmoon.maafw.remote.internal.UnlockGestureCodec;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.util.ArrayList;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.List;

/** DGR2 interoperability for existing local recordings. No storage, logging or device access. */
final class GestureData {
    private GestureData() {}
    static final int MAGIC=0x44475232, TAP=0, LONG_PRESS=1, SWIPE=2;
    static final int MAX_GAP_MS=UnlockGestureCodec.MAX_GAP_MS,
            MAX_SWIPE_POINTS=UnlockGestureCodec.MAX_POINTS_PER_SWIPE, MAX_STEPS=UnlockGestureCodec.MAX_STEPS;

    static byte[] encode(List<TouchStroke> strokes,int minX,int maxX,int minY,int maxY,
                         int width,int height,int rotation)throws IOException{
        TouchDeviceInfo bounds=new TouchDeviceInfo("","",minX,maxX,minY,maxY);
        if(!bounds.getUsable() || width<=0 || height<=0)return null;
        ScreenGeometry screen=new ScreenGeometry(width,height,rotation);
        List<TouchStroke> mapped=TouchCoordMapper.INSTANCE.mapStrokes(strokes,bounds,screen);
        UnlockGesture gesture=UnlockGestureCodec.INSTANCE.build(mapped,screen);
        if(gesture.getSteps().isEmpty())return null;
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();
        DataOutputStream out=new DataOutputStream(bytes);
        out.writeInt(MAGIC);out.writeInt(width);out.writeInt(height);out.writeInt(rotation);
        out.writeInt(gesture.getSteps().size());
        for(UnlockStep step:gesture.getSteps()){
            if(step instanceof UnlockStep.Swipe){
                List<GesturePoint> points=((UnlockStep.Swipe)step).getPoints();
                out.writeByte(SWIPE);out.writeInt(step.getDelayBeforeMs());out.writeInt(points.size());
                for(GesturePoint p:points){out.writeInt(p.getX());out.writeInt(p.getY());out.writeInt(p.getTMs());}
            }else if(step instanceof UnlockStep.LongPress){
                UnlockStep.LongPress hold=(UnlockStep.LongPress)step;
                out.writeByte(LONG_PRESS);out.writeInt(hold.getDelayBeforeMs());
                out.writeInt(hold.getX());out.writeInt(hold.getY());out.writeInt(hold.getHoldMs());
            }else if(step instanceof UnlockStep.Tap){
                UnlockStep.Tap tap=(UnlockStep.Tap)step;
                out.writeByte(TAP);out.writeInt(tap.getDelayBeforeMs());
                out.writeInt(tap.getX());out.writeInt(tap.getY());
            }else throw new IOException("Unknown gesture type");
        }
        out.flush();
        return bytes.toByteArray();
    }

    private static int clamp(int v,int lo,int hi){return Math.max(lo,Math.min(hi,v));}

    // DGR2 stays encrypted on disk. Only the in-memory view changes.
    static UnlockGesture decode(byte[] value)throws IOException{
        DataInputStream in=new DataInputStream(new ByteArrayInputStream(value));
        if(value.length<20 || in.readInt()!=MAGIC)return null;
        int width=in.readInt(),height=in.readInt(),rotation=in.readInt(),count=in.readInt();
        if(width<=0 || height<=0 || count<=0 || count>MAX_STEPS)return null;
        List<UnlockStep> steps=new ArrayList<>();
        for(int i=0;i<count;i++){
            int kind=in.readUnsignedByte(),delay=clamp(in.readInt(),0,MAX_GAP_MS);
            if(kind==SWIPE){
                int n=in.readInt();
                if(n<1 || n>MAX_SWIPE_POINTS)return null;
                List<GesturePoint> points=new ArrayList<>();
                for(int k=0;k<n;k++)points.add(new GesturePoint(in.readInt(),in.readInt(),in.readInt()));
                steps.add(new UnlockStep.Swipe(points,delay));
            }else if(kind==TAP){
                steps.add(new UnlockStep.Tap(in.readInt(),in.readInt(),delay));
            }else if(kind==LONG_PRESS){
                steps.add(new UnlockStep.LongPress(in.readInt(),in.readInt(),clamp(in.readInt(),0,10000),delay));
            }else return null;
        }
        return new UnlockGesture(UnlockGesture.VERSION,width,height,rotation,steps);
    }

}
