// Delta Assistant, 2026-12-21. Local IScreen and verified rish loader adapter for the Maa runtime.
// Retains the loader allowlist and app-specific two-way probe from 5cf4d30f.
package local.delta.collector;

import android.content.Context;
import android.os.IBinder;
import java.io.*;
import java.util.function.BooleanSupplier;
import java.util.zip.*;
import java.security.MessageDigest;
import com.aliothmoon.maafw.privileged.RemoteServiceHost;
import com.aliothmoon.maafw.privileged.RemoteServiceManager.Stage;

/** Supplies the app-specific service classes and callbacks. All backend lifetimes are owned by Maa. */
final class CompatLink extends RemoteServiceHost {
    interface Listener {
        void ready(IBinder service);
        void lost(String reason);
        default void status(String message){}
    }
    private final Context app;
    private final Listener listener;

    CompatLink(Context context,String purpose,boolean root,boolean retry,BooleanSupplier needed,Listener listener){
        super(context,purpose,root,retry,needed,CompatService.class,ScreenService.class,RootScreenService.class,IScreen.class);
        this.app=context.getApplicationContext();
        this.listener=listener;
    }
    @Override protected void log(String event){
        android.util.Log.i("DeltaControl",event);
        if(Diagnostics.enabled())Diagnostics.event(event);
    }
    @Override protected void probe(IBinder binder)throws Exception{
        // With no display this returns the idle sentinel and exercises the real guarded AIDL path.
        IScreen.Stub.asInterface(binder).virtualStartupFocus();
    }
    @Override public void ready(IBinder binder){listener.ready(binder);}
    @Override public void lost(String reason){listener.lost(reason);}
    @Override public void progress(Stage stage,String reason){
        log("bind.stage="+stage+(reason.isEmpty()?"":" reason="+reason));
        switch(stage){
            case ROOT_REQUEST: listener.status("正在请求 Root 并连接服务…");break;
            case ROOT_SERVICE: listener.status("独立进程未就绪，正在连接原 Root 服务");break;
            case INDEPENDENT: listener.status("正在连接独立控制服务…");break;
            case STANDARD: listener.status("正在改用 Shizuku 标准连接");break;
            case RETRY: listener.status("正在重新连接 Shizuku 控制服务…");break;
            case RISH: listener.status("Shizuku 常规连接两次超时，正在核验兼容连接");break;
            default: break;
        }
    }
    // Only verified loader bytes may execute inside the app UID. Unknown providers use the bundled loader.
    @Override protected void loadRish(File file)throws Exception{
        try(ZipFile z=new ZipFile(app.getPackageManager().getApplicationInfo(ShizukuSetup.PACKAGE,0).sourceDir);
            InputStream in=z.getInputStream(z.getEntry("assets/rish_shizuku.dex"))){
            if(copy(in,file))return;
        }catch(Exception unavailable){log("bundled-loader");}
        try(ZipInputStream z=new ZipInputStream(app.getAssets().open("shizuku.apk"))){
            ZipEntry entry;
            while((entry=z.getNextEntry())!=null){
                if("assets/rish_shizuku.dex".equals(entry.getName()) && copy(z,file))return;
            }
        }
        throw new IOException("loader");
    }
    private static boolean copy(InputStream in,File file)throws Exception{
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();
        byte[] buf=new byte[8192];int n;
        while((n=in.read(buf))!=-1){
            if(bytes.size()+n>1048576)return false;
            bytes.write(buf,0,n);
        }
        byte[] dex=bytes.toByteArray();
        String hash=new java.math.BigInteger(1,MessageDigest.getInstance("SHA-256").digest(dex)).toString(16);
        if(!hash.equals("1953c1fd9708904f8fc1f67774843b4cc3d03e5f2a578ff4d654d0625456bc28")
                && !hash.equals("99dbfa1998acf5092c7d9f17523157307755c7a70d04798df13ad702a390f1ab"))return false;
        try(FileOutputStream out=new FileOutputStream(file)){
            if(!file.setReadOnly())throw new IOException("read-only loader");
            out.write(dex);
        }
        return true;
    }
}
