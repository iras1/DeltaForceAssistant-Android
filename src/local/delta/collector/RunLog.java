package local.delta.collector;

import android.content.SharedPreferences;
import android.text.*;
import android.text.style.*;
import java.util.regex.*;

final class RunLog {
    private static final Pattern DATES=Pattern.compile("(?m)^\\d{2}-\\d{2} \\d{2}:\\d{2}(:\\d{2})?$");
    private static final Pattern ERRORS=Pattern.compile("(?m)^(?:已暂停[：:]|等级不足：|消息推送失败).*");
    private static final int LIMIT=20000;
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
        String combined=stamp+"\n"+message+"\n\n"+text;
        int end=Math.min(LIMIT,combined.length());
        if(Character.isHighSurrogate(combined.charAt(end-1)))end--;
        text=combined.substring(0,end);
    }
    CharSequence styled(int muted,int danger){
        if(text.isEmpty())return "暂无运行记录";
        SpannableStringBuilder result=new SpannableStringBuilder(text);
        Matcher dates=DATES.matcher(text);
        while(dates.find()){
            result.setSpan(new ForegroundColorSpan(muted),dates.start(),dates.end(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            result.setSpan(new RelativeSizeSpan(.86f),dates.start(),dates.end(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        Matcher errors=ERRORS.matcher(text);
        while(errors.find())result.setSpan(new ForegroundColorSpan(danger),errors.start(),errors.end(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return result;
    }
}
