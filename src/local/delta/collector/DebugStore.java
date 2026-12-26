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
        java.util.Collections.addAll(terms,"整理失败，打开整理面板超时","整理失败，整理手势未发送",
                "整理失败，未找到仓库整理按钮","整理失败，未确认仓库画面","整理失败，返回仓库超时",
                "整理失败，已退出整理面板","整理失败，未确认完成",
                "读取整理后的哈夫币余额",
                "读取余额路径超时，保留原记录","余额已刷新，返回大厅超时","仓库返回大厅超时",
                "目标未识别或手势未发出","手势已发出，页面未变化","读取不到新画面",
                "未发送","已发送","整理成功","整理失败","识别资源","仓库返回大厅");
        // Fixed messages of the script and the task. A shortened one could say the opposite of what happened.
        java.util.Collections.addAll(terms,
                "读取四站等级、产物和倒计时","部分站点未读清，保留未确认站点原记录","前往仓库整理物品","前往仓库读取哈夫币余额","未读清四站，已保留上次记录",
                "已同步四站","已同步可识别的制造站，其余保留上次记录","核对制造计划","画面离开制造总览，正在返回","通知未关闭",
                "已刷新哈夫币余额","哈夫币识别失败，保留原记录","整理","二级密码验证超时","重新核对制造站",
                "未进入制造站","已回总览，重新核对","补料超时","补齐清单未关闭","补料结果待核对",
                "奖励页延迟显示","进入烽火地带后加载","游戏登录选择页","进入游戏确认","重返行动",
                "执勤报道","活动通知","活动弹窗","设备安全风险","已进入观察期",
                "大厅特勤处入口","切回升级制造","取消钓鱼资源下载","制造站详情","一键补齐清单",
                "启动前已有的奖励","正在重新连接","确认重连","网络异常","错误提示",
                "未取得新画面","导航已取消","登录选择页超时","请手动登录，已跳过本轮","发送结果未知",
                "已开始制造，时间待复查","制造中断","已领取","测试中止","仓库提示未消失",
                "领取错误提示未消失","奖励画面未关闭","未恢复制造总览","点击领取","关闭弹窗",
                "返回升级制造","确认网络异常","进入制造站","返回配方列表顶部","下翻配方列表",
                "打开补齐清单","确认补料","点击生产","返回总览","定位验证框",
                "提交验证","识别组件已就绪","支付验证阶段异常，请核对本次结果","更新的脚本运行出错，下一轮改用内置脚本","更新的脚本无法启动，本轮改用内置脚本",
                "二级密码验证失败，请核对游戏账号和密码，未再次尝试","再次出现二级密码验证，请核对游戏账号和密码","请在更多选项中设置游戏二级密码","未参与本轮","请先确认上一分身已关闭",
                "轮转","无法安排分身轮转","入口已变化，请检查游戏入口","本轮异常，正在关闭游戏","流程测试中",
                "正在自动收菜","已到点，等待解锁","预览重连读取失败","前台保活未启动，请保持助手运行","开始执行本轮任务",
                "本轮结束","已释放任务常亮锁","防顶号","已避开排除时段，顺延至","已安排精确闹钟",
                "已安排普通闹钟","系统闹钟未设置成功，请保持助手运行","下次上线时间","已恢复等待中的定时巡检","定时任务已到时，等待 Shizuku 连接",
                "已到时","检查唤醒与解锁状态","屏幕已亮，系统已解锁","无法确认本次预约仍有效，已停止以避免重复执行","无法保存轮转进度",
                "唤醒测试完成","屏幕可用，系统已解锁","正在检查系统锁屏状态","定时唤醒测试","无法安排下一次定时任务，请检查任务计划",
                "定时唤醒与解锁","正在唤醒并确认系统锁屏","解锁配置或服务不可用，请重新设置","手机仍锁定，请手动解锁","无法完成解锁测试，请检查解锁设置和控制服务版本",
                "四站状态已同步","流程测试已结束","控制器=","模式=","无渲染器",
                "已记录诊断步骤，继续等待","无法安排异常重试，请检查任务计划","游戏入口或会话已变化，未执行关闭。","主屏已点亮，未请求解锁","未确认主屏点亮，继续按游戏画面判断",
                "等待游戏画面超时","正在重新检测画面","已获取游戏画面","继续识别","控制服务已断开或发生切换，请核对游戏画面后重新启动任务",
                "下一轮即将开始，保留游戏","等待期间服务暂不可用，保留预约","服务或启动异常","服务、任务调度或游戏启动","未检测到已选分身，请在首页重新选择。",
                "等待期间控制服务断开，已保留定时计划","独立唤醒暂不可用，保留系统闹钟","已结束本轮，继续轮转","保留下次预约","关闭服务失败",
                "启动游戏画面超时，已重试 3 次","分身入口已变化，请检查游戏入口","未找到已绑定入口","正在创建虚拟屏并启动游戏","虚拟屏已连接",
                "等待游戏画面","本轮异常","未取得操作位置，未发送","结果待核对","打开整理面板",
                "确认整理","退出整理面板","重试后仍待领取","制造中","生产中");
        java.util.Collections.sort(terms,(a,b)->Integer.compare(b.length(),a.length()));
        StringBuilder p=new StringBuilder();
        for(String word:terms){
            if(p.length()>0)p.append('|');
            p.append(java.util.regex.Pattern.quote(word));
        }
        // Times, levels and countdowns of our own messages. A negation is never dropped.
        return java.util.regex.Pattern.compile(p+"|[未已无不](?:"+p+")|[01]\\d-[0-3]\\d [0-2]\\d:[0-5]\\d(?::[0-5]\\d)?"
                +"|(?<!\\d)\\d{1,3}:[0-5]\\d:[0-5]\\d(?!\\d)|Lv\\.[123]|（\\d/\\d）");
    }
    // Item names from the game's own recipe list, never what was recognised or typed.
    private static final java.util.Set<String> ITEMS=java.util.concurrent.ConcurrentHashMap.newKeySet();
    static void items(java.util.Collection<String> names){ITEMS.addAll(names);}
    static String safeRun(String text){
        if(text==null || text.isEmpty())return "";
        StringBuilder safe=new StringBuilder();
        for(String line:text.split("\\r?\\n")){
            if(line.isEmpty())continue;
            if(line.matches("[01][0-9]-[0-3][0-9] [0-2][0-9]:[0-5][0-9](:[0-5][0-9])?"))safe.append(line);
            else{
                int before=safe.length();
                for(String part:line.substring(0,Math.min(line.length(),500)).split(" · ")){
                    StringBuilder kept=new StringBuilder();
                    if(ITEMS.contains(part.trim()))kept.append(part);
                    else{
                        java.util.regex.Matcher m=WORDS.matcher(part);
                        while(m.find())kept.append(m.group());
                    }
                    if(kept.length()>0)safe.append(safe.length()>before?" · ":"").append(kept);
                }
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
