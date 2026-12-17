package local.delta.collector;

import android.graphics.Bitmap;
import java.io.*;
import java.util.Arrays;

/** Run on Android with the built controller on the classpath. No live capture or input. */
public final class NativeScreenChecks {
    private static int count;
    private static void check(boolean value){
        if(!value)throw new AssertionError("native check "+(count+1));
        count++;
    }
    private static byte[] pixels(int w,int h)throws IOException{
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();
        DataOutputStream encoded=new DataOutputStream(bytes);
        for(int i:new int[]{w,h,1,1})encoded.writeInt(Integer.reverseBytes(i));
        for(int y=0;y<h;y++)for(int x=0;x<w;x++){
            encoded.writeByte(x);encoded.writeByte(y);encoded.writeByte(255-y);encoded.writeByte(255);
        }
        return bytes.toByteArray();
    }
    private static Bitmap read(byte[] data,int w,int h)throws IOException{
        return NativeCapture.raw(new ByteArrayInputStream(data),w,h);
    }
    private static void mustReject(byte[] data,int w,int h)throws IOException{
        try{read(data,w,h);throw new AssertionError("bad stream accepted");}
        catch(IOException expected){count++;}
    }
    public static void main(String[] args)throws Exception{
        for(int h:new int[]{1,31,32,33,64,79}){
            byte[] data=pixels(167,h);
            Bitmap b=read(data,167,h);
            check(b.getWidth()==167 && b.getHeight()==h);
            for(int y=0;y<h;y++)for(int x=0;x<167;x++)
                check(b.getPixel(x,y)==(0xff000000 | (x<<16) | (y<<8) | (255-y)));
            b.recycle();
            mustReject(Arrays.copyOf(data,data.length-1),167,h);
            mustReject(Arrays.copyOf(data,13),167,h);
            mustReject(data,166,h);mustReject(data,167,h+1);
            check(read(Arrays.copyOf(data,data.length+1),167,h)==null);
            data[12]=2;check(read(data,167,h)==null);
            data[12]=1;data[8]=4;check(read(data,167,h)==null);
        }
        String name="aaa test.game/.Main";
        String start="FocusedDisplayId: 0\ndisplayId=0, name='"+name+"'\n";
        String target="name="+name+", id=7, displayId=0, inputConfig=0x0, frame=[0,0][1440,3200]";
        String floating="name=abc test.shell/.Overlay, id=1, displayId=0, inputConfig=NOT_FOCUSABLE | TRUSTED_OVERLAY, touchableRegion=[200,500][540,1250], ownerUid=1000\n";
        String edge=floating.replace("[200,500][540,1250]","[1030,0][1440,117]");
        int[] middle={1400,720,1400,720};
        check(NativeLayers.clear(start+target,name,3200,1440,1,middle));
        check(!NativeLayers.clear(start+floating+target,name,3200,1440,1,null));
        check(!NativeLayers.clear(start+floating.replace("test.shell","other.vendor")+target,name,3200,1440,1,middle));
        check(!NativeLayers.clear(start+edge.replace("TRUSTED_OVERLAY","")+target,name,3200,1440,1,middle));
        check(NativeLayers.clear(start+edge+target,name,3200,1440,1,middle));
        check(!NativeLayers.clear(start+edge+target,name,3200,1440,1,new int[]{80,110,80,110}));
        check(!NativeLayers.clear(start+edge+target,name,3200,1440,3,new int[]{3100,1200,3100,1200}));
        check(!NativeLayers.clear(start+edge+target,name,3200,1440,1,new int[]{1500,110,10,110}));
        check(!NativeLayers.clear(start+edge.replace("[1440,117]","[1440,117][1,3][7,9]")+target,name,3200,1440,1,middle));
        check(NativeLayers.clear(start+edge.replace("[1030,0][1440,117]","<empty>")+target,name,3200,1440,1,middle));
        check(!NativeLayers.clear(start+floating+edge+target,name,3200,1440,1,middle));
        for(String bad:new String[]{start+floating.replace("NOT_FOCUSABLE","")+target,
                start+edge,start.replace("Id: 0","Id: 1")+target,start+target.replace("0x0","NOT_TOUCHABLE"),
                start+target.replace("aaa","bbb")}){
            try{NativeLayers.clear(bad,name,3200,1440,1,middle);throw new AssertionError("unsafe input");}
            catch(IOException expected){count++;}
        }
        check(NativeLayers.canWait(false,11900,2080));
        check(!NativeLayers.canWait(true,11900,2080));
        check(!NativeLayers.canWait(false,20000,2080));
        check(!NativeLayers.canWait(false,11900,4000));
        System.out.println("PASS "+count+" native pixel, stream and startup checks");
    }
}
