package local.delta.collector;

import android.content.Context;
import android.graphics.Bitmap;
import java.io.*;
import java.util.*;

/** Recognizes one cropped text line using the upstream PP-OCRv6 CTC model. */
final class LegacyOcr implements AutoCloseable {
    private static native long create(byte[] model,int[] geometry)throws IOException;
    private static native int[] infer(long handle,float[] data,int height,int stride)throws IOException;
    private static native void dispose(long handle);
    private long handle;
    private final List<String> alphabet=new ArrayList<>();
    private final int height;
    private final int fixedWidth;
    // Coordinates of decoded characters on the most recent OCR line. No screen-wide cache.
    private String line="";
    private int[] centers=new int[0];
    int wordCenter(String word){
        int i=line.indexOf(word);
        if(word.isEmpty() || i<0 || i!=line.lastIndexOf(word))return -1;
        int l=centers[i],r=centers[i+word.length()-1];
        return l<0 || r<l || (word.length()>1 && l==r)?-1:(l+r+1)/2;
    }

    LegacyOcr(Context context) throws Exception {
        alphabet.add("");
        try (BufferedReader text = new BufferedReader(new InputStreamReader(context.getAssets().open("keys.txt"), "UTF-8"))) {
            String line;
            while ((line=text.readLine())!=null) alphabet.add(line);
        }
        alphabet.add(" ");
        try (InputStream model=context.getAssets().open("rec.onnx");
             ByteArrayOutputStream bytes=new ByteArrayOutputStream()) {
            byte[] block=new byte[65536]; int n;
            while((n=model.read(block))!=-1)bytes.write(block,0,n);
            int[] geometry=new int[2];
            handle=create(bytes.toByteArray(),geometry);
            if(handle==0)throw new IOException("OCR unavailable");
            height=geometry[0];fixedWidth=geometry[1];
        }
    }
    String read(Bitmap frame,int x,int y,int w,int h) throws Exception {
        line="";
        if(x<0 || y<0 || w<=0 || h<=0 || x+w>frame.getWidth() || y+h>frame.getHeight())return "";
        Bitmap crop=Bitmap.createBitmap(frame,x,y,w,h);
        int width=Math.max(8,Math.min(960,Math.round(w*height/(float)h)));
        if(fixedWidth>0) width=Math.min(width,fixedWidth);
        Bitmap resized=Bitmap.createScaledBitmap(crop,width,height,true);
        int[] pixels=new int[width*height]; resized.getPixels(pixels,0,width,0,0,width,height);
        if(resized!=crop)resized.recycle();
        if(crop!=frame)crop.recycle();
        int stride=fixedWidth>0?fixedWidth:width;
        int plane=stride*height;
        float[] data=new float[plane*3];
        for(int row=0;row<height;row++)for(int col=0;col<width;col++){
            int p=pixels[row*width+col], i=row*stride+col;
            data[i]=(p&255)/127.5f-1;
            data[i+plane]=((p>>8)&255)/127.5f-1;
            data[i+plane*2]=((p>>16)&255)/127.5f-1;
        }
        int[] steps;
        try{steps=infer(handle,data,height,stride);}
        catch(IOException | LinkageError unavailable){
            // A failed crop is a miss. Let the caller use Maa on the same image.
            return "";
        }
        StringBuilder text=new StringBuilder();int last=-1;
        if(centers.length<steps.length)centers=new int[steps.length];
        for(int t=0;t<steps.length;t++){
            int best=steps[t];
            if(best!=last && best>0 && best<alphabet.size()){
                String value=alphabet.get(best).replace(" ","");
                if(!value.isEmpty()){
                    int start=text.length();
                    text.append(value);
                    if(text.length()>centers.length)centers=Arrays.copyOf(centers,text.length()+16);
                    float pos=(t+0.5f)*stride/steps.length;
                    Arrays.fill(centers,start,text.length(),pos<width?x+Math.round(w*pos/width):-1);
                }
            }
            last=best;
        }
        line=text.toString();
        return line.trim();
    }
    public void close(){if(handle!=0){dispose(handle);handle=0;}}
}
