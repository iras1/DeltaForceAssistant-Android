package local.delta.collector;

import android.content.Context;
import android.os.*;
import java.io.*;
import java.util.UUID;
import java.util.zip.*;
import java.security.MessageDigest;
import java.util.concurrent.atomic.AtomicBoolean;
import moe.shizuku.server.IShizukuService;
import rikka.shizuku.Shizuku;

/** Owns one foreground rish client until release. The ordinary route never starts this process. */
final class CompatLink {
    interface Listener {
        void ready(IBinder service);
        void lost(String reason);
    }
    static boolean granted(IBinder source){
        try{
            return source!=null && source==Shizuku.getBinder() && source.pingBinder()
                && IShizukuService.Stub.asInterface(source).checkSelfPermission();
        }catch(Exception e){return false;}
    }
    final IBinder source;
    private final Context app;
    private final Handler ui=new Handler(Looper.getMainLooper());
    private final Listener listener;
    private final String nonce=UUID.randomUUID().toString().replace("-","");
    private final AtomicBoolean failed=new AtomicBoolean();
    private final AtomicBoolean claimed=new AtomicBoolean(),registered=new AtomicBoolean(),closed=new AtomicBoolean();
    private final long start=SystemClock.elapsedRealtime();
    private volatile int uid=-1,pid;
    private volatile java.lang.Process process;
    private volatile IBinder peer;
    private final IBinder.DeathRecipient death=()->fail("服务进程已退出");
    private final IBinder.DeathRecipient stopped=()->fail("Shizuku 已停止");
    private final Runnable watch=new Runnable(){
        public void run(){
            if(closed.get())return;
            new Thread(()->{
                if(!authorized())fail("Shizuku 服务或授权已失效");
                else if(!closed.get())ui.postDelayed(this,3000);
            },"compat-grant").start();
        }
    };
    CompatLink(Context app,IBinder source,Listener listener){
        this.app=app.getApplicationContext();this.source=source;this.listener=listener;
    }
    private void log(String stage){
        String event="bind.compat "+stage+" ms="+(SystemClock.elapsedRealtime()-start);
        android.util.Log.i("DeltaControl",event);
        if(Diagnostics.enabled())Diagnostics.event(event);
    }
    boolean available(){return !closed.get() && !failed.get() && source==Shizuku.getBinder();}
    boolean authorized(){return !closed.get() && !failed.get() && granted(source) && !closed.get() && !failed.get();}
    boolean claim(int caller,int processId,String token){
        if(caller!=uid || processId<=0 || !nonce.equals(token) || closed.get() || failed.get() ||
                !claimed.compareAndSet(false,true))return false;
        pid=processId;log("lease");return true;
    }
    final Binder owner=new Binder(){
        @Override protected boolean onTransact(int code,Parcel data,Parcel reply,int flags)throws RemoteException{
            if(reply==null || Binder.getCallingUid()!=uid || Binder.getCallingPid()!=pid || pid<=0)
                throw new SecurityException();
            data.enforceInterface(CompatProvider.OWNER);
            long id=Binder.clearCallingIdentity();
            try{
                boolean ok=authorized();
                if(!ok)fail("Shizuku 服务或授权已失效");
                if(code==CompatProvider.REGISTER && ok){
                    IBinder remote=data.readStrongBinder();
                    if(remote==null || remote instanceof Binder || !registered.compareAndSet(false,true)
                            || !"local.delta.collector.IScreen".equals(remote.getInterfaceDescriptor()))
                        throw new SecurityException();
                    remote.linkToDeath(death,0);
                    peer=remote;
                    if(closed.get()){unlink(remote,death);ok=false;}
                    else {
                        log("registered");
                        new Thread(()->verify(remote),"compat-confirm").start();
                    }
                }else if(code!=CompatProvider.VALID && code!=CompatProvider.REGISTER)return false;
                reply.writeNoException();reply.writeInt(ok?1:0);return true;
            }finally{Binder.restoreCallingIdentity(id);}
        }
    };
    private void verify(IBinder remote){
        try{
            if(!authorized())throw new SecurityException();
            // With no display this only returns the idle sentinel. Exercise the actual guarded AIDL path.
            IScreen.Stub.asInterface(remote).virtualStartupFocus();
            if(!authorized())throw new SecurityException();
            log("confirmed");
            ui.post(()->{
                if(closed.get() || failed.get())return;
                if(remote.isBinderAlive())listener.ready(remote);
                else fail("兼容服务握手中断");
            });
        }catch(Exception e){fail("兼容服务双向校验失败");}
    }
    void start(){
        if(closed.get())return;
        if(!CompatProvider.active.compareAndSet(null,this)){fail("已有兼容连接");return;}
        if(closed.get()){CompatProvider.active.compareAndSet(this,null);return;}
        new Thread(this::run,"compat-rish").start();
    }
    private void run(){
        File dex=null;
        try{
            source.linkToDeath(stopped,0);
            if(!authorized()){fail("Shizuku 服务或授权已失效");return;}
            uid=IShizukuService.Stub.asInterface(source).getUid();
            dex=File.createTempFile("control-", ".dex",app.getCodeCacheDir());
            loader(dex);
            String path=app.getPackageCodePath();
            String command="exec /system/bin/env CLASSPATH='"+path.replace("'","'\\''")+
                "' /system/bin/app_process /system/bin --nice-name=delta_compat local.delta.collector.CompatService";
            ProcessBuilder builder=new ProcessBuilder("/system/bin/app_process","-Djava.class.path="+dex.getAbsolutePath(),
                "/system/bin","--nice-name=delta_compat_client","rikka.shizuku.shell.ShizukuShellLoader","-c",command);
            builder.environment().put("RISH_APPLICATION_ID",app.getPackageName());
            builder.redirectErrorStream(true);
            if(!authorized()){fail("启动前授权已失效");return;}
            log("start");
            java.lang.Process child=builder.start();
            process=child;
            if(closed.get())return;
            try(OutputStream out=child.getOutputStream()){
                out.write((nonce+"\n").getBytes("US-ASCII"));
            }
            ui.post(watch);
            // Drain both streams without retaining framework or application output.
            try(InputStream pipe=child.getInputStream()){
                byte[] buf=new byte[2048];while(pipe.read(buf)!=-1){}
            }
            int status=child.waitFor();
            log("exit="+status);
            fail(registered.get()?"兼容服务已退出":"兼容进程未完成连接");
        }catch(Exception e){
            log("error="+e.getClass().getSimpleName());
            fail("无法启动兼容通道");
        }finally{
            unlink(source,stopped);
            terminate(process);
            if(dex!=null && dex.exists() && !dex.delete())log("cache.cleanup.failed");
        }
    }
    // Only verified loader bytes may execute inside the app UID. Unknown providers use the bundled loader.
    private void loader(File file)throws Exception{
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
    private void fail(String reason){
        if(closed.get() || !failed.compareAndSet(false,true))return;
        log("failed "+reason);
        ui.post(()->{if(!closed.get()){close();listener.lost(reason);}});
    }
    private static void unlink(IBinder b,IBinder.DeathRecipient d){
        if(b!=null)try{b.unlinkToDeath(d,0);}catch(RuntimeException ignored){}
    }
    private static void terminate(java.lang.Process p){
        if(p!=null && p.isAlive())p.destroyForcibly();
    }
    void close(){
        if(!closed.compareAndSet(false,true))return;
        CompatProvider.active.compareAndSet(this,null);
        ui.removeCallbacks(watch);
        IBinder b=peer;
        unlink(b,death);
        log("release");
        if(b==null){terminate(process);return;}
        new Thread(()->{
            Parcel data=Parcel.obtain(),reply=Parcel.obtain();
            try{b.transact(CompatService.STOP,data,reply,0);}catch(Exception ignored){}
            finally{data.recycle();reply.recycle();}
        },"compat-stop").start();
        ui.postDelayed(()->terminate(process),1500);
    }
}
