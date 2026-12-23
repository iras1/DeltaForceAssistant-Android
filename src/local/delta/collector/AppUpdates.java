package local.delta.collector;

import android.app.AlertDialog;
import android.content.*;
import android.content.pm.*;
import android.net.Uri;
import android.widget.*;
import org.json.*;
import java.io.*;
import java.net.URL;
import java.security.MessageDigest;
import javax.net.ssl.HttpsURLConnection;

final class AppUpdates {
    static final String REPO="iras1/DeltaForceAssistant-Android";
    static final String PAGE="https://github.com/"+REPO+"/releases";
    static final String API="https://api.github.com/repos/"+REPO+"/releases/latest";
    private static final String CERT="aec0e10785a494076b2dfcb2a20d9eeb5135e784d166e74bdcd151a6088fe954";
    static final String BUTTON="检查更新";
    private final Main app;
    private boolean checking;
    private static final java.util.concurrent.atomic.AtomicBoolean fetching=new java.util.concurrent.atomic.AtomicBoolean();
    private long last;
    private Result cached;
    private boolean requested, pending;
    void onFocus(){
        if(pending && visible()){
            pending=false;
            if(android.os.SystemClock.elapsedRealtime()-last<86400000L)show(cached,requested);
        }
    }

    AppUpdates(Main app){this.app=app;}
    static final class Result {
        String message, name, tag, digest;
        int code;
        long size;
        boolean retry;
        Result(String text){message=text;}
    }

    void check(boolean manual){
        if(!app.canStartTask()){
            if(manual)toast("请在任务结束、服务空闲时检查更新");
            return;
        }
        if(checking){
            requested|=manual;
            if(manual)toast("正在检查更新…");
            return;
        }
        SharedPreferences prefs=app.getPreferences(0);
        long now=System.currentTimeMillis();
        if(!manual && !UpdatePolicy.due(now,prefs.getLong("updateTime",0),prefs.getBoolean("updateRetry",false)))return;
        if(manual && cached!=null && android.os.SystemClock.elapsedRealtime()-last<60000){
            show(cached,true);
            return;
        }
        pending=false;
        checking=true;
        requested=manual;
        if(manual)toast("正在检查更新…");
        prefs.edit().putLong("updateTime",now).putBoolean("updateRetry",true).apply();
        new Thread(()->{
            Result result=query();
            app.runOnUiThread(()->{
                checking=false;
                cached=result;
                prefs.edit().putBoolean("updateRetry",result.retry).apply();
                last=android.os.SystemClock.elapsedRealtime();
                show(result,requested);
            });
        },"release-check").start();
    }

    private static HttpsURLConnection connect(String address)throws IOException{
        HttpsURLConnection c=(HttpsURLConnection)new URL(address).openConnection();
        c.setUseCaches(false);
        c.setInstanceFollowRedirects(false);
        c.setConnectTimeout(10000);
        c.setReadTimeout(15000);
        c.setRequestProperty("User-Agent","TeqinchuAssistant-Android");
        return c;
    }

    private Result query(){
        try{
            HttpsURLConnection c=connect(API);
            try{
                int status=c.getResponseCode();
                if(status!=200){
                    Result failure=new Result(UpdatePolicy.failure(status));
                    failure.retry=status>=500 || status==408;
                    return failure;
                }
                try(InputStream in=c.getInputStream();ByteArrayOutputStream data=new ByteArrayOutputStream()){
                    byte[] buf=new byte[8192];
                    for(int n;(n=in.read(buf))!=-1;){
                        if(data.size()+n>1048576)throw new IOException();
                        data.write(buf,0,n);
                    }
                    long installed=app.getPackageManager().getPackageInfo(app.getPackageName(),0).getLongVersionCode();
                    return parse(new JSONObject(data.toString("UTF-8")),installed);
                }
            }finally{c.disconnect();}
        }catch(Exception e){Result failure=new Result("暂时无法获取版本信息，请检查网络或稍后重试。");
            failure.retry=true;
            return failure;}
    }

