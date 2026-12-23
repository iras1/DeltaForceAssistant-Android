package local.delta.collector;

import android.content.SharedPreferences;
import android.text.InputType;
import android.view.Gravity;
import android.view.inputmethod.InputMethodManager;
import android.widget.*;

final class BudgetPanel extends Panel {
    private final StrategyPanel strategy;
    BudgetPanel(Console ui,StrategyPanel strategy){
        super(ui,Profiles.visible(ui.app).size()>1
                ?"补料预算 · "+Profiles.label(ui.app,strategy.profileId):"补料预算");
        this.strategy=strategy;
    }

    void open(Runnable saved){
        StationBudget budget=new StationBudget(strategy.prefs);
        int ranked=CraftBudget.rankMask(strategy.prefs);
        Switch limit=ui.toggle(content,"限制每站补料预算",budget.limited);
        limit.setEnabled(ranked!=15);
        TextView info=ui.label(content,"",13,ui.muted);
        ui.gap(content,12);
        LinearLayout group=ui.column();
        content.addView(group,-1,-2);
        EditText[] fields=new EditText[Main.DEPT.length];
        TextView[] names=new TextView[fields.length];
        for(int i=0;i<fields.length;i++){
            LinearLayout row=ui.row(group);
            row.setMinimumHeight(d(58));
            TextView name=names[i]=ui.flex(row,Main.DEPT[i],15,ui.ink);
            EditText field=fields[i]=new EditText(app);
            field.setContentDescription(Main.DEPT[i]+"补料预算");
            field.setSingleLine(true);
            field.setInputType(InputType.TYPE_CLASS_NUMBER);
            field.setTextSize(16);
            field.setGravity(Gravity.END|Gravity.CENTER_VERTICAL);
            field.setPadding(d(12),0,d(12),0);
            field.setBackground(ui.shape(ui.soft,12));
            if((ranked & (1<<i))!=0){
                field.setHint("不限额");
                field.setHintTextColor(ui.muted);
                field.setContentDescription(Main.DEPT[i]+"最高时薪，补料不限额");
            }else field.setText(Long.toString(budget.left(i)));
            field.setSelectAllOnFocus(true);
            row.addView(field,d(137),d(44));
        }
        Runnable refresh=()->{
            boolean enabled=limit.isChecked();
            String tip=enabled?"每次普通补料单独核对，填 0 可免费合成。确认变价时会继续购买，实际花费可能超过预算。":"补料不限额，已设置的金额会保留。";
            if(ranked!=0)tip+=" 最高时薪不限额，切回指定配方后恢复原预算。";
            info.setText(tip);
            group.setAlpha(enabled?1f:.6f);
            for(int i=0;i<fields.length;i++){
                boolean editable=CraftBudget.editable(enabled,ranked,i);
                names[i].setTextColor(editable?ui.ink:ui.muted);
                ui.stationIcon(names[i],i,editable);
                fields[i].setEnabled(editable);
                fields[i].setAlpha(enabled && !editable?.55f:1f);
                fields[i].setTextColor(editable?ui.ink:ui.muted);
                if(!editable){fields[i].setError(null);fields[i].clearFocus();}
            }
            if(!enabled)app.getSystemService(InputMethodManager.class).hideSoftInputFromWindow(limit.getWindowToken(),0);
        };
        ui.label(group,"每站可填 0 至 9,999,999 哈夫币",12,ui.muted);
        limit.setOnCheckedChangeListener((v,checked)->refresh.run());
        refresh.run();
        ui.gap(footer,12);
        LinearLayout buttons=ui.row(footer);
        ui.action(buttons,"取消",dialog::dismiss);
        primary(ui.action(buttons,"保存",()->{
            if(!strategy.canEdit())return;
            SharedPreferences.Editor edit=strategy.prefs.edit().putBoolean("budgetLimited",limit.isChecked());
            for(int i=0;i<fields.length;i++){
                if((ranked & (1<<i))!=0){
                    // Preserve even unsplit legacy values before dropping the old shared key.
                    edit.putLong(StationBudget.key(i),budget.left(i));
                    continue;
                }
                long value=StationBudget.parse(fields[i].getText().toString());
                if(value<0 && limit.isChecked()){
                    fields[i].requestFocus();
                    fields[i].setError("请输入 0 至 9,999,999 的整数");
                    return;
                }
                edit.putLong(StationBudget.key(i),value<0?budget.left(i):value);
            }
            edit.remove("budget").apply();
            dialog.dismiss();
            saved.run();
        }));
        show();
    }
}
