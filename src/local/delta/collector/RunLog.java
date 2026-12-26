package local.delta.collector;

import android.content.SharedPreferences;
import android.text.*;
import android.text.style.*;
import java.util.regex.*;

final class RunLog {
    private static final Pattern DATES=Pattern.compile("(?m)^\\d{2}-\\d{2} \\d{2}:\\d{2}(:\\d{2})?(?:  ·  [^\r\n]+)?$");
    private static final Pattern LINES=Pattern.compile("(?m)^.+$");
    private static final Pattern STOP=Pattern.compile(
            "^已暂停[：:]|^无法安排异常重试|^关闭游戏失败|^连接超时$|任务已中断|本轮已结束|已跳过本轮|任务已停止，请|二级密码验证失败|二级密码验证超时");
    private static final Pattern WARN=Pattern.compile(
            "^任务异常$|等级不足|推送失败|推送未确认|整理失败|整理结果未确认|哈夫币识别失败|保留原记录|未确认返回大厅|返回大厅超时|未读清|"
            +"未找到该配方|配方未解锁|配方无法制造|未选中|未能继续滚动|售罄|已售空|暂无售卖|局内拾取|局内获取|补料超时|行情已变化|"
            +"超出预算|报价超过本站预算|跳过收费报价|，已跳过|未开工|未进入制造站|待复查|待核实|结果未确认|重试后仍待领取|未能发出领取|"
            +"仓库空间不足，未领取|本轮异常 · |未发送$|结果待核对$|制造中断|还没有行情数据|行情未能更新|未启动，请保持助手运行|"
            +"闹钟未设置成功|独立唤醒暂不可用|等待游戏画面超时 · 正在|未开启，助手被系统清理后|本机通知未开启|普通闹钟可能延迟");
    // Keep colour precedence and diagnostics identical, including multiline messages.
    private static String yellow(String line){
        if(STOP.matcher(line).find())return null;
        Matcher hit=WARN.matcher(line);
        return hit.find()?hit.group():null;
    }
    static final class Warnings {
        private int count;
        private final StringBuilder summary=new StringBuilder(),recent=new StringBuilder();
        boolean any(){return count>0;}
        boolean add(String stamp,String message,String filtered){
            if(message==null)return false;
            String row=stamp+" "+filtered+"\n";
            recent.append(row);
            if(recent.length()>12000)recent.delete(0,recent.length()-12000);
            Matcher lines=LINES.matcher(message);
            boolean found=false;
            while(lines.find()){
                String mark=yellow(lines.group());
                if(mark==null)continue;
                found=true;
                // Only the fixed match and pre-filtered text may leave this method.
                if(++count<=32)summary.append(stamp).append(" [").append(mark).append("] ")
                        .append(filtered,0,Math.min(300,filtered.length())).append('\n');
            }
            return found;
        }
        String report(){
            return "黄色警告 "+count+" 条"+(count>32?"（列出前 32 条）":"")+"\n"+summary;
        }
        String steps(){return recent.toString();}
    }
    private static final int LIMIT=20000;
    private static final String INPUT_HINT="小米／Redmi 用户请在『开发者选项』中开启『USB 调试（安全设置）』，若仍无效请重启手机后再试。";
    // Match the permission and the denial on the same line, including nested input command errors.
    private static final Pattern INPUT_DENIED=Pattern.compile(
            "(?im)^(?=.*\\bINJECT_EVENTS\\b)(?=.*\\b(?:SecurityException|Permission Denial|Permission denied"
            +"|requires? (?:the )?(?:android\\.permission\\.)?INJECT_EVENTS|INJECT_EVENTS denied)\\b)");
    private final SharedPreferences storage;
    private String text;
    private int generation;

    RunLog(SharedPreferences storage){
        this.storage=storage;
        text=storage.getString("lastRun","");
    }
    int generation(){return generation;}
    String text(){return text;}
    void reset(){
        generation++;
        text="";
        storage.edit().remove("lastRun").apply();
    }
    void save(){storage.edit().putString("lastRun",text).apply();}
    void add(String stamp,String message){
        if(message!=null && message.startsWith("已暂停") && message.contains("INJECT_EVENTS")
                && !text.contains(INPUT_HINT) && !message.contains(INPUT_HINT) && INPUT_DENIED.matcher(message).find())
            message+="\n"+INPUT_HINT;
        String combined=stamp+"\n"+message+"\n\n"+text;
        int end=Math.min(LIMIT,combined.length());
        if(Character.isHighSurrogate(combined.charAt(end-1)))end--;
        text=combined.substring(0,end);
    }
    CharSequence styled(int muted,int danger,int warning){
        return styled(text,muted,danger,warning);
    }
    static CharSequence styled(String text,int muted,int danger,int warning){
        if(text.isEmpty())return "暂无运行记录";
        SpannableStringBuilder result=new SpannableStringBuilder(text);
        Matcher dates=DATES.matcher(text);
        while(dates.find()){
            result.setSpan(new ForegroundColorSpan(muted),dates.start(),dates.end(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            result.setSpan(new RelativeSizeSpan(.86f),dates.start(),dates.end(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        Matcher lines=LINES.matcher(text);
        while(lines.find()){
            String line=lines.group();
            int color;
            if(STOP.matcher(line).find())color=danger;
            else if(yellow(line)!=null)color=warning;
            else continue;
            result.setSpan(new ForegroundColorSpan(color),lines.start(),lines.end(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        return result;
    }
}
