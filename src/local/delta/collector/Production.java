package local.delta.collector;

import android.content.SharedPreferences;
import org.json.*;
import java.util.*;

/** One queue per station per custom strategy. Zero total means unlimited, zero left means done. */
final class Production {
    static final String SAVED="manufacturingPresets", ACTIVE="manufacturingPreset", OUTPUT="productionCounts";
    private static final String QUANTITIES="productionQuantities";
    static final String NONE="不进行制造", TOP="最高时薪";

    static final class Entry {
        String name;
        int total, left;
        Entry(String name,int total){this.name=name;this.total=left=total;}
        String count(){return total==0?"无限":String.valueOf(left);}
    }

    static final class Queue {
        final List<Entry> rows=new ArrayList<>();
        boolean loop;
        Entry current(){
            for(Entry e:rows)if(e.total==0 || e.left>0)return e;
            return null;
        }
        String recipe(){Entry e=current();return e==null?NONE:e.name;}
        void reset(){for(Entry e:rows)e.left=e.total;}
        void advance(){advance(current());}
        void advance(Entry e){
            if(e==null || e.total==0)return;
            if(--e.left==0 && !loop)rows.remove(e);
            if(loop && current()==null)reset();
        }
        JSONObject encode() throws JSONException {
            JSONArray list=new JSONArray();
            for(Entry e:rows)list.put(new JSONObject().put("name",e.name).put("total",e.total).put("left",e.left));
            return new JSONObject().put("loop",loop).put("items",list);
        }
        static Queue read(JSONObject plan,int dept){
            Queue q=new Queue();
            JSONObject data=plan.optJSONObject("batch"+dept);
            if(data==null)return q;
            q.loop=data.optBoolean("loop");
            JSONArray list=data.optJSONArray("items");
            for(int i=0;list!=null && i<list.length();i++){
                JSONObject row=list.optJSONObject(i);
                if(row==null || row.optString("name").isEmpty())continue;
                Entry e=new Entry(row.optString("name"),row.optInt("total",1));
                e.left=row.optInt("left",e.total);
                q.rows.add(e);
            }
            return q;
        }
    }

    static boolean enabled(JSONObject plan){return plan!=null && plan.optBoolean("batchMode");}

    // Keep progress and counts in one preferences transaction at the confirmed countdown.
    static synchronized void confirmed(SharedPreferences prefs,int dept,String item,String expected,int quantity,Long net) throws JSONException {
        SharedPreferences.Editor edit=prefs.edit();
        JSONObject totals=counts(prefs);
        String id=String.valueOf(dept);
        JSONObject station=totals.optJSONObject(id);
        if(station==null){station=new JSONObject();totals.put(id,station);}
        station.put(item,station.optLong(item)+1);
        edit.putString(OUTPUT,totals.toString());
        String pkg=prefs.getString("pkg","");
        if(!pkg.isEmpty()){
            edit.putString(StationStatus.itemKey(pkg,dept),item)
                .putString("state"+dept,"已开始制造，时间待复查").putLong("end"+dept,0);
            BatchIncome.clear(edit,pkg,dept);
        }
        // Old versions stored only starts. Never multiply past starts by today's batch size.
        if(quantity>0 || net!=null){
            JSONObject units=quantities(prefs);
            JSONObject byItem=units.optJSONObject(id);
            if(byItem==null){byItem=new JSONObject();units.put(id,byItem);}
            JSONObject tally=byItem.optJSONObject(item);
            if(tally==null){tally=new JSONObject();byItem.put(item,tally);}
            if(quantity>0){
                tally.put("units",tally.optLong("units")+quantity);
                tally.put("batches",tally.optLong("batches")+1);
            }
            // The opening quote already covers the whole batch, regardless of unit count.
            if(net!=null){
                tally.put("net",tally.optLong("net")+net);
                tally.put("priced",tally.optLong("priced")+1);
            }
            edit.putString(QUANTITIES,units.toString());
        }
        try{
            JSONObject plans=new JSONObject(prefs.getString(SAVED,"{}"));
            JSONObject plan=plans.optJSONObject(prefs.getString(ACTIVE,""));
            if(enabled(plan)){
                Queue q=Queue.read(plan,dept);
                // A fallback candidate may be below the current entry. Skip exhausted loop rows.
                Entry made=null;
                for(Entry e:q.rows){
                    if((e.total==0 || e.left>0) && expected.equals(e.name)){made=e;break;}
                }
                if(made!=null){
                    q.advance(made);
                    plan.put("batch"+dept,q.encode());
                    edit.putString(SAVED,plans.toString()).putString("recipe"+dept,q.recipe());
                }
            }
        }finally{
            // A damaged queue must not erase a confirmed start. Let the caller report the error.
            edit.apply();
        }
    }

    static JSONObject counts(SharedPreferences prefs){
        try{return new JSONObject(prefs.getString(OUTPUT,"{}"));}
        catch(JSONException e){throw new IllegalStateException("无法读取产出日志",e);}
    }
    static JSONObject quantities(SharedPreferences prefs){
        try{return new JSONObject(prefs.getString(QUANTITIES,"{}"));}
        catch(JSONException e){throw new IllegalStateException("无法读取产出数量",e);}
    }
    static String estimate(JSONObject station,String item,long starts){
        JSONObject tally=station==null?null:station.optJSONObject(item);
        if(tally==null || tally.optLong("batches")<=0)return "";
        long known=tally.optLong("batches");
        return "预计产出 "+tally.optLong("units")+" 件"+(known<starts?"（仅 "+known+" 次有数量）":"");
    }
    static synchronized void clear(SharedPreferences prefs){prefs.edit().remove(OUTPUT).remove(QUANTITIES).apply();}
}
