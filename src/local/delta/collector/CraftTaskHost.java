package local.delta.collector;

import android.content.SharedPreferences;
import java.util.Collections;

/** Application-side bindings. The owner supplies the existing round and market snapshot.
 *  No account discovery, price download or secret storage is performed by the pipeline. */
final class CraftTaskHost implements CraftSettings.Catalog,PaymentCheck.Editor {
    private final Main app;
    private final SharedPreferences prefs;
    private final MarketGate.Snapshot<ProfitPlan> prices;
    private CraftTaskHost(Main app,MarketGate.Snapshot<ProfitPlan> prices){
        this.app=app;this.prices=prices;
        prefs=app.getPreferences(0);
    }
    static CraftSettings bind(Main app,MarketGate.Snapshot<ProfitPlan> prices){
        CraftTaskHost task=new CraftTaskHost(app,prices);
        return new CraftSettings(task.prefs,task,task);
    }
    public boolean current(){
        return app.market!=null && app.market.usable(prices);
    }
    public Iterable<String> ranked(int station){
        if(!current()){
            app.progress("收益快照不可用，跳过最高时薪候选");
            return Collections.emptyList();
        }
        return prices.value.candidates(station,StationLevel.current(prefs,station));
    }
    public boolean allowed(int station,String recipe){
        int level=StationLevel.current(prefs,station);
        return StationLevel.allowed(prefs,station,level,recipe)
            && !RecipeAccess.blocked(prefs,app.activePackage,level,station,recipe);
    }
    public Long estimatedNet(int station,String recipe){
        return BatchIncome.quote(BatchIncome.current(app.market),station,StationLevel.current(prefs,station),recipe).net;
    }
    public void changed(){app.runOnUiThread(app.desk::productionChanged);}
    public boolean configured(){return app.hasGameSecret();}
    public int fill()throws Exception{
        app.checkTaskCancellation();
        return app.fillGameEditor();
    }
}