    static Result parse(JSONObject json,long installed)throws JSONException{
        Result invalid=new Result("发布信息不完整，暂时无法确认最新版本。");
        if(json.getBoolean("draft") || json.getBoolean("prerelease"))return invalid;
        String tag=json.getString("tag_name");
        JSONArray assets=json.getJSONArray("assets");
        Result r=new Result("");
        for(int i=0;i<assets.length();i++){
            JSONObject asset=assets.getJSONObject(i);
            String name=asset.getString("name");
            int code=UpdatePolicy.code(name,tag);
            if(code==0)continue;
            if(r.code!=0 || !"uploaded".equals(asset.optString("state")))return invalid;
            r.code=code;
            r.name=name;
            r.size=asset.optLong("size",0);
            r.tag=tag;
            r.digest=asset.optString("digest","");
        }
        if(r.code==0)return invalid;
        if(r.code<=installed)return new Result(r.code==installed?"已是最新正式版。":"当前版本高于最新正式版，无需更新。");
        String notes=json.optString("body","").trim();
        r.message=notes.length()>1600?notes.substring(0,1600)+"…":notes;
        return r;
    }

    private boolean visible(){
        return !app.isDestroyed() && !app.isFinishing() && app.hasWindowFocus() && app.canStartTask();
    }
    private void toast(String s){Toast.makeText(app,s,Toast.LENGTH_SHORT).show();}
    void project(){browse("https://github.com/"+REPO);}
    private void browse(String link){
        try{app.startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(link)));}
        catch(Exception e){copy(link);}
    }
    private void copy(String link){
        try{
            app.getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("GitHub",link));
        }catch(RuntimeException unavailable){toast("复制失败，请重试");return;}
        toast("已复制到剪贴板");
    }
    private void show(Result r,boolean manual){
        pending=!visible() && (manual || r.code>0);
        if(pending || (!manual && r.code==0))return;
        SharedPreferences prefs=app.getPreferences(0);
        if(!manual && (r.code==0 || r.code==prefs.getInt("ignoredRelease",0)))return;
        String link=r.code==0?PAGE:PAGE+"/tag/"+r.tag;
        boolean install=r.code>0 && r.digest.matches("sha256:[0-9a-fA-F]{64}") && official();
        UpdateCard card=new UpdateCard(app,r.code>0?"发现新版本":"检查更新","refresh");
        if(r.code>0){
            String version="当前版本";
            try{version="v"+app.getPackageManager().getPackageInfo(app.getPackageName(),0).versionName;}
            catch(PackageManager.NameNotFoundException ignored){}
            card.version(version,r.tag,r.size);
        }
        card.description(r.message);
        if(r.code>0 && !install)card.description("当前签名或校验信息不满足应用内更新条件，请查看发布页。签名不同无法覆盖安装。");
        card.buttons(r.code>0?"稍后提醒":"关闭",install?"下载更新":"查看发布页",()->{if(install)download(r);else browse(link);});
        if(r.code>0)card.link("跳过此版本",()->prefs.edit().putInt("ignoredRelease",r.code).apply());
        else card.link("复制链接",()->copy(link));
        card.show();
    }

    private static String hex(byte[] bytes){
        StringBuilder out=new StringBuilder();
        for(byte b:bytes)out.append(Integer.toHexString(256+(b&255)).substring(1));
        return out.toString();
    }
    private static boolean signed(PackageInfo p)throws Exception{
        if(p==null || p.signingInfo==null)return false;
        Signature[] sig=p.signingInfo.getApkContentsSigners();
        return sig.length==1 && CERT.equals(hex(MessageDigest.getInstance("SHA-256").digest(sig[0].toByteArray())));
    }
    private boolean official(){
        try{return signed(app.getPackageManager().getPackageInfo(app.getPackageName(),PackageManager.GET_SIGNING_CERTIFICATES));}
        catch(Exception e){return false;}
    }
    private void download(Result r){
        if(!app.canStartTask() || !fetching.compareAndSet(false,true)){toast("请稍后再试");return;}
        java.util.concurrent.atomic.AtomicBoolean cancel=new java.util.concurrent.atomic.AtomicBoolean();
        UpdateCard card=new UpdateCard(app,"正在下载 "+r.tag,"down");
        android.app.Dialog dialog=card.dialog;
        card.progress(r.size,()->cancel.set(true));
        card.show();
        new Thread(()->{
            File part=new File(app.getCacheDir(),"update-part.apk");
            boolean verified=false;
            try{
                String address=PAGE+"/download/"+r.tag+"/"+r.name;
                for(int count=0;count<4 && !cancel.get();count++){
                    HttpsURLConnection c=connect(address);
                    try{
                        int status=c.getResponseCode();
                        if(status==302 || status==301 || status==307 || status==308){
                            URL url=new URL(c.getURL(),c.getHeaderField("Location"));
                            if(!UpdatePolicy.allowed(url))throw new IOException();
                            address=url.toString();
                            continue;
                        }
                        if(status!=200)throw new IOException();
                        long length=c.getContentLengthLong(),size=length>0?length:r.size,total=0;
                        MessageDigest hash=MessageDigest.getInstance("SHA-256");
                        try(InputStream in=c.getInputStream();FileOutputStream out=new FileOutputStream(part)){
                            byte[] buf=new byte[65536];
                            int shown=-1;
                            for(int n;(n=in.read(buf))!=-1;){
                                total+=n;
                                if(cancel.get() || total>268435456)throw new IOException();
                                hash.update(buf,0,n);
                                out.write(buf,0,n);
                                int pct=size>0?(int)(total*100/size):(int)(total/100000);
                                if(pct>shown){
                                    shown=pct;
                                    long received=total;
                                    app.runOnUiThread(()->card.update(received,size));
                                }
                            }
                        }
                        if(cancel.get() || !r.digest.equalsIgnoreCase("sha256:"+hex(hash.digest())))break;
                        PackageManager pm=app.getPackageManager();
                        PackageInfo apk=pm.getPackageArchiveInfo(part.getAbsolutePath(),PackageManager.GET_SIGNING_CERTIFICATES);
                        if(signed(apk) && app.getPackageName().equals(apk.packageName) && apk.getLongVersionCode()==r.code
                            && r.code>pm.getPackageInfo(app.getPackageName(),0).getLongVersionCode() && !cancel.get())
                            verified=part.renameTo(UpdateProvider.apk(app));
                        break;
                    }finally{c.disconnect();}
                }
            }catch(Exception ignored){}finally{part.delete();fetching.set(false);}
            boolean ok=verified;
            app.runOnUiThread(()->{
                if(app.isDestroyed() || app.isFinishing())return;
                boolean foreground=dialog.isShowing() && dialog.getWindow().getDecorView().hasWindowFocus();
                dialog.dismiss();
                if(cancel.get() || !foreground || !app.canStartTask())return;
                if(!ok){
                    UpdateCard failure=new UpdateCard(app,"下载或校验失败","shield");
                    failure.description("已停止安装，请稍后重试。");
                    failure.buttons("关闭","查看发布页",()->browse(PAGE));
                    failure.link("复制链接",()->copy(PAGE));
                    failure.show();
                }else install();
            });
        },"release-download").start();
    }
    private void install(){
        if(!app.canStartTask())return;
        try{
            if(!app.getPackageManager().canRequestPackageInstalls()){
                new AlertDialog.Builder(app).setTitle("允许安装更新").setMessage("请在系统设置中允许此来源安装应用，返回后点击继续安装。")
                    .setPositiveButton("打开设置",(d,w)->{
                        try{
                            app.startActivity(new Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,Uri.parse("package:"+app.getPackageName())));
                            new AlertDialog.Builder(app).setTitle("安装已校验的更新？").setPositiveButton("继续安装",(x,y)->install()).setNegativeButton("取消",null).show();
                        }catch(Exception e){toast("请手动打开系统安装权限");}
                    }).setNegativeButton("取消",null).show();
                return;
            }
            app.startActivity(new Intent(Intent.ACTION_VIEW).setDataAndType(UpdateProvider.URI,UpdateProvider.TYPE)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));
        }catch(Exception e){toast("无法打开系统安装器");}
    }
}
