package local.delta.collector;

import android.content.Context;
import android.graphics.Bitmap;
import ai.onnxruntime.*;
import java.io.*;
import java.nio.FloatBuffer;
import java.util.*;

/** Recognizes one cropped text line using the upstream PP-OCRv6 CTC model. */
final class LineReader implements AutoCloseable {
    private final OrtEnvironment env = OrtEnvironment.getEnvironment();
    private final OrtSession session;
    private final List<String> alphabet = new ArrayList<>();
    private final String input;
    private final int height;
    private final int fixedWidth;

    LineReader(Context context) throws Exception {
        alphabet.add("");
        try (BufferedReader text = new BufferedReader(new InputStreamReader(context.getAssets().open("keys.txt"), "UTF-8"))) {
            String line;
            while ((line=text.readLine())!=null) alphabet.add(line);
        }
        alphabet.add(" ");
        try (InputStream model=context.getAssets().open("rec.onnx");
             ByteArrayOutputStream bytes=new ByteArrayOutputStream(); OrtSession.SessionOptions options=new OrtSession.SessionOptions()) {
            byte[] block=new byte[65536]; int n;
            while ((n=model.read(block))!=-1) bytes.write(block,0,n);
            options.setIntraOpNumThreads(2);
            session=env.createSession(bytes.toByteArray(),options);
        }
        input=session.getInputNames().iterator().next();
        long[] shape=((TensorInfo)session.getInputInfo().get(input).getInfo()).getShape();
        height=shape[2]>0?(int)shape[2]:48;
        fixedWidth=(int)shape[3];
    }

    String read(Bitmap frame,int x,int y,int w,int h) throws Exception {
        Bitmap crop=Bitmap.createBitmap(frame,x,y,w,h);
        int width=Math.max(8,Math.min(960,Math.round(w*height/(float)h)));
        if(fixedWidth>0) width=Math.min(width,fixedWidth);
        Bitmap resized=Bitmap.createScaledBitmap(crop,width,height,true);
        int[] pixels=new int[width*height]; resized.getPixels(pixels,0,width,0,0,width,height);
        if(resized!=crop)resized.recycle();crop.recycle();
        int stride=fixedWidth>0?fixedWidth:width;
        int plane=stride*height;
        float[] data=new float[plane*3];
        for(int row=0;row<height;row++)for(int col=0;col<width;col++){
            int p=pixels[row*width+col], i=row*stride+col;
            data[i]=(p&255)/127.5f-1;
            data[i+plane]=((p>>8)&255)/127.5f-1;
            data[i+plane*2]=((p>>16)&255)/127.5f-1;
        }
        try(OnnxTensor tensor=OnnxTensor.createTensor(env,FloatBuffer.wrap(data),new long[]{1,3,height,stride});
            OrtSession.Result result=session.run(Collections.singletonMap(input,tensor))){
            float[][] steps=((float[][][])result.get(0).getValue())[0];
            StringBuilder text=new StringBuilder();int last=-1;
            for(float[] scores:steps){
                int best=0;for(int i=1;i<scores.length;i++)if(scores[i]>scores[best])best=i;
                if(best!=last && best>0 && best<alphabet.size())text.append(alphabet.get(best));
                last=best;
            }
            return text.toString().replace(" ","").trim();
        }
    }
    public void close() throws OrtException {session.close();}
}
