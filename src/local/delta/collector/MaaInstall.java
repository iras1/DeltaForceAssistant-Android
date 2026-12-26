package local.delta.collector;

import android.content.Context;
import java.io.File;

/** APK-owned graph, templates and model. The round supplies data, never a graph or model. */
final class MaaInstall {
    private MaaInstall(){}
    static synchronized MaaReader open(Context app,RoundTerms round)throws Exception{
        // Up to 1.4 the model and templates were unpacked here. They are now read from the APK.
        File[] old=app.getNoBackupFilesDir().listFiles((dir,name)->name.matches("maa-[0-9a-f]{64}"));
        if(old!=null)for(File root:old)delete(root);
        return new MaaReader(round,app.getAssets()::open);
    }
    private static void delete(File file){
        File[] inside=file.listFiles();
        if(inside!=null)for(File child:inside)delete(child);
        file.delete();
    }
}
