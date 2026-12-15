package local.delta.collector;

import android.view.*;
import android.widget.*;

final class PlanPanel extends Panel {
    private final TaskPlan plan;
    private final LinearLayout settings;
    private final Button save;
    private final TextView error;
    private final Button[] modes=new Button[3], days=new Button[8];

    PlanPanel(Console ui){
        super(ui,"任务计划");
        plan=new TaskPlan(ui.prefs);
        LinearLayout options=ui.segmentGroup(root);
        root.removeView(options);
        root.addView(options,2);
        for(int i=0;i<modes.length;i++){
            int mode=i;
            modes[i]=ui.action(options,TaskPlan.MODES[i],()->{plan.mode=mode;render();});
        }
        settings=content;
        error=ui.label(footer,"",13,ui.danger);
        error.setPadding(d(4),d(5),0,0);
        ui.gap(footer,8);
        save=ui.action(ui.row(footer),"保存计划",()->{
            if(!app.canStartTask() || !plan.error().isEmpty())return;
            android.content.SharedPreferences.Editor edit=ui.prefs.edit();
            plan.save(edit);
            edit.apply();
            dialog.dismiss();
            ui.refreshRunControl();
            app.msg(plan.mode==TaskPlan.TIMER?"定时计划已保存，点击开始任务后生效":"已选择"+TaskPlan.MODES[plan.mode]);
        });
        primary(save);
        render();
    }
    private void title(String text){ui.gap(settings,14);ui.strong(settings,text,14,ui.accent);ui.gap(settings,5);}
    private void render(){
        settings.removeAllViews();
        for(int i=0;i<modes.length;i++){
            ui.segment(modes[i],plan.mode==i);
            modes[i].setTextSize(13);
        }
        if(plan.mode!=TaskPlan.TIMER){
            ui.gap(settings,16);
            ui.label(settings,plan.mode==TaskPlan.ONCE?"点击开始后立即执行一轮，完成后停止。":
                    "按最早完工时间上线",14,ui.muted);
            ui.gap(settings,10);
            validatePlan();
            return;
        }
        title("触发方式");
        LinearLayout triggers=ui.row(settings);
        selected(ui.action(triggers,"固定时刻",()->{plan.interval=false;render();}),!plan.interval);
        selected(ui.action(triggers,"固定间隔",()->{plan.interval=true;render();}),plan.interval);
        title("星期");
        String[] weekdays={"每天","周一","周二","周三","周四","周五","周六","周日"};
        LinearLayout row=null;
        for(int i=0;i<days.length;i++){
            if(i%4==0)row=ui.row(settings);
            int pos=i;
            days[i]=ui.action(row,weekdays[i],()->{
                if(pos==0)plan.days=plan.days==127?0:127;
                else plan.days^=1<<(pos-1);
                validatePlan();
            });
        }
        if(plan.interval){
            title("间隔时长");
            ui.action(ui.row(settings),plan.minutes/60+" 小时 "+plan.minutes%60+" 分钟",()->pickTime(-1)).setTextColor(ui.accent);
            ui.label(settings,"从点击开始起计算间隔，跳过未选中的星期。",13,ui.muted);
        }else{
            title("时刻");
            for(int minute:plan.times){
                LinearLayout slot=ui.row(settings);
                ui.action(slot,plan.format(minute),()->pickTime(minute)).setTextColor(ui.ink);
                iconButton(slot,"trash","删除 "+plan.format(minute),ui.danger,()->{plan.times.remove(minute);render();});
            }
            ui.action(ui.row(settings),"＋  添加时刻",()->pickTime(-1)).setTextColor(ui.accent);
        }
        validatePlan();
    }
    private void validatePlan(){
        if(plan.mode==TaskPlan.TIMER)for(int i=0;i<days.length;i++)
            selected(days[i],i==0?plan.days==127:(plan.days&(1<<(i-1)))!=0);
        String problem=plan.error();
        error.setText(problem);error.setVisibility(problem.isEmpty()?View.GONE:View.VISIBLE);
        save.setEnabled(problem.isEmpty());save.setAlpha(save.isEnabled()?1f:.45f);
    }

    private void pickTime(int old){
        Wheels p=new Wheels(ui,plan.interval?"间隔时长":"选择时间");
        int initial=plan.interval?plan.minutes:old<0?480:old;
        class Clock {
            NumberPicker h,m,period;
            boolean full=plan.interval || plan.use24;
            int value(){
                int hour=full?h.getValue():h.getValue()%12+period.getValue()*12;
                return hour*60+m.getValue();
            }
            void draw(int v){
                p.wheels.removeAllViews();p.controls.removeAllViews();
                if(!plan.interval){
                    for(int n=0;n<2;n++){
                        boolean use24=n==1;
                        Button b=ui.action(p.controls,use24?"24h":"12h",()->{
                            int before=value();full=use24;draw(before);
                        });
                        selected(b,full==use24);
                    }
                }
                if(!full)period=p.wheel(0,1,v/720,new String[]{"上午","下午"});
                h=full?p.wheel(0,23,v/60,null):p.wheel(1,12,(v/60+11)%12+1,null);
                ui.strong(p.wheels,"∶",23,ui.accent);
                m=p.wheel(0,59,v%60,null);
            }
        }
        Clock clock=new Clock();clock.draw(initial);
        p.actions(()->{
            int v=clock.value();
            if(plan.interval){
                if(v==0){Toast.makeText(app,"间隔至少为 1 分钟",Toast.LENGTH_SHORT).show();return;}
                plan.minutes=v;
            }else{
                if(old!=v && plan.times.contains(v)){Toast.makeText(app,"该时间已存在",Toast.LENGTH_SHORT).show();return;}
                plan.use24=clock.full;
                plan.times.remove(old);plan.times.add(v);
            }
            p.dialog.dismiss();render();
            if(old<0)scroll.post(()->scroll.fullScroll(View.FOCUS_DOWN));
        });
    }
}
