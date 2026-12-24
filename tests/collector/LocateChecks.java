package local.delta.collector;

import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.regex.Pattern;
import org.json.JSONArray;
import org.json.JSONObject;

/** The two recognition paths must cover the original graph in the same order. */
public final class LocateChecks {
    static int count;
    static void check(boolean ok){
        if(!ok)throw new AssertionError("Locate check "+(count+1));
        count++;
    }
    static JSONArray next(JSONObject data){
        return data.getJSONObject("Locate").getJSONArray("next");
    }
    static Pattern expected(JSONObject data,String name){
        return Pattern.compile(data.getJSONObject(name).getJSONArray("expected").getString(0));
    }
    public static void main(String[] args)throws Exception{
        JSONObject graph=new JSONObject(new String(Files.readAllBytes(Paths.get(args[0])),"UTF-8"));
        String original=next(graph).toString();
        LocateOverrides overrides=new LocateOverrides(graph,RoundTerms.builtIn());
        for(int w:new int[]{1280,1565,1920,1280}){
            JSONObject alerts=new JSONObject(overrides.forWidth(w,true));
            JSONObject full=new JSONObject(overrides.forWidth(w));
            JSONObject fallback=new JSONObject(overrides.fallback(w));
            JSONArray whole=next(full),first=next(alerts),tail=next(fallback);
            check(whole.toString().equals(original.replace("\"Full\"","\"WaitToast\",\"WaitCenter\",\"Full\"")));
            check(first.length()==whole.length()-2 && first.getString(first.length()-1).equals("Unknown"));
            check(!alerts.has("Overview") && !alerts.has("Reward"));
            for(int i=0;i<first.length()-1;i++)check(first.getString(i).equals(whole.getString(i)));
            check(tail.length()==3);
            for(int i=0;i<tail.length();i++)check(tail.getString(i).equals(whole.getString(first.length()-1+i)));
            for(String name:new String[]{"Reward","Overview"}){
                check(fallback.getJSONObject(name).similar(full.getJSONObject(name)));
            }
            check(alerts.getJSONObject("WaitToast").getJSONArray("roi").getInt(0)==w/2-104);
            check(alerts.getJSONObject("WaitCenter").getJSONArray("roi").getInt(0)==w/2-66);
            Pattern toast=expected(alerts,"WaitToast"),center=expected(alerts,"WaitCenter");
            check(toast.matcher("网络异 常 (错 误 码 2)").find());
            check(toast.matcher("错误码2 网络异常").find());
            check(!toast.matcher("出现错误，请重试").find() && !toast.matcher("网络异常").find());
            check(center.matcher("正在重新连").find() && center.matcher("重新 连接").find());
            check(!center.matcher("确认重连").find());
        }
        check(original.equals(next(graph).toString()));
        System.out.println("PASS "+count+" Locate checks");
    }
}
