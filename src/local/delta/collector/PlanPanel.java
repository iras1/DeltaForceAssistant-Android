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
            edit.remove(PatrolState.TRACKED);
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
                    "按最早完工时间上线。",14,ui.muted);
            if(plan.mode==TaskPlan.AUTO)exclusionSettings();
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
    private void exclusionSettings(){
        ui.gap(settings,12);
        ui.divide(settings,0);
        ui.gap(settings,6);
        Switch toggle=ui.toggle(settings,"防顶号 · 排除上线时段",plan.exclude);
        toggle.setTextSize(16);
        toggle.setTypeface(null,1);
        TextView help=ui.label(settings,"在其他设备玩游戏时，避免助手上号把你挤下线。排除时段内不自动上号，首轮和后续巡检都顺延到时段结束。",13,ui.muted);
        help.setLineSpacing(d(3),1);
        LinearLayout rows=ui.column();
        settings.addView(rows,-1,-2);
        rows.setVisibility(plan.exclude?View.VISIBLE:View.GONE);
        toggle.setOnCheckedChangeListener((button,on)->{
            plan.exclude=on;
            rows.setVisibility(on?View.VISIBLE:View.GONE);
            validatePlan();
        });
        ui.gap(rows,10);
        for(String range:plan.exclusions){
            LinearLayout slot=ui.row(rows);
            boolean valid=range.matches("[0-9]{2}:[0-9]{2}-[0-9]{2}:[0-9]{2}");
            String label=valid?range.substring(0,5)+"   至   "+(range.substring(0,5).compareTo(range.substring(6))>0?"次日 ":"")+range.substring(6):"无效时段";
            Button edit=ui.action(slot,label,()->pickRange(range));
            edit.setContentDescription("修改排除时段 "+label);
            edit.setTextColor(ui.accent);
            iconButton(slot,"trash","删除时段 "+label,ui.danger,()->{plan.exclusions.remove(range);render();});
        }
        Button add=ui.action(ui.row(rows),"＋  添加排除时段",()->pickRange(null));
        add.setTextColor(ui.accent);ui.press(add,ui.tint,12);
        ui.gap(rows,5);
        TextView rule=ui.label(rows,"按手机时间每天生效，可跨午夜。重叠时段会合并，已开始的一轮会正常结束。",12,ui.muted);
        rule.setLineSpacing(d(3),1);
    }
    private void pickRange(String old){
        Wheels p=new Wheels(ui,old==null?"添加排除时段":"修改排除时段");
        int start=java.time.LocalTime.now().getHour()*60,end=(start+120)%1440;
        if(old!=null && new DailyExclusions(java.util.Collections.singleton(old)).error.isEmpty()){
            start=DailyExclusions.minute(old,0);end=DailyExclusions.minute(old,6);
        }else if(old==null){
            for(int k=0;k<24 && plan.exclusions.contains(TaskPlan.clock(start)+"-"+TaskPlan.clock(end));k++){
                start=end;end=(start+120)%1440;
            }
        }
        TextView from=ui.flex(p.controls,"开始时间",14,ui.accent);
        TextView to=ui.flex(p.controls,"结束时间",14,ui.accent);
        from.setGravity(Gravity.CENTER);to.setGravity(Gravity.CENTER);
        NumberPicker h1=p.wheel(0,23,start/60,null);
        ui.strong(p.wheels,"∶",20,ui.ink);
        NumberPicker m1=p.wheel(0,59,start%60,null);
        ui.strong(p.wheels,"  —  ",16,ui.muted);
        NumberPicker h2=p.wheel(0,23,end/60,null);
        ui.strong(p.wheels,"∶",20,ui.ink);
        NumberPicker m2=p.wheel(0,59,end%60,null);
        TextView preview=ui.label(p.content,"",13,ui.muted);
        preview.setGravity(Gravity.CENTER);preview.setPadding(0,d(3),0,d(8));
        class Range {
            int a(){return h1.getValue()*60+m1.getValue();}
            int b(){return h2.getValue()*60+m2.getValue();}
            String value(){return TaskPlan.clock(a())+"-"+TaskPlan.clock(b());}
            boolean refresh(){
                int begin=a(),end=b();
                boolean duplicate=!value().equals(old) && plan.exclusions.contains(value());
                boolean ok=begin!=end && !duplicate;
                to.setText(begin>end?"结束时间（次日）":"结束时间");
                preview.setTextColor(ok?ui.muted:ui.danger);
                preview.setText(begin==end?"开始和结束时间不能相同":duplicate?"该排除时段已存在":
                        "每天 "+TaskPlan.clock(begin)+" 至 "+(begin>end?"次日 ":"")+TaskPlan.clock(end)+" 不自动上号");
                return ok;
            }
        }
        Range range=new Range();
        for(NumberPicker wheel:new NumberPicker[]{h1,m1,h2,m2})
            wheel.setOnValueChangedListener((picker,previous,value)->range.refresh());
        range.refresh();
        p.actions(()->{
            if(!range.refresh())return;
            if(old!=null)plan.exclusions.remove(old);
            plan.exclusions.add(range.value());
            p.dialog.dismiss();render();
            if(old==null)scroll.post(()->scroll.fullScroll(View.FOCUS_DOWN));
        });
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
