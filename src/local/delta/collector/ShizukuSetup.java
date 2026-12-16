package local.delta.collector;

import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.provider.Settings;
import java.io.*;
import java.security.MessageDigest;
import java.util.concurrent.atomic.AtomicBoolean;

final class ShizukuSetup {
    static final String PACKAGE="moe.shizuku.privileged.api";
    static final String HASH="6e273ab0e991c4e79bc8b1bbb9b9dd739ccac1a8712a541a214078886b7b790f";
    private static final AtomicBoolean busy=new AtomicBoolean();

    static boolean installed(Main app){
        try{app.getPackageManager().getApplicationInfo(PACKAGE,0);return true;}
        catch(PackageManager.NameNotFoundException missing){return false;}
        catch(SecurityException denied){return true;}
    }

    private static ControlAccess.ManagerAction action(Main app){
        boolean running=app.shizukuRunning();
        return ControlAccess.managerAction(installed(app),running,running && app.shizukuGranted());
    }

    static void select(Main app){
        ControlAccess.ManagerAction next=action(app);
        if(next==ControlAccess.ManagerAction.AUTHORIZE){app.authorizeService();return;}
        if(next==ControlAccess.ManagerAction.OPEN){
            Intent open=app.getPackageManager().getLaunchIntentForPackage(PACKAGE);
            try{
                if(open==null){app.msg("请在系统设置中启用 Shizuku。");return;}
                app.startActivity(open);
            }catch(RuntimeException e){app.msg("请手动打开 Shizuku，启动服务后返回授权。");}
            return;
        }
        new AlertDialog.Builder(app).setTitle("安装 Shizuku？")
            .setMessage("助手内附 Shizuku 官方版 13.6.0，无需联网下载。请在系统安装界面确认，安装后打开 Shizuku 并启动服务，再回到首页授权。使用 Root 可跳过此步。")
            .setPositiveButton("继续安装",(d,w)->prepare(app))
            .setNegativeButton("取消",null).show();
    }

    private static void prepare(Main app){
        if(action(app)!=ControlAccess.ManagerAction.INSTALL){app.msg("Shizuku 已可用，请返回首页查看状态。");return;}
        if(!app.getPackageManager().canRequestPackageInstalls()){
            new AlertDialog.Builder(app).setTitle("需要安装应用权限")
                .setMessage("请允许特勤处助手安装应用，然后返回首页再点「安装」。取消不会影响 Root 模式。")
                .setPositiveButton("去设置",(d,w)->{
                    try{app.startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:"+app.getPackageName())));}
                    catch(RuntimeException e){app.msg("请在系统设置中手动允许安装应用。");}
                }).setNegativeButton("取消",null).show();
            return;
        }
        if(!busy.compareAndSet(false,true))return;
        new Thread(()->{
            try{
                try(InputStream in=app.getAssets().open("shizuku.apk")){
                    copyVerified(in,UpdateProvider.manager(app));
                }
                app.runOnUiThread(()->{
                    if(app.isFinishing() || app.isDestroyed() || !app.canShowInstaller())return;
                    if(action(app)!=ControlAccess.ManagerAction.INSTALL)return;
                    try{
                        app.startActivity(new Intent(Intent.ACTION_VIEW)
                            .setDataAndType(UpdateProvider.MANAGER,UpdateProvider.TYPE)
                            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));
                    }catch(RuntimeException e){app.msg("无法打开系统安装器，请检查安装权限。");}
                });
            }catch(Exception e){
                app.runOnUiThread(()->{if(!app.isDestroyed())app.msg("内置安装包读取或校验失败，已取消安装。");});
            }finally{busy.set(false);}
        },"prepare-shizuku").start();
    }

    static void copyVerified(InputStream in,File target)throws Exception{
        File part=File.createTempFile("shizuku-",".part",target.getParentFile());
        try{
            MessageDigest sha=MessageDigest.getInstance("SHA-256");
            try(OutputStream out=new FileOutputStream(part)){
                byte[] buf=new byte[32768];
                for(int n;(n=in.read(buf))!=-1;){out.write(buf,0,n);sha.update(buf,0,n);}
            }
            byte[] bytes=sha.digest();
            for(int i=0;i<bytes.length;i++)
                if((bytes[i]&255)!=Integer.parseInt(HASH.substring(i*2,i*2+2),16))
                    throw new IOException("Invalid Shizuku digest");
            java.nio.file.Files.move(part.toPath(),target.toPath(),
                java.nio.file.StandardCopyOption.ATOMIC_MOVE,java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        }finally{part.delete();}
    }
}

