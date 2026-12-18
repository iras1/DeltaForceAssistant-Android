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
        "原生屏不可用","独占前台","画面过期","安全边距","目标位置","原生屏","虚拟屏","游戏加载","横屏","亮屏",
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
    private static final String[] TOKENS={"前往游玩","烽火地带","特勤处","技术中心","工作台","制药台","防具台",
            "已解锁","未解锁","空闲","获得奖励","空白","补齐","清单","材料","生产中","制造中","停止","取消",
            "终止","中止","暂停","生产","制造","前往查看","等级","解锁","剩余","空间不足","仓库已满","容量不足","空间不够","无法领取"};
    // Never emit arbitrary recognized text, including product titles and amounts.
    static String match(String key,String value){
        if(value==null || value.isEmpty())return "empty";
        if(key.equals("card.level") && value.matches("(?i)\\s*(?:lv[. ]*)?[123]\\s*"))
            return "level"+value.replaceAll("[^123]","");
        if(key.endsWith(".timer") && value.matches(".*[0-9]{1,3}[:：][0-5][0-9][:：][0-5][0-9].*"))return "clock";
        if(key.equals("sheet.price"))return value.matches("[1-9][0-9,，]{0,11}")?"amount":"miss";
        if(key.equals("station.detail") || key.equals("recipe.row") || key.equals("card.product"))return "text";
        StringBuilder found=new StringBuilder();
        for(String t:TOKENS)if(value.contains(t)){
            if(found.length()>0)found.append('|');
            found.append(t);
        }
        return found.length()==0?"miss":found.toString();
    }
    // Keep a bounded, line-aligned tail for this specific task, including its stack continuations.
    static byte[] taskOnly(byte[] all,String id){
        if(id==null || id.equals("-") || id.isEmpty())return new byte[0];
        byte[] marker=(" task="+id+" ").getBytes(StandardCharsets.UTF_8);
        byte[] tail=new byte[Math.min(1024*1024,all.length)];
        int offset=tail.length,end=all.length;
        while(end>0){
            int start=end-1;
            while(start>0 && all[start-1]!='\n')start--;
            if(all[start]==' ' || all[start]=='\n'){
                // Include nested stack lines only along with the owning record.
                while(start>0 && (all[start]==' ' || all[start]=='\n')){
                    start--;
                    while(start>0 && all[start-1]!='\n')start--;
                }
            }
            int stop=Math.min(end-marker.length,start+110);
            for(int p=start;p<=stop && all[p]!='\n';p++){
                if(all[p]!=' ')continue;
                int k=1;
                while(k<marker.length && all[p+k]==marker[k])k++;
                if(k==marker.length){
                    if(end-start>offset)return java.util.Arrays.copyOfRange(tail,offset,tail.length);
                    offset-=end-start;
                    System.arraycopy(all,start,tail,offset,end-start);
                    break;
                }
            }
            end=start;
        }
        return java.util.Arrays.copyOfRange(tail,offset,tail.length);
    }
    // Run messages can include an OCR title, package label or exception details.
    // Retain only known operation words and the timestamps generated by RunLog.
    private static final java.util.regex.Pattern WORDS=words();
    private static java.util.regex.Pattern words(){
        java.util.List<String> terms=new java.util.ArrayList<>(java.util.Arrays.asList(CODES));
        java.util.Collections.addAll(terms,TOKENS);
        java.util.Collections.addAll(terms,"已识别","任务已停止","用户手动停止","已暂停","配方列表加载",
                "已确认","未确认","正在","检查","进入","当前为","任务","无法","跳过","已保存","等待新画面",
                "未知画面","画面卡住","制造页","游戏","手动","继续","收菜","状态","四站","空闲","倒计时","产物",
                "检测","返回","核对","重试","按钮","开工","已开始","恢复","重置","连接","虚拟屏","无可用画面",
                "选择","报价","不足","流程测试","任务已完成","画面已变化","正在恢复","下一轮","调试现场","重新读取",
                "配方详情","限额","结果","提示","列表","控制服务","文字识别引擎已就绪","无效","结束","解锁","不足",
                "服务准备","同步四站状态","重复操作","前往查看","操作","空间","正在读取","持续未识别到游戏画面");
        // Only internal phrases are kept verbatim. Dynamic labels, OCR and error payloads stay filtered.
        terms.add("控制服务连接中断。请完全关闭特勤处助手和 Shizuku，然后先启动 Shizuku，再打开助手。");
        java.util.Collections.addAll(terms,"等待横屏或启动窗口超时","屏幕未就绪、锁屏或键盘遮挡",
                "游戏未独占前台或窗口已变化","游戏已切到登录、授权或其他页面，请手动处理后重试",
                "屏幕方向、尺寸或游戏窗口已变化","输入焦点变化或存在其他悬浮窗，请关闭遮挡后重试",
                "系统取图失败或超时，请检查后台与电池优化权限","虚拟屏持续黑屏或无画面","关闭游戏和虚拟屏后重启");
        java.util.Collections.addAll(terms,
                "原生屏不可用，已停止。请保持游戏独占前台、横屏亮屏并解锁",
                "原生屏已变化或画面过期，已停止操作","请保持游戏独占前台、横屏亮屏并解锁",
                "等待游戏画面超时，已重试 3 次","原生屏","横屏","独占前台","亮屏","已打开","已关闭","过期",
                "无法启动原生屏，请检查授权和游戏入口","请先关闭主屏上的游戏，再打开虚拟屏",
                "请先关闭原生屏上已打开的游戏","系统未返回有效的虚拟屏","虚拟屏已创建，启动游戏失败",
                "虚拟屏已断开，巡检停止","控制服务已断开，可重新加载。","控制服务已断开","无法关闭游戏","无法初始化游戏画面",
                "无法启动前台任务，请检查后台权限","当前用户下没有可见的桌面应用入口",
                "请启动 Shizuku 13，或在首页选择 Root","请在 Shizuku 的应用管理中允许特勤处助手",
                "Shizuku 授权未获得","无法安排","无法恢复循环巡检","服务启动失败","配方目录读取失败",
                "文字识别运行库加载失败，请检查安装包是否完整并与手机架构兼容","任务运行库加载失败",
                "未确认安全边距，已取消点击","未确认目标位置，已取消点击","未确认配方栏位置，已取消滑动",
                "操作重复或结果尚未确认，已停止本轮","画面恢复次数已达上限","已识别奖励弹窗，未确认关闭提示",
                "无法安全返回制造总览","返回制造总览次数过多","出现额外的模式确认，请手动进入大厅",
                "未能进入制造总览","请检查游戏画面","网络尚未恢复，请检查手机网络",
                "发现多个同名配方，无法确认目标位置","游戏加载超时","未识别到已知画面","多次无法恢复",
                "没有有效行情","部门状态未确认","收益快照不可用","游戏提示无法领取","服务已连接",
                "已停止","已断开","已暂停：","技术中心：","工作台：","制药台：","防具台：",
                "已进入","已返回","已打开","已完成","已关闭","模式选择","游戏加载","已点确认重连","游戏网络断开");
        java.util.Collections.sort(terms,(a,b)->Integer.compare(b.length(),a.length()));
        StringBuilder p=new StringBuilder();
        for(String word:terms){
            if(p.length()>0)p.append('|');
            p.append(java.util.regex.Pattern.quote(word));
        }
        return java.util.regex.Pattern.compile(p.toString());
    }
    static String safeRun(String text){
        if(text==null || text.isEmpty())return "";
        StringBuilder safe=new StringBuilder();
        for(String line:text.split("\\r?\\n")){
            if(line.isEmpty())continue;
            if(line.matches("[01][0-9]-[0-3][0-9] [0-2][0-9]:[0-5][0-9](:[0-5][0-9])?"))safe.append(line);
            else{
                int before=safe.length();
                java.util.regex.Matcher m=WORDS.matcher(line.substring(0,Math.min(line.length(),500)));
                while(m.find())safe.append(m.group());
                if(before==safe.length())safe.append("[内容已隐藏]");
            }
            safe.append('\n');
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
