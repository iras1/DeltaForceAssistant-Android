package local.delta.collector;

import android.content.SharedPreferences;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import org.json.JSONException;
import org.json.JSONObject;

/** Business adapter for one local profile. The application supplies its own market and level rules. */
final class CraftSettings implements CraftPass.Host {
    interface Catalog {
        Iterable<String> ranked(int station);
        default boolean current(){return true;}
        boolean allowed(int station,String recipe);
        Long estimatedNet(int station,String recipe);
        void changed();
    }
    private final SharedPreferences prefs;
    private final Catalog catalog;
    private final PaymentCheck.Editor editor;
    private final List<String> sources=new ArrayList<>();
    private int owner=-1;
    CraftSettings(SharedPreferences prefs,Catalog catalog){
        this(prefs,catalog,null);
    }
    CraftSettings(SharedPreferences prefs,Catalog catalog,PaymentCheck.Editor editor){
        this.prefs=prefs;this.catalog=catalog;this.editor=editor;
    }
    public PaymentCheck.Editor editor(){return editor;}
    public boolean quoteValid(int candidate){
        return !Production.TOP.equals(sources.get(candidate)) || catalog.current();
    }
    static List<String> choices(SharedPreferences prefs,int station)throws JSONException{
        List<String> choices=new ArrayList<>();
        String mode=prefs.getString(Production.ACTIVE,"");
        if(CraftBudget.ONLINE.equals(mode)){choices.add(Production.TOP);return choices;}
        JSONObject plans=new JSONObject(prefs.getString(Production.SAVED,"{}"));
        JSONObject plan=plans.optJSONObject(mode);
        if(Production.enabled(plan)){
            for(Production.Entry e:Production.Queue.read(plan,station).rows)
                if(e.total==0 || e.left>0)choices.add(e.name);
        }else{
            String direct=prefs.getString("recipe"+station,"");
            if("自定义队列".equals(direct)){
                for(String candidate:prefs.getString("queue"+station,"").split("\n"))
                    choices.add(candidate.trim());
            }else choices.add(direct);
        }
        return choices;
    }
    public CraftPass.Plan planFor(int station){
        if(station<0 || station>3)throw new IllegalArgumentException("unknown station");
        List<String> order;
        try{order=choices(prefs,station);}
        catch(JSONException e){throw new IllegalStateException("无法读取制造队列",e);}
        StationBudget budget=new StationBudget(prefs);
        List<String> recipes=new ArrayList<>();
        List<Long> limits=new ArrayList<>();
        owner=station;sources.clear();
        LinkedHashSet<String> visited=new LinkedHashSet<>();
        for(String origin:order){
            boolean ranked=Production.TOP.equals(origin);
            Iterable<String> names=ranked?catalog.ranked(station):java.util.Collections.singletonList(origin);
            for(String name:names){
                if(name==null || name.trim().isEmpty() || Production.NONE.equals(name)
                        || "仅用现有材料".equals(name) || Production.TOP.equals(name))continue;
                // Preserve the origin of a real queue entry even if the same recipe was also ranked.
                if(!visited.add(origin+"\n"+name) || !catalog.allowed(station,name))continue;
                recipes.add(name);
                limits.add(CraftBudget.limit(budget,station,ranked));
                sources.add(origin);
            }
        }
        long[] caps=new long[limits.size()];
        for(int i=0;i<caps.length;i++)caps[i]=limits.get(i);
        return new CraftPass.Plan(recipes.toArray(new String[0]),caps);
    }
    public void started(int station,int candidate,String name,int units){
        if(owner!=station || candidate<0 || candidate>=sources.size())throw new IllegalStateException("invalid booking");
        String source=sources.get(candidate);
        owner=-1;
        try{
            Production.confirmed(prefs,station,name,source,units,catalog.estimatedNet(station,name));
        }catch(JSONException e){throw new IllegalStateException("制造统计写入失败，请核对队列",e);}
        catalog.changed();
    }
}
