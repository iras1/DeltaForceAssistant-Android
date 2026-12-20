package local.delta.collector;

import android.content.SharedPreferences;
import android.graphics.Bitmap;
import org.json.JSONArray;
import org.json.JSONObject;

final class IncomeChecks {
    private static final String NAME="测试配方";
    private static ProfitPlan feed(int first)throws Exception{
        return feed(first,false);
    }
    private static ProfitPlan feed(int first,boolean fallback)throws Exception{
        JSONArray items=new JSONArray();
        String[] places={"tech","workbench","pharmacy","armory"};
        int[] profits={first,300000,-5000,0};
        for(int i=0;i<4;i++)items.put(new JSONObject().put("place",places[i]).put("required_level",2)
                .put("output_name",NAME).put("estimated_profit",profits[i]).put("period_hours",3)
                .put("durations_by_level",new JSONObject().put("3",new JSONObject().put("duration_seconds",7200))));
        items.put(new JSONObject().put("place","tech").put("required_level",1).put("output_name","缺报价")
                .put("period_hours",1).put("estimated_profit",500).put("missing_price_count",1));
        if(fallback)items.put(new JSONObject().put("place","tech").put("required_level",1).put("output_name","备选")
                .put("estimated_profit",600000).put("period_hours",3)
                .put("durations_by_level",new JSONObject().put("3",new JSONObject().put("duration_seconds",7200))));
        return new ProfitPlan(new JSONObject().put("recipes",items).toString().getBytes("UTF-8"));
    }
    private static void check(boolean value){if(!value)throw new AssertionError();}
    private static void expect(Main m,long now,String expected){
        String got=BatchIncome.display(m.prefs,m.activePackage,now);
        if(!expected.equals(got))throw new AssertionError(expected+" vs "+got+" "+m.fields);
    }
    private static void save(Main m,int i,long end,BatchIncome started){
        SharedPreferences.Editor e=m.prefs.edit().putLong("end"+i,end);
        BatchIncome.record(m.prefs,e,m.activePackage,i,end,started);
        e.putString(StationStatus.itemKey(m.activePackage,i),"◆"+NAME+" × 150").apply();
    }
    private static MarketGate<ProfitPlan> cache(ProfitPlan plan)throws Exception{
        MarketGate.Store<ProfitPlan> store=new MarketGate.Store<ProfitPlan>(){
            public MarketGate.Limit readLimit(){return new MarketGate.Limit(0,0,false);}
            public void saveLimit(MarketGate.Limit l){}
            public MarketGate.Snapshot<ProfitPlan> readSnapshot(){return new MarketGate.Snapshot<>(plan,1000);}
            public void saveSnapshot(MarketGate.Snapshot<ProfitPlan> snapshot){}
        };
        MarketGate<ProfitPlan> gate=new MarketGate<>(store,()->2000L,()->{throw new AssertionError("network");},Runnable::run);
        gate.request(MarketGate.Trigger.CACHE).get();
        return gate;
    }
    public static void main(String[] args)throws Exception{
        ProfitPlan p=feed(600000);
        check(p.ranking(0,2).get(NAME)==200000 && p.ranking(0,3).get(NAME)==300000);
        check(p.batchProfit(0,2,NAME)==600000 && p.batchProfit(0,3,NAME)==600000);
        check(p.batchProfit(0,1,NAME)==null && p.batchProfit(0,3,"缺报价")==null);
        Main a=new Main("exact",0),b=new Main("exact",0);
        expect(a,0,"—");
        for(int i=0;i<4;i++)save(a,i,100000+i*100000,BatchIncome.quote(p,i,3,NAME));
        expect(a,1,"+89.5万");
        expect(b,1,"—");
        save(b,0,500000,BatchIncome.quote(feed(1200),0,3,NAME));
        expect(b,1,"+1,200");
        save(a,0,101000,null);
        expect(a,99000,"+89.5万");
        expect(a,101000,"+29.5万");
        expect(a,200000,"−5,000");
        expect(a,300000,"0");
        expect(a,400000,"—");
        save(a,0,600000,null);
        expect(a,1,"—");
        save(b,1,900000,BatchIncome.quote(null,1,3,NAME));
        expect(b,1,"—");
        save(b,1,0,null);
        expect(b,1,"+1,200");
        b.fields.put(StationStatus.itemKey("game",0),NAME+"高级型");
        expect(b,1,"—");
        for(boolean nativeScreen:new boolean[]{false,true}){
            Bitmap.off=nativeScreen?58:101;
            Main host=new Main("exact",0){boolean nativeMode(){return nativeScreen;}};
            host.market=cache(p);
            String result=new CollectTask(host,new LineReader(),new TaskTrace()).run(false,false);
            if(host.orders!=1 || host.paid!=1)throw new AssertionError(result);
            host.market=cache(feed(1));
            expect(host,System.currentTimeMillis(),"+60.0万");
        }
        ProfitPlan ranked=feed(700000,true);
        for(boolean nativeScreen:new boolean[]{false,true})
            RefillChecks.partial(nativeScreen,2,"确定","对局内拾取获得","stable",true,true,cache(ranked));
        System.out.println("PASS ranked refill fallback on both displays");
        System.out.println("PASS opening net profit, resync, four clocks, missing/negative, profile isolation and both display replays");
    }
}
