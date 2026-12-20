package local.delta.collector;

import org.json.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import java.util.zip.GZIPInputStream;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/** Snapshot wire format and profit-per-hour calculation from MaaDeltaForce v1.0.3. */
final class ProfitPlan {
    private final JSONArray recipes;
    private final List<Set<String>> catalog=new ArrayList<>();
    private final List<Set<String>> tiers=new ArrayList<>();
    private final Map<String,Map<String,Double>> rankings=new HashMap<>();
    final byte[] payload;
    static ProfitPlan download()throws Exception{
        HttpURLConnection c=(HttpURLConnection)new URL("https://moligod.com/api/market/special-ops-snapshot").openConnection();
        c.setConnectTimeout(12000);c.setReadTimeout(12000);
        c.setRequestProperty("Accept","application/octet-stream");c.setRequestProperty("Referer","https://moligod.com/crafting");
        c.setInstanceFollowRedirects(false);
        c.setUseCaches(false);
        try{
            int code=c.getResponseCode();
            if(code!=200)throw new MarketGate.HttpFailure(code,c.getHeaderField("Retry-After"));
            byte[] raw;
            try(InputStream in=c.getInputStream()){raw=bytes(in,12*1024*1024);}
            String key=c.getHeaderField("x-special-ops-key");
            if(key==null || raw.length<30 || raw[0]!=1)throw new IOException("收益快照格式有变");
            byte[] digest=MessageDigest.getInstance("SHA-256").digest(key.getBytes(StandardCharsets.UTF_8));
            Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE,new SecretKeySpec(digest,"AES"),new GCMParameterSpec(128,raw,1,12));
            cipher.updateAAD("special-ops-snapshot-v1".getBytes(StandardCharsets.UTF_8));
            byte[] compressed=cipher.doFinal(raw,13,raw.length-13);
            try(GZIPInputStream gzip=new GZIPInputStream(new ByteArrayInputStream(compressed))){
                return new ProfitPlan(bytes(gzip,32*1024*1024));
            }
        }finally{c.disconnect();}
    }
    ProfitPlan(byte[] payload)throws Exception{
        this.payload=payload;
        recipes=new JSONObject(new String(payload,StandardCharsets.UTF_8)).getJSONArray("recipes");
        for(String place:PLACES){
            catalog.add(new HashSet<>());
            for(int level=1;level<=3;level++)tiers.add(new HashSet<>());
        }
        for(int i=0;i<recipes.length();i++){
            JSONObject item=recipes.optJSONObject(i);
            if(item==null)throw new IOException("配方数据不完整");
            int dept=Arrays.asList(PLACES).indexOf(item.optString("place"));
            if(dept<0)continue;
            String name=displayName(item);
            if(dept==1)name=AmmoNames.game(name,item.optString("output_object_id",""));
            if(name.isEmpty())throw new IOException("配方名称为空");
            int required=item.optInt("required_level",0);
            if(required<1 || required>3)throw new IOException("行情缺少有效的制造站等级");
            tiers.get(dept*3+required-1).add(name);
            catalog.get(dept).add(name);
            icons.put(PLACES[dept]+":"+name,
                    new Icon(item.optString("output_icon_url",""),item.optInt("output_grade",0)));
        }
        for(Set<String> names:catalog)if(names.isEmpty())throw new IOException("四站配方数据不完整");
    }
    private static String displayName(JSONObject item){
        String name=item.optString("output_display_name","");
        if(name.isEmpty())name=item.optString("output_name","");
        return name.replaceAll("[\\u200b-\\u200f\\u202a-\\u202e\\u2060\\ufeff]","").replaceAll("[（(]全新[）)]\\s*$","").trim();
    }

    // Index every output, even when its price or station level excludes it from the ranking.
    static final class Icon {
        final String url;
        final int grade;
        Icon(String url,int grade){this.url=url;this.grade=grade;}
    }
    private final Map<String,Icon> icons=new HashMap<>();
    Icon icon(int department,String name){
        return icons.get(PLACES[department]+":"+name);
    }
    private static final String[] PLACES={"tech","workbench","pharmacy","armory"};

    static byte[] bytes(InputStream stream,int max)throws IOException{
        ByteArrayOutputStream out=new ByteArrayOutputStream();byte[] buffer=new byte[16384];int n;
        while((n=stream.read(buffer))!=-1){if(out.size()+n>max)throw new IOException("行情数据体积异常");out.write(buffer,0,n);}
        return out.toByteArray();
    }
    // Include unpriced items as well. Prices and level filters only affect rankings.
    void cacheNames(android.content.SharedPreferences prefs){
        android.content.SharedPreferences.Editor edit=prefs.edit();
        for(int dept=0;dept<PLACES.length;dept++){
            edit.putStringSet("marketRecipes:"+dept,catalog.get(dept));
            for(int level=1;level<=3;level++)
                edit.putStringSet(StationLevel.tier(dept,level),tiers.get(dept*3+level-1));
        }
        edit.apply();
    }
    List<String> candidates(int department,int level){
        return new ArrayList<>(ranking(department,level).keySet());
    }
    private static double hours(JSONObject item,int level){
        JSONObject levels=item.optJSONObject("durations_by_level");
        JSONObject duration=levels==null?null:levels.optJSONObject(Integer.toString(level));
        double hours=duration==null?0:duration.optDouble("duration_seconds",0)/3600.0;
        return hours<=0?item.optDouble("period_hours",0):hours;
    }
    // The ranking divides this net profit for one complete batch by its duration.
    // Manual recipes can lose money even though negative rates are hidden in the ranking.
    synchronized Long batchProfit(int department,int level,String output){
        Long result=null;
        for(int i=0;i<recipes.length();i++){
            JSONObject item=recipes.optJSONObject(i);
            if(!PLACES[department].equals(item.optString("place")) || item.optInt("required_level",1)>level)continue;
            String name=displayName(item);
            if(department==1)name=AmmoNames.game(name,item.optString("output_object_id",""));
            if(!name.equals(output))continue;
            double profit=item.optDouble("estimated_profit",Double.NaN);
            if(result!=null || item.optInt("missing_price_count")>0 || !(hours(item,level)>0)
                    || !Double.isFinite(profit) || Math.abs(profit)>=Long.MAX_VALUE/4)return null;
            result=Math.round(profit);
        }
        return result;
    }
    synchronized Map<String,Double> ranking(int department,int level){
        String key=department+":"+level;
        Map<String,Double> cached=rankings.get(key);
        if(cached!=null)return cached;
        String place=PLACES[department];
        Map<String,Double> rates=new HashMap<>();
        for(int i=0;i<recipes.length();i++){
            JSONObject item=recipes.optJSONObject(i);
            if(item==null || !place.equals(item.optString("place")) || item.optInt("missing_price_count")>0 || item.optInt("required_level",1)>level)continue;
            String name=displayName(item);
            // Preserve ranking eligibility independently from manual catalogue aliases.
            if(name.isEmpty() || Arrays.asList("金.300BLK","紫.300BLK","蓝.300BLK",".300 BLK").contains(name))continue;
            double hours=hours(item,level);
            double profit=item.optDouble("estimated_profit",Double.NaN);
            if(hours>0 && profit>=0)rates.put(name,profit/hours);
        }
        ArrayList<String> names=new ArrayList<>(rates.keySet());
        Collections.sort(names,(a,b)->Double.compare(rates.get(b),rates.get(a)));
        Map<String,Double> ordered=new LinkedHashMap<>();
        for(String name:names)ordered.put(name,rates.get(name));
        Map<String,Double> result=Collections.unmodifiableMap(ordered);
        rankings.put(key,result);
        return result;
    }
}
