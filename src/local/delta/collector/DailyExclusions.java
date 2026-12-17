package local.delta.collector;

import java.time.*;
import java.time.zone.ZoneOffsetTransition;
import java.util.*;

/** Daily local wall-clock exclusions. Start is inclusive, end is exclusive. */
final class DailyExclusions {
    static final DailyExclusions OFF=new DailyExclusions();
    private static final int DAY=24*60;
    private final BitSet blocked=new BitSet(DAY);
    final String error;

    private DailyExclusions(){error="";}
    DailyExclusions(Collection<String> ranges){
        boolean invalid=false;
        for(String range:ranges){
            if(range==null || !range.matches("(?:[01]\\d|2[0-3]):[0-5]\\d-(?:[01]\\d|2[0-3]):[0-5]\\d")){
                invalid=true;break;
            }
            int start=minute(range,0),end=minute(range,6);
            if(start==end){invalid=true;break;}
            if(start<end)blocked.set(start,end);
            else{blocked.set(start,DAY);blocked.set(0,end);}
        }
        error=invalid?"请重新设置无效的排除时段":ranges.isEmpty()?"请添加至少一个排除时段":
                blocked.cardinality()==DAY?"排除时段已覆盖全天，请留出可上线的时间":"";
    }
    static int minute(String range,int index){
        return Integer.parseInt(range.substring(index,index+2))*60+Integer.parseInt(range.substring(index+3,index+5));
    }
    long next(long candidate,ZoneId zone){
        if(!error.isEmpty())return Long.MAX_VALUE;
        if(blocked.isEmpty())return candidate;
        Instant cursor=Instant.ofEpochMilli(candidate);
        for(;;){
            ZonedDateTime local=cursor.atZone(zone);
            int minute=local.getHour()*60+local.getMinute(),clear=blocked.nextClearBit(minute);
            if(clear==minute)return cursor.toEpochMilli();
            Instant end=local.toLocalDate().atStartOfDay().plusMinutes(clear).toInstant(local.getOffset());
            // Re-evaluate at an offset change, including the second occurrence of a repeated hour.
            ZoneOffsetTransition change=zone.getRules().nextTransition(cursor);
            cursor=change!=null && change.getInstant().isBefore(end)?change.getInstant():end;
        }
    }
    long next(long candidate){return this==OFF?candidate:next(candidate,ZoneId.systemDefault());}
    boolean blockedNow(){
        if(this==OFF)return false;
        long now=System.currentTimeMillis();
        return next(now)>now;
    }
}
