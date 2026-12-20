package local.delta.collector;

import android.content.SharedPreferences;
import android.text.InputType;
import android.view.Gravity;
import android.view.inputmethod.InputMethodManager;
import android.widget.*;

final class BudgetPanel extends Panel {
    private final StrategyPanel strategy;
    BudgetPanel(Console ui,StrategyPanel strategy){super(ui,"补料预算");this.strategy=strategy;}

    void open(Runnable saved){
        StationBudget budget=new StationBudget(strategy.prefs);
        Switch limit=ui.toggle(content,"限制每站补料预算",budget.limited);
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
            field.setText(Long.toString(budget.left(i)));
            field.setSelectAllOnFocus(true);
            row.addView(field,d(137),d(44));
        }
        Runnable refresh=()->{
            boolean enabled=limit.isChecked();
            info.setText(enabled?"每轮各站独立计算，单位为哈夫币。填 0 仍可用库存合成，跳过付费购买。":"补料不限额，已设置的金额会保留。");
            group.setAlpha(enabled?1f:.6f);
            for(int i=0;i<fields.length;i++){
                names[i].setTextColor(enabled?ui.ink:ui.muted);
                ui.stationIcon(names[i],i,enabled);
                fields[i].setEnabled(enabled);
                fields[i].setTextColor(enabled?ui.ink:ui.muted);
                if(!enabled){fields[i].setError(null);fields[i].clearFocus();}
            }
            if(!enabled)app.getSystemService(InputMethodManager.class).hideSoftInputFromWindow(limit.getWindowToken(),0);
        };
        ui.label(group,"每站可填 0 至 9,999,999",12,ui.muted);
        limit.setOnCheckedChangeListener((v,checked)->refresh.run());
        refresh.run();
        ui.gap(footer,12);
        LinearLayout buttons=ui.row(footer);
        ui.action(buttons,"取消",dialog::dismiss);
        primary(ui.action(buttons,"保存",()->{
            if(!strategy.canEdit())return;
            SharedPreferences.Editor edit=strategy.prefs.edit().putBoolean("budgetLimited",limit.isChecked());
            for(int i=0;i<fields.length;i++){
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
