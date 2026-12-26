package local.delta.collector;

import android.graphics.Bitmap;
import java.io.*;
import java.util.*;
import local.delta.bridge.OcrModel;

/** Recognizes one cropped text line using the upstream PP-OCRv6 CTC model. */
final class LegacyOcr implements AutoCloseable {
    private final OcrModel engine;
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

    LegacyOcr(MaaReader.Files assets) throws Exception {
        alphabet.add("");
        try (BufferedReader text = new BufferedReader(new InputStreamReader(assets.open("keys.txt"), "UTF-8"))) {
            String line;
            while ((line=text.readLine())!=null) alphabet.add(line);
        }
        alphabet.add(" ");
        try (InputStream model=assets.open("rec.onnx");
             ByteArrayOutputStream bytes=new ByteArrayOutputStream()) {
            byte[] block=new byte[65536]; int n;
            while((n=model.read(block))!=-1)bytes.write(block,0,n);
            engine=new OcrModel(bytes.toByteArray());
            height=engine.height;fixedWidth=engine.width;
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
        try{steps=engine.run(data,stride);}
        catch(IOException | LinkageError unavailable){
            // A failed crop is a miss.
            return "";
        }
        StringBuilder text=new StringBuilder();int last=-1,length=steps.length/2;
        if(centers.length<length)centers=new int[length];
        for(int t=0;t<length;t++){
            int best=steps[t];
            if(best!=last && best>0 && best<alphabet.size()){
                String value=alphabet.get(best).replace(" ","");
                if(!value.isEmpty()){
                    int start=text.length();
                    text.append(value);
                    if(text.length()>centers.length)centers=Arrays.copyOf(centers,text.length()+16);
                    float pos=(t+0.5f)*stride/length;
                    Arrays.fill(centers,start,text.length(),pos<width?x+Math.round(w*pos/width):-1);
                }
            }
            last=best;
        }
        line=text.toString();
        return line.trim();
    }
    static final class Line {
        final String text;final double score;
        Line(String text,double score){this.text=text;this.score=score;}
    }
    /** Second reading of a crop. Pads short lines, keeps spaces and reports the mean confidence.
     *  Independent of read(): no shared state, so both may run on one frame at the same time. */
    Line line(int[] image,int canvas,int x,int y,int w,int h)throws IOException{
        int stride=(int)(height*Math.max(320/48.0,(double)w/h));
        int width=Math.min((int)Math.ceil((double)height*w/h),stride),plane=stride*height;
        float[] data=new float[plane*3];
        float fx=(float)w/width,fy=(float)h/height;
        for(int row=0;row<height;row++){
            float v=Math.max(0,Math.min(h-1,(row+.5f)*fy-.5f));
            int top=(int)v,below=Math.min(h-1,top+1);
            float b=v-top;
            for(int col=0;col<width;col++){
                float u=Math.max(0,Math.min(w-1,(col+.5f)*fx-.5f));
                int left=(int)u,right=Math.min(w-1,left+1);
                float a=u-left;
                int p=image[(y+top)*canvas+x+left],q=image[(y+top)*canvas+x+right];
                int r=image[(y+below)*canvas+x+left],s=image[(y+below)*canvas+x+right];
                for(int k=0,at=row*stride+col;k<3;k++,at+=plane){
                    int bits=8*k;
                    float upper=(p>>bits&255)*(1-a)+(q>>bits&255)*a,lower=(r>>bits&255)*(1-a)+(s>>bits&255)*a;
                    data[at]=(upper*(1-b)+lower*b)/127.5f-1;
                }
            }
        }
        int[] steps=engine.run(data,stride);
        StringBuilder text=new StringBuilder();
        int last=0,count=0,length=steps.length/2;
        double total=0;
        for(int t=0;t<length;t++){
            int best=steps[t];
            if(best!=last && best>0 && best<alphabet.size()){
                text.append(alphabet.get(best));
                total+=Float.intBitsToFloat(steps[length+t]);count++;
            }
            last=best;
        }
        return new Line(text.toString().trim(),count==0?0:total/count);
    }
    public void close(){engine.close();}
}
