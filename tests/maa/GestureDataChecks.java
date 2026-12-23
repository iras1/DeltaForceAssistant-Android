package local.delta.collector;

import com.aliothmoon.maafw.remote.internal.TouchStreamParser;
import com.aliothmoon.maafw.domain.UnlockGesture;
import com.aliothmoon.maafw.remote.internal.UnlockGestureReplay;
import java.io.*;
import java.util.*;
import java.security.MessageDigest;

/** Generated coordinates only. Baseline is the pure DGR2 encoder in 1.2.0 (7721b12e).
 * Covers single-touch, MT A / B, repeated positions, lift at end, long traces and rotations. */
public final class GestureDataChecks {
    private static final String EXPECTED="633ec348c7aa813e281d489979b6a8b61bb576f8de0397440697f67988d56649";
    private static byte[] sample(int seed,int rotation) throws Exception {
        Random r=new Random(seed);
        TouchStreamParser p=new TouchStreamParser();
        int t=0, mode=seed%3;
        for(int step=0;step<(seed%17==0?68:6);step++){
            int x=r.nextInt(4096), y=r.nextInt(8192);
            int count=step%3==2?(step==2 && seed%4==0?1500:30):1;
            if(mode==0)p.onEvent(1,0x14a,1,t);
            if(mode==2) {
                p.onEvent(3,0x2f,3,t);
                p.onEvent(3,0x39,step+1,t);
            }
            for(int n=0;n<count;n++){
                if(count>1 && n%4!=0){x=r.nextInt(4096);y=r.nextInt(8192);}
                if(mode!=2 || step%4!=1){
                    p.onEvent(3,mode==0?0:0x35,x,t);
                    p.onEvent(3,mode==0?1:0x36,y,t);
                }
                if(mode==1){
                    p.onEvent(0,2,0,t);
                    p.onEvent(3,0x35,r.nextInt(4096),t);
                    p.onEvent(3,0x36,r.nextInt(8192),t);
                }
                p.onEvent(0,0,0,t);
                t+=r.nextInt(12);
            }
            t+=step%3==1?600:30;
            if(step==5 && seed%7==0)break;
            if(mode==0)p.onEvent(1,0x14a,0,t);
            if(mode==2)p.onEvent(3,0x39,-1,t);
            p.onEvent(0,0,0,t);t+=r.nextInt(3000);
        }
        p.finish(t);
        return GestureData.encode(p.getStrokes(),0,4095,0,8191,1080,2400,rotation);
    }
    public static void main(String[] args)throws Exception {
        MessageDigest digest=MessageDigest.getInstance("SHA-256");
        for(int seed=0;seed<192;seed++)for(int rotation=0;rotation<4;rotation++){
            byte[] data=sample(seed,rotation);
            DataInputStream in=new DataInputStream(new ByteArrayInputStream(data));
            if(in.readInt()!=0x44475232 || in.readInt()!=1080 || in.readInt()!=2400 || in.readInt()!=rotation)
                throw new AssertionError("DGR2 header");
            int count=in.readInt();
            if(count<=0 || count>64)throw new AssertionError("step bounds");
            UnlockGesture decoded=GestureData.decode(data);
            if(decoded==null || decoded.getSteps().size()!=count || decoded.getRotation()!=rotation)
                throw new AssertionError("DGR2 decode");
            if(UnlockGestureReplay.INSTANCE.timeline(decoded,720,1600).isEmpty())
                throw new AssertionError("Maa timeline");
            digest.update(data);
        }
        StringBuilder actual=new StringBuilder();
        for(byte b:digest.digest())actual.append(String.format(Locale.ROOT,"%02x",b&255));
        if(!EXPECTED.equals(actual.toString()))throw new AssertionError("Synthetic DGR2 compatibility");
        System.out.println("PASS 768 synthetic gesture traces byte-identical to 1.2.0 across rotations and input protocols, decoded and scaled by Maa");
    }
}
