package local.delta.bridge;

import java.io.IOException;

/** Runs the text model. A native library belongs to one class loader, so this class stays in the APK
 *  and both the built-in and an updated script call it. */
public final class OcrModel implements AutoCloseable {
    static {System.loadLibrary("delta_ocr");}
    private static native long create(byte[] model,int[] geometry)throws IOException;
    private static native int[] infer(long handle,float[] data,int height,int stride)throws IOException;
    private static native void dispose(long handle);
    private long handle;
    /** Input height, and input width or a value below 1 when any width is accepted. */
    public final int height,width;

    public OcrModel(byte[] model)throws IOException{
        int[] geometry=new int[2];
        handle=create(model,geometry);
        if(handle==0)throw new IOException("OCR unavailable");
        height=geometry[0];width=geometry[1];
    }
    /** Best class of every step, followed by the same number of probabilities as float bits. */
    public int[] run(float[] data,int stride)throws IOException{return infer(handle,data,height,stride);}
    @Override public void close(){if(handle!=0){dispose(handle);handle=0;}}
}
