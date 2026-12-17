package local.delta.collector;

import android.content.SharedPreferences;
import java.time.*;
import java.util.*;

/** The timer is anchored to planned starts, not the time the previous run finished. */
final class TaskPlan {
    static final int ONCE=0, AUTO=1, TIMER=2;
    static final String[] MODES={"仅执行一次","无人值守循环","定时任务"};
    int mode, days, minutes;
    boolean interval, use24, exclude;
    static final String EXCLUDE="autoExcludeEnabled", RANGES="autoExcludeRanges";
    final SortedSet<String> exclusions=new TreeSet<>();
    DailyExclusions schedule(){return mode==AUTO && exclude?new DailyExclusions(exclusions):DailyExclusions.OFF;}
    static DailyExclusions autoSchedule(SharedPreferences p){
        if(mode(p)!=AUTO || !p.getBoolean(EXCLUDE,false))return DailyExclusions.OFF;
        return new DailyExclusions(p.getStringSet(RANGES,Collections.emptySet()));
    }
    final SortedSet<Integer> times=new TreeSet<>();

    static int mode(SharedPreferences p){
        return p.getInt("taskMode",p.getBoolean("unattendedChoice",false)?AUTO:ONCE);
    }
    TaskPlan(){}
    TaskPlan(SharedPreferences p){
        mode=mode(p);
        exclude=p.getBoolean(EXCLUDE,false);
        exclusions.addAll(p.getStringSet(RANGES,Collections.emptySet()));
        days=p.getInt("taskDays",127);
        minutes=p.getInt("taskMinutes",60);
        interval=p.getBoolean("taskInterval",false);
        use24=p.getBoolean("task24",true);
        for(String time:p.getStringSet("taskTimes",Collections.emptySet()))times.add(Integer.parseInt(time));
    }
    void save(SharedPreferences.Editor edit){
        if(mode==AUTO)edit.putBoolean(EXCLUDE,exclude).putStringSet(RANGES,new HashSet<>(exclusions));
        Set<String> values=new HashSet<>();
        for(int time:times)values.add(String.valueOf(time));
        edit.putInt("taskMode",mode).putInt("taskDays",days).putInt("taskMinutes",minutes)
            .putBoolean("taskInterval",interval).putBoolean("task24",use24)
            .remove("taskName").putStringSet("taskTimes",values);
    }
    String error(){
        if(mode==AUTO)return schedule().error;
        if(mode!=TIMER)return "";
        if(days==0)return "至少选择一天";
        if(interval && (minutes<1 || minutes>=1440))return "间隔请选择 1 分钟至 23 小时 59 分钟";
        if(!interval && times.isEmpty())return "请至少添加一个触发时刻";
        return "";
    }
    private boolean allowed(LocalDate date){return (days & (1 << (date.getDayOfWeek().getValue()-1)))!=0;}

    long next(long now,long previous,ZoneId zone){
        if(!error().isEmpty())throw new IllegalArgumentException(error());
        if(interval){
            long step=minutes*60000L;
            long base=previous>0?previous:now;
            long next=base+Math.max(1,(now-base)/step+1)*step;
            // Skip closed days without iterating minute by minute.
            for(int i=0;i<9;i++){
                LocalDate date=Instant.ofEpochMilli(next).atZone(zone).toLocalDate();
                if(allowed(date))return next;
                long midnight=date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli();
                next+=Math.max(1,(midnight-next+step-1)/step)*step;
            }
        } else {
            LocalDate today=Instant.ofEpochMilli(now).atZone(zone).toLocalDate();
            for(int i=0;i<=14;i++){
                LocalDate day=today.plusDays(i);
                if(!allowed(day))continue;
                for(int time:times){
                    LocalDateTime local=day.atTime(time/60,time%60);
                    if(zone.getRules().getValidOffsets(local).isEmpty())continue;
                    long candidate=local.atZone(zone).toInstant().toEpochMilli();
                    if(candidate>now && candidate>previous)return candidate;
                }
            }
        }
        throw new IllegalStateException("未找到下一次触发时间");
    }
    static String clock(int value){return String.format(Locale.ROOT,"%02d:%02d",value/60,value%60);}
    String format(int value){
        if(use24)return clock(value);
        int hour=value/60%12;
        return (value<720?"上午 ":"下午 ")+clock((hour==0?12:hour)*60+value%60);
    }
}
