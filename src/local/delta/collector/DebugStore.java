package local.delta.collector;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;

/** Private rotating UTF-8 records. No screenshots, intents, user strings or logcat. */
final class DebugStore {
    private final File current,previous;
    private final int limit;
    DebugStore(File dir,int limit){
        current=new File(dir,"diagnosis-current.txt");
        previous=new File(dir,"diagnosis-previous.txt");
        this.limit=limit;
    }
    synchronized void add(String line)throws IOException{
        byte[] record=(line+"\n").getBytes(StandardCharsets.UTF_8);
        if(record.length>limit)throw new IOException("oversize");
        if(current.length()+record.length>limit)
            Files.move(current.toPath(),previous.toPath(),StandardCopyOption.REPLACE_EXISTING);
        try(OutputStream out=new FileOutputStream(current,true)){out.write(record);}
    }
    synchronized byte[] snapshot()throws IOException{
        ByteArrayOutputStream copy=new ByteArrayOutputStream();
        for(File f:new File[]{previous,current})if(f.isFile())Files.copy(f.toPath(),copy);
        return copy.toByteArray();
    }
    synchronized void clear()throws IOException{
        Files.deleteIfExists(previous.toPath());
        Files.deleteIfExists(current.toPath());
    }
    boolean exists(){return current.length()>0 || previous.length()>0;}
    // Only return predefined labels. Messages can contain URLs, account text or OCR results.
    private static final String[] CODES={
        "ADD_TRUSTED_DISPLAY","ADD_ALWAYS_UNLOCKED_DISPLAY","INJECT_EVENTS","CAPTURE_VIDEO_OUTPUT",
        "SecurityException","DeadObjectException","RemoteException","IllegalArgumentException",
        "Permission Denial","Permission denied","Background activity","START_ABORTED",
        "未返回有效连接","连接超时","服务已断开","创建虚拟屏失败","启动游戏失败","兼容模式","标准模式",
        "Shizuku","Root","未授权","授权","画面","超时","重试","未识别","识别","重新检测","等待",
        "重连","活动","大厅","烽火地带","制造总览","技术中心","工作台","制药台","防具台","等级",
        "未解锁","无法制造","制造","领取","配方","补齐","材料","预算","仓库","行情","网络","失败",
        "唤醒","解锁","锁屏","巡检","定时","同步","暂停","取消","完成","停止","关闭","启动","成功"
    };
    static String codes(String text){
        StringBuilder out=new StringBuilder();
        if(text!=null)for(String code:CODES)if(text.contains(code))out.append(' ').append(code);
        return out.length()==0?" OTHER":out.toString();
    }
    // Only for messages already displayed in the app's own run log. Never pass input, raw OCR or logcat.
    static String safeRun(String text){
        if(text==null)return "";
        StringBuilder safe=new StringBuilder();
        for(String line:text.split("\\r?\\n")){
            String lower=line.toLowerCase(java.util.Locale.ROOT);
            if(lower.contains("://") || lower.contains("token") || lower.contains("password")
                    || lower.contains("authorization") || lower.contains("webhook") || lower.contains("cookie")
                    || lower.contains("密钥") || lower.contains("密码") || lower.contains("手势轨迹")
                    || lower.contains("/data/") || lower.contains("/storage/") || lower.contains("uid"))
                line="[已隐藏敏感内容]"+codes(line);
            safe.append(line.substring(0,Math.min(line.length(),500))).append('\n');
            if(safe.length()>=20000)break;
        }
        return safe.toString();
    }
    static String trace(Throwable error){
        StringBuilder out=new StringBuilder();
        for(int cause=0;error!=null && cause<4;cause++,error=error.getCause()){
            if(cause!=0)out.append("\n  caused by ");
            out.append(error.getClass().getName()).append(codes(error.getMessage()));
            StackTraceElement[] stack=error.getStackTrace();
            for(int i=0;i<Math.min(stack.length,20);i++){
                StackTraceElement f=stack[i];
                out.append("\n    at ").append(f.getClassName()).append('.').append(f.getMethodName())
                   .append(':').append(f.getLineNumber());
            }
        }
        return out.substring(0,Math.min(out.length(),10000));
    }
}
