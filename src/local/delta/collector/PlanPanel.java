package local.delta.collector;

import android.content.SharedPreferences;
import android.view.*;
import android.widget.*;
import java.util.ArrayList;

final class PlanPanel extends Panel {
    private final SharedPreferences plans;
    private final ArrayList<Group> groups=new ArrayList<>();
    private int mode;
    private final LinearLayout settings;
    private final Button save;
    private final TextView error;
    private final Button[] modes=new Button[3];

    private static final class Group {
        final SharedPreferences prefs;
        final String label;
        final TaskPlan plan;
        final Button[] days=new Button[8];
        final String id;
        int selected;

        Group(String id,SharedPreferences prefs,String label,int selected){
            this.id=id;
            this.selected=selected;
            this.prefs=prefs;
            this.label=label;
            plan=new TaskPlan(prefs);
        }
    }

    PlanPanel(Console ui){
        super(ui,"任务计划");
        plans=Profiles.index(app);
        for(String id:Profiles.visible(app)){
            SharedPreferences p=Profiles.prefs(app,id);
            groups.add(new Group(id,p,Profiles.label(app,id),Profiles.choice(plans,id,p)));
        }
        mode=groups.size()==1?groups.get(0).plan.mode:plans.getInt("multiTab",TaskPlan.ONCE);
        LinearLayout options=ui.segmentGroup(root);
        root.removeView(options);
        root.addView(options,2);
        for(int i=0;i<modes.length;i++){
            int index=i;
            modes[i]=ui.action(options,TaskPlan.MODES[i],()->{mode=index;render();scroll.scrollTo(0,0);});
        }
        settings=content;
        error=ui.label(footer,"",13,ui.danger);
        error.setPadding(d(4),d(5),0,0);
        ui.gap(footer,8);
        save=ui.action(ui.row(footer),"保存计划",()->{
            if(!app.canStartTask() || !validatePlan())return;
            boolean multi=groups.size()>1;
            SharedPreferences.Editor selection=plans.edit();
            for(Group group:groups){
                SharedPreferences.Editor edit=group.prefs.edit();
                group.plan.save(edit);
                if(multi){
                    selection.putInt("mode."+group.id,group.selected);
                    edit.putBoolean(TaskPlan.EXCLUDE,group.plan.exclude)
                            .putStringSet(TaskPlan.RANGES,new java.util.HashSet<>(group.plan.exclusions));
                }else if(mode==TaskPlan.ONCE)selection.remove("mode."+group.id);
                else selection.putInt("mode."+group.id,mode);
                edit.remove(PatrolState.TRACKED).apply();
            }
            if(multi)selection.putInt("multiTab",mode);
            selection.apply();
            dialog.dismiss();
            ui.refreshRunControl();
            app.msg(multi?"分身计划已保存，点击开始任务后生效":mode==TaskPlan.TIMER?"定时计划已保存，点击开始任务后生效":"已选择"+TaskPlan.MODES[mode]);
        });
        primary(save);
        render();
    }
    private void title(String text){ui.gap(settings,14);ui.strong(settings,text,14,ui.accent);ui.gap(settings,5);}
    private void render(){
        settings.removeAllViews();
        for(int i=0;i<modes.length;i++){
            ui.segment(modes[i],mode==i);
            modes[i].setTextSize(13);
        }
        boolean multi=groups.size()>1;
        if(mode==TaskPlan.ONCE){
            ui.gap(settings,16);
            ui.label(settings,multi?"点击开始后，所有已开启的分身各执行一轮。":"点击开始后立即执行一轮，完成后停止。",14,ui.muted);
        }else if(!multi){
            Group group=groups.get(0);
            if(mode==TaskPlan.AUTO){
                ui.gap(settings,16);
                ui.label(settings,"按最早完工时间上线。",14,ui.muted);
                exclusionSettings(settings,group.plan);
            }else timerSettings(group);
        }else{
            ui.gap(settings,12);
            ui.label(settings,"每个分身的循环和定时二选一，切换时保留时间设置。",13,ui.muted);
            for(Group group:groups){
                ui.gap(settings,8);
                ui.divide(settings,0);
                Switch toggle=ui.toggle(settings,group.label,group.selected==mode);
                toggle.setTypeface(null,1);
                toggle.setTextSize(15);
                toggle.setOnCheckedChangeListener((button,on)->{
                    group.selected=on?mode:TaskPlan.ONCE;
                    render();
                });
                if(group.selected!=mode){
                    ui.label(settings,group.selected==TaskPlan.ONCE?"未参与循环或定时任务":
                            "已开启"+TaskPlan.MODES[group.selected],12,ui.muted);
                }else if(mode==TaskPlan.AUTO)exclusionSettings(settings,group.plan);
                else timerSettings(group);
            }
        }
        ui.gap(settings,10);
        validatePlan();
    }
    private void timerSettings(Group group){
        TaskPlan plan=group.plan;
        Button[] days=group.days;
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
            ui.action(ui.row(settings),plan.minutes/60+" 小时 "+plan.minutes%60+" 分钟",()->pickTime(plan,-1)).setTextColor(ui.accent);
            ui.label(settings,"从点击开始起计算间隔，跳过未选中的星期。",13,ui.muted);
        }else{
            title("时刻");
            for(int minute:plan.times){
                LinearLayout slot=ui.row(settings);
                ui.action(slot,plan.format(minute),()->pickTime(plan,minute)).setTextColor(ui.ink);
                iconButton(slot,"trash","删除 "+plan.format(minute),ui.danger,()->{plan.times.remove(minute);render();});
            }
            ui.action(ui.row(settings),"＋  添加时刻",()->pickTime(plan,-1)).setTextColor(ui.accent);
        }
    }
    private void exclusionSettings(LinearLayout settings,TaskPlan plan){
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
            Button edit=ui.action(slot,label,()->pickRange(plan,range));
            edit.setContentDescription("修改排除时段 "+label);
            edit.setTextColor(ui.accent);
            iconButton(slot,"trash","删除时段 "+label,ui.danger,()->{plan.exclusions.remove(range);render();});
        }
        Button add=ui.action(ui.row(rows),"＋  添加排除时段",()->pickRange(plan,null));
        add.setTextColor(ui.accent);ui.press(add,ui.tint,12);
        ui.gap(rows,5);
        TextView rule=ui.label(rows,"按手机时间每天生效，可跨午夜。重叠时段会合并，已开始的一轮会正常结束。",12,ui.muted);
        rule.setLineSpacing(d(3),1);
    }
    private void pickRange(TaskPlan plan,String old){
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
            if(old==null && groups.size()==1)scroll.post(()->scroll.fullScroll(View.FOCUS_DOWN));
        });
    }
    private boolean validatePlan(){
        String problem="";
        int auto=0,timer=0;
        boolean multi=groups.size()>1 && mode!=TaskPlan.ONCE;
        for(Group group:groups){
            TaskPlan plan=group.plan;
            plan.mode=multi?group.selected:mode;
            if(plan.mode==TaskPlan.AUTO)auto++;
            if(plan.mode==TaskPlan.TIMER)timer++;
            if(mode==TaskPlan.TIMER && plan.mode==TaskPlan.TIMER){
                for(int i=0;i<group.days.length;i++)
                    selected(group.days[i],i==0?plan.days==127:(plan.days&(1<<(i-1)))!=0);
            }
            String issue=plan.error();
            if(problem.isEmpty() && !issue.isEmpty())
                problem=multi?group.label+" · "+TaskPlan.MODES[plan.mode]+" · "+issue:issue;
        }
        if(multi && auto+timer==0)problem="请至少开启一个分身，或选择仅执行一次";
        save.setText(multi?"保存计划  ·  循环 "+auto+"  定时 "+timer:"保存计划");
        error.setText(problem);error.setVisibility(problem.isEmpty()?View.GONE:View.VISIBLE);
        save.setEnabled(problem.isEmpty());save.setAlpha(save.isEnabled()?1f:.45f);
        return problem.isEmpty();
    }

    private void pickTime(TaskPlan plan,int old){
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
            if(old<0 && groups.size()==1)scroll.post(()->scroll.fullScroll(View.FOCUS_DOWN));
        });
    }
}
