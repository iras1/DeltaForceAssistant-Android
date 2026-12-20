package local.delta.collector;

import android.content.SharedPreferences;
import java.util.Iterator;
import org.json.JSONObject;

/** Display only. Each profile has its own station clocks and opening quotes. */
final class BatchIncome {
    private final String item;
    final Long net;

    private BatchIncome(String item,Long net){this.item=item;this.net=net;}

    static ProfitPlan current(MarketGate<ProfitPlan> market){
        MarketGate.Snapshot<ProfitPlan> snapshot=market==null?null:market.peek();
        return snapshot!=null && market.usable(snapshot)?snapshot.value:null;
    }

    static BatchIncome quote(ProfitPlan prices,int station,int level,String item){
        try{
            return new BatchIncome(item,prices==null?null:prices.batchProfit(station,level,item));
        }catch(RuntimeException invalidQuote){
            return new BatchIncome(item,null);
        }
    }

    static String logTotal(JSONObject counts,JSONObject quantities){
        long total=0;
        boolean priced=false;
        for(int i=0;i<4;i++){
            String id=String.valueOf(i);
            JSONObject station=counts.optJSONObject(id),rows=quantities.optJSONObject(id);
            if(station==null || rows==null)continue;
            for(Iterator<String> names=station.keys();names.hasNext();){
                String name=names.next();
                JSONObject row=rows.optJSONObject(name);
                if(station.optLong(name)<=0 || row==null || row.optLong("priced")<=0 || row.isNull("net"))continue;
                // Each row already sums all quoted starts, including losses.
                total+=row.optLong("net");
                priced=true;
            }
        }
        return priced?HaffBalance.signed(total):"—";
    }

    private static String key(String pkg,int station){return "batchNet:"+pkg+":"+station;}
    static void clear(SharedPreferences.Editor edit,String pkg,int station){
        String k=key(pkg,station);
        edit.remove(k).remove(k+"/item").remove(k+"/end");
    }

    // Commit only after START was confirmed and the overview supplied a countdown.
    // A later sync can shift the observed deadline slightly. Never move the original anchor.
    static void record(SharedPreferences p,SharedPreferences.Editor edit,String pkg,int station,long end,BatchIncome started){
        String k=key(pkg,station);
        if(end>0 && started!=null && started.net!=null){
            edit.putLong(k,started.net).putString(k+"/item",started.item).putLong(k+"/end",end);
        }else if(end<=0 || started!=null || Math.abs(p.getLong(k+"/end",0)-end)>30000L){
            clear(edit,pkg,station);
        }
    }

    static String display(SharedPreferences p,String pkg,long now){
        long total=0;
        boolean running=false;
        for(int i=0;i<4;i++){
            long end=p.getLong("end"+i,0);
            if(end<=now)continue;
            running=true;
            String k=key(pkg,i);
            String item=p.getString(StationStatus.itemKey(pkg,i),"");
            // A partial sum would be misleading, especially if one recipe makes a loss.
            if(!p.contains(k) || item.isEmpty() || Math.abs(p.getLong(k+"/end",0)-end)>30000L
                    || new ExactRecipe(p.getString(k+"/item","")).title(item)==ExactRecipe.MISMATCH)return "—";
            total+=p.getLong(k,0);
        }
        return running?HaffBalance.signed(total):"—";
    }
}
