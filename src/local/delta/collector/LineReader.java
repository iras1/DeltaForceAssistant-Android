package local.delta.collector;

import android.content.Context;
import android.graphics.Bitmap;

/** Visual fallback for the system profile chooser. Never opens a second ORT runtime. */
final class LineReader implements AutoCloseable {
    private final MaaReader reader;
    LineReader(Context app)throws Exception{reader=MaaInstall.open(app,RoundTerms.builtIn());}
    String read(Bitmap frame,int left,int top,int width,int height)throws Exception{
        return reader.line(frame,left,top,width,height);
    }
    @Override public void close(){reader.close();}
}
