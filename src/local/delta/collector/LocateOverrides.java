package local.delta.collector;

import org.json.JSONArray;
import org.json.JSONObject;

/** Builds the exact per-capture Locate override on both Android and the desktop replay.
 *  Only the full list of literal OCR terms may come from the round's resource snapshot. */
final class LocateOverrides {
    private final JSONObject graph;
    private final RoundTerms terms;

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
        JSONObject override=new JSONObject();
        for(String n:new String[]{"NetworkError","Accept","Confirm","Triangle","Reconnecting","WaitIcon",
                "WaitText","WaitOCR","Full","Error","Reward"})
            move(override,n,(width-1280)/2,0);
        move(override,"Overview",0,0);
        JSONArray header=override.getJSONObject("Overview").getJSONArray("roi");
        header.put(2,Math.max(header.getInt(2),(width-1280)/2+220));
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
        return escaped==null?json:escaped.toString();
    }
}
