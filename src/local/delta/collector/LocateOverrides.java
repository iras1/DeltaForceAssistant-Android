package local.delta.collector;

import org.json.JSONArray;
import org.json.JSONObject;

/** Builds the exact per-capture Locate override on both Android and the desktop replay.
 *  Only the full list of literal OCR terms may come from the round's resource snapshot. */
final class LocateOverrides {
    private final JSONObject graph;
    private final RoundTerms terms;
    // Only cache graph parameters. Never carry pixels, matches or coordinates into another frame.
    private int cachedWidth=-1;
    private String full,alerts,pages;

    LocateOverrides(JSONObject localGraph, RoundTerms round) {
        graph=localGraph;
        terms=round;
    }

    void move(JSONObject out,String name,int dx,int dy)throws Exception {
        JSONArray r=graph.getJSONObject(name).optJSONArray("roi");
        if(r!=null)out.put(name,new JSONObject().put("roi",new JSONArray().put(r.getInt(0)+dx)
                .put(r.getInt(1)+dy).put(r.getInt(2)).put(r.getInt(3))));
    }

    String forWidth(int width)throws Exception {
        return forWidth(width,false);
    }

    // Reward may overlay an otherwise readable navigation target.
    String fallback(int width)throws Exception{
        forWidth(width,true);
        return pages;
    }

    private static JSONObject notice(int x,int y,int w,int h,String pattern)throws Exception{
        return new JSONObject().put("recognition","OCR").put("only_rec",true)
                .put("pre_delay",0).put("post_delay",0).put("rate_limit",0).put("timeout",1000)
                .put("roi",new JSONArray().put(x).put(y).put(w).put(h))
                .put("expected",new JSONArray().put(pattern));
    }

    String forWidth(int width,boolean alertsOnly)throws Exception {
        if(width!=cachedWidth){
            cachedWidth=width;
            full=alerts=pages=null;
        }
        if(alertsOnly && alerts!=null)return alerts;
        if(!alertsOnly && full!=null)return full;
        JSONObject override=new JSONObject();
        // The two extra, narrow reconnect crops used to be separate CraftRead tasks.
        // Keep WaitFull above them and the transient network warning above Full/Error.
        override.put("WaitToast",notice(width/2-104,192,208,34,
                "网 *络 *异 *常.*错 *误 *码|错 *误 *码.*网 *络 *异 *常"));
        override.put("WaitCenter",notice(width/2-66,397,133,24,"正 *在 *重 *新 *连|重 *新 *连 *接"));
        JSONArray order=graph.getJSONObject("Locate").getJSONArray("next"),next=new JSONArray();
        for(int i=0;i<order.length();i++){
            String node=order.getString(i);
            if("Full".equals(node))next.put("WaitToast").put("WaitCenter");
            if(alertsOnly && ("Reward".equals(node) || "Overview".equals(node)))continue;
            next.put(node);
        }
        override.put("Locate",new JSONObject().put("next",next));
        for(String n:new String[]{"NetworkError","Accept","Confirm","Triangle","Reconnecting","WaitIcon",
                "WaitText","WaitOCR","Full","Error","Reward"})
            move(override,n,(width-1280)/2,0);
        move(override,"Overview",0,0);
        JSONArray header=override.getJSONObject("Overview").getJSONArray("roi");
        header.put(2,Math.max(header.getInt(2),(width-1280)/2+220));
        if(alertsOnly){
            JSONArray normal=new JSONArray().put("Reward").put("Overview").put("Unknown");
            pages=new JSONObject().put("Reward",override.remove("Reward"))
                    .put("Overview",override.remove("Overview"))
                    .put("Locate",new JSONObject().put("next",normal)).toString();
        }
        // Wide OCR also reads the reference price behind a short notice on AN94.
        // Try the original crop first. Both crops resolve to Full, including in WaitFull.
        JSONObject small=override.getJSONObject("Full");
        override.put("FullShort",small.put("recognition","OCR").put("only_rec",true)
                .put("expected",new JSONArray(terms.warehouseFullTerms)));
        override.put("FullLong",new JSONObject().put("recognition","OCR").put("only_rec",true)
                .put("roi",new JSONArray().put(width/2-260).put(184).put(520).put(55))
                .put("expected",new JSONArray().put("找不到可以容纳")));
        override.put("Full",new JSONObject().put("recognition","Or")
                .put("any_of",new JSONArray().put("FullShort").put("FullLong")));
        // JNI GetStringUTFChars uses modified UTF-8. Escape both UTF-16 units of
        // supplementary Han characters, so the JSON parser sees valid UTF-8.
        String json=override.toString();
        StringBuilder escaped=null;
        for(int i=0;i<json.length();i++){
            char c=json.charAt(i);
            if(Character.isSurrogate(c)){
                if(escaped==null)escaped=new StringBuilder(json.length()+10).append(json,0,i);
                escaped.append("\\u").append(Integer.toHexString(c));
            }else if(escaped!=null)escaped.append(c);
        }
        String result=escaped==null?json:escaped.toString();
        if(alertsOnly)alerts=result;
        else full=result;
        return result;
    }
}
