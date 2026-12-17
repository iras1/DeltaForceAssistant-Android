package local.delta.collector;

import android.app.Dialog;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.text.InputType;
import android.view.*;
import android.widget.*;

final class TimingDialog {
    private final Console ui;
    private final LoginTiming timing;
    private boolean late;
    TimingDialog(Console ui){
        this.ui=ui;
        timing=new LoginTiming(ui.prefs);
        late=timing.late;
    }
    private EditText field(LinearLayout row,int value){
        EditText e=new EditText(ui.app);
        e.setSingleLine();
        e.setInputType(InputType.TYPE_CLASS_NUMBER);
        e.setGravity(Gravity.CENTER);
        e.setTextColor(ui.ink);
        e.setTextSize(16);
        e.setSelectAllOnFocus(true);
        e.setText(String.valueOf(value));
        e.setBackground(ui.shape(ui.soft,10));
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(0,ui.d(40),1);
        p.setMargins(ui.d(7),0,ui.d(7),0);
        row.addView(e,p);
        return e;
    }
    private boolean valid(EditText e){
        if(LoginTiming.parse(e.getText().toString())>=0)return true;
        e.requestFocus();
        e.setError("请输入 0 至 3600 的整数");
        return false;
    }
    void show(){
        Dialog dialog=new Dialog(ui.app);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        ScrollView scroll=new ScrollView(ui.app);
        LinearLayout box=ui.column();
        int pad=ui.d(20);
        box.setPadding(pad,pad,pad,pad);
        scroll.addView(box,-1,-2);
        scroll.setBackground(ui.shape(ui.surface,22));
        ui.strong(box,"登号时间",20,ui.ink);
        ui.gap(box,16);
        LinearLayout line=ui.row(box);
        ui.label(line,"将会  ",15,ui.ink);
        Button direction=ui.compact(line,late?"延后":"提前",()->{});
        direction.setOnClickListener(v->{late=!late;direction.setText(late?"延后":"提前");});
        EditText offset=field(line,timing.seconds);
        offset.setContentDescription("登号偏移秒数");
        ui.label(line,"秒上号",15,ui.ink);
        ui.gap(box,9);
        ui.label(box,"按无人值守循环中最早的完工时间计算。填 0 准时上线，定时任务按原计划执行。",13,ui.muted);
        ui.gap(box,16);
        ui.divide(box,0);
        ui.gap(box,10);
        ui.strong(box,"收菜完成后",16,ui.ink);
        Switch enable=ui.toggle(box,"自动关闭游戏",timing.autoClose);
        LinearLayout close=ui.row(box);
        ui.label(close,"收菜完成",14,ui.ink);
        EditText wait=field(close,timing.closeSeconds);
        wait.setContentDescription("关闭等待秒数");
        ui.label(close,"秒后关闭",14,ui.ink);
        ui.gap(box,7);
        TextView hint=ui.label(box,"",13,ui.muted);
        Runnable update=()->{
            close.setVisibility(enable.isChecked()?View.VISIBLE:View.GONE);
            hint.setText(enable.isChecked()
                ?"虚拟屏　关闭游戏并释放虚拟屏。\n原生屏　只关闭游戏。\n填 0 立即关闭。若下一轮即将开始，将保留游戏。"
                :"虚拟屏　保留游戏和虚拟屏。\n原生屏　保留游戏，可能继续占用手机前台。");
        };
        enable.setOnCheckedChangeListener((v,on)->update.run());
        update.run();
        ui.gap(box,12);
        ui.label(box,"秒数范围为 0–3600，保存后从下次排期生效。",12,ui.muted);
        ui.gap(box,14);
        LinearLayout actions=ui.row(box);
        ui.action(actions,"取消",dialog::dismiss);
        Button save=ui.action(actions,"保存",()->{
            if(!valid(offset) || (enable.isChecked() && !valid(wait)))return;
            ui.prefs.edit().putInt("lead",LoginTiming.parse(offset.getText().toString()))
                .putBoolean("loginLate",late).putBoolean("closeGameAfterRound",enable.isChecked())
                .putInt("closeSeconds",enable.isChecked()?LoginTiming.parse(wait.getText().toString()):timing.closeSeconds)
                .remove("rest").apply();
            dialog.dismiss();
            ui.app.msg("登号时间已保存");
        });
        save.setTextColor(ui.onAccent);ui.press(save,ui.accent,12);
        dialog.setContentView(scroll);
        dialog.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        dialog.show();
        dialog.getWindow().setLayout(Math.min(ui.d(420),ui.app.getResources().getDisplayMetrics().widthPixels-ui.d(32)),-2);
    }
}
