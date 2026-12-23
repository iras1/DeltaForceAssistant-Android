package local.delta.collector;

import java.util.*;
import org.json.*;
import static local.delta.collector.AmmoNamesTest.check;

public class AmmoMigrationChecks {
    public static void main(String[] args)throws Exception{
        CraftSettingsTest m=new CraftSettingsTest();
        String blue="蓝.300BLK",game=".300 BLK V-Max",queue=blue+"\r\n.300 BLK\n";
        m.data.put("recipe1",blue);
        m.data.put("queue1",queue);
        String tier=StationLevel.tier(1,2);
        for(String k:Arrays.asList(tier,"marketRecipes:1"))m.data.put(k,Collections.singleton(blue));
        JSONArray pair=new JSONArray().put(blue).put(blue);
        JSONArray items=new JSONArray().put(new JSONObject().put("name",blue))
            .put(new JSONObject().put("name",blue).put("output_object_id","wrong"));
        JSONObject saved=new JSONObject().put("old",pair).put("new",new JSONObject()
            .put("recipes",pair).put("queues",pair).put("extra",9)
            .put("batch1",new JSONObject().put("items",items)));
        m.data.put(Production.SAVED,saved.toString());
        RecipeAccess.migrateAmmo(m.prefs);
        check(game.equals(m.data.get("recipe1")));
        check((game+"\r\n.300 BLK\n").equals(m.data.get("queue1")));
        for(String k:Arrays.asList(tier,"marketRecipes:1"))check(Collections.singleton(game).equals(m.data.get(k)));
        JSONObject result=new JSONObject((String)m.data.get(Production.SAVED));
        check(result.getJSONArray("old").getString(1).equals(game));
        JSONObject plan=result.getJSONObject("new");
        check(plan.getInt("extra")==9);
        for(String key:Arrays.asList("recipes","queues")){
            check(plan.getJSONArray(key).getString(0).equals(blue));
            check(plan.getJSONArray(key).getString(1).equals(game));
        }
        items=plan.getJSONObject("batch1").getJSONArray("items");
        check(items.getJSONObject(0).getString("name").equals(game));
        check(items.getJSONObject(1).getString("name").equals(blue));
        Map<String,Object> copy=new HashMap<>(m.data);
        RecipeAccess.migrateAmmo(m.prefs);
        check(copy.equals(m.data));
        JSONArray feed=new JSONArray();
        for(String place:Arrays.asList("tech","pharmacy","armory","workbench","workbench"))
            feed.put(new JSONObject().put("place",place).put("output_name",blue)
                .put("required_level",2).put("period_hours",1).put("estimated_profit",10)
                .put("output_object_id",feed.length()==4?"wrong":"37280300001"));
        for(int i=0;i<2;i++){
            ProfitPlan market=new ProfitPlan(new JSONObject().put("recipes",feed).toString().getBytes("UTF-8"));
            market.cacheNames(m.prefs);
            RecipeAccess.migrateAmmo(m.prefs);
            check(market.ranking(1,3).isEmpty());
            check(market.icon(1,game)!=null && market.icon(0,game)==null);
            check(new HashSet<>(Arrays.asList(game,blue)).equals(m.data.get(tier)));
        }
        System.out.println("Migration checks "+AmmoNamesTest.n);
    }
}
