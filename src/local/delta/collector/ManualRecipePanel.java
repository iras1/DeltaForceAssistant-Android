package local.delta.collector;

import android.content.SharedPreferences;
import android.text.InputType;
import android.view.inputmethod.EditorInfo;
import android.widget.*;
import java.util.*;
import org.json.JSONException;

final class ManualRecipePanel extends Panel {
    private final Button[] stations=new Button[Main.DEPT.length];
    private final SharedPreferences file;
    private final EditText input;
    private final TextView summary;
    private int station;

    ManualRecipePanel(Console ui){
        super(ui,"手动添加配方");
        file=app.getSharedPreferences(ManualRecipes.FILE,0);
        ui.gap(content,8);
        ui.strong(content,"选择制造站",14,ui.ink);
        ui.gap(content,5);
        LinearLayout row=null;
        for(int i=0;i<stations.length;i++){
            final int index=i;
            if(i%2==0)row=ui.row(content);
            stations[i]=ui.action(row,Main.DEPT[i],()->select(index));
        }
        ui.gap(content,12);
        ui.strong(content,"配方名称",14,ui.ink);
        ui.gap(content,7);
        input=new EditText(app);
        input.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        input.setSingleLine(true);
        input.setImeOptions(EditorInfo.IME_ACTION_DONE);
        input.setHint("输入游戏内的完整名称");
        input.setTextColor(ui.ink);
        input.setHintTextColor(ui.muted);
        input.setTextSize(16);
        input.setBackground(ui.shape(ui.soft,12));
        input.setPadding(d(14),d(12),d(14),d(12));
        input.setMinimumHeight(d(50));
        content.addView(input,-1,-2);
        ui.gap(content,8);
        ui.strong(content,"名称必须与游戏内的文字完全一致，包括空格、数字和符号。",14,ui.warning);
        ui.gap(content,7);
        ui.label(content,"所有账号共用。添加后可在制造策略里选择，也可以加入队列。",13,ui.muted);
        summary=ui.label(content,"",13,ui.muted);
        summary.setPadding(0,d(10),0,0);
        ui.gap(content,10);
        primary(ui.action(ui.row(footer),"添加配方",this::add));
        select(0);
    }
    private void select(int index){
        station=index;
        input.setError(null);
        for(int i=0;i<stations.length;i++)selected(stations[i],i==index);
        Set<String> added=ManualRecipes.names(file,station);
        summary.setText(added.isEmpty()?"":Main.DEPT[station]+"已添加  ·  "+String.join("、",added));
        summary.setVisibility(added.isEmpty()?android.view.View.GONE:android.view.View.VISIBLE);
    }
    private void add(){
        String name=input.getText().toString().trim();
        try{
            Set<String> known=new HashSet<>(app.recipeCatalog().get(station));
            known.addAll(app.gameData().season.recipes.get(station).keySet());
            for(String id:Profiles.ids(app))
                known.addAll(Profiles.prefs(app,id).getStringSet("marketRecipes:"+station,Collections.emptySet()));
            String error=ManualRecipes.add(file,station,name,known);
            if(!error.isEmpty()){input.setError(error);return;}
        }catch(java.io.IOException e){
            Toast.makeText(app,"读取配方失败，请重试",Toast.LENGTH_SHORT).show();
            return;
        }
        dialog.dismiss();
        ui.refreshStrategy();
        Toast.makeText(app,"已添加到"+Main.DEPT[station]+" · "+name,Toast.LENGTH_SHORT).show();
    }
    static void reset(Console ui){
        Main app=ui.app;
        if(app.busy || (app.taskActive() && app.nextPass<=0)){
            Toast.makeText(app,"请等本轮结束后再重置配方",Toast.LENGTH_SHORT).show();
            return;
        }
        List<SharedPreferences> accounts=new ArrayList<>();
        for(String id:Profiles.ids(app))accounts.add(Profiles.prefs(app,id));
        try{
            ManualRecipes.reset(app.getSharedPreferences(ManualRecipes.FILE,0),accounts);
        }catch(JSONException e){
            Toast.makeText(app,"无法读取制造计划，未重置配方",Toast.LENGTH_LONG).show();
            return;
        }
        ui.refreshStations();
        ui.refreshStrategy();
        Toast.makeText(app,"已重置所有账号的配方",Toast.LENGTH_SHORT).show();
    }
}
