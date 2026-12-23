package local.delta.collector;

import android.content.SharedPreferences;
import java.util.Locale;

/** One snapshot shared by the overview and the outgoing round report. */
final class StationStatus {
    static String itemKey(String pkg,int dept){return "stationItem:"+pkg+":"+dept;}
    final String item, status;
    final boolean warning, running;

    StationStatus(SharedPreferences p,String pkg,int i,long now){
        String state=p.getString("state"+i,"待同步");
        String name=p.getString(itemKey(pkg,i),"待同步产物");
        long end=p.getLong("end"+i,0);
        String selected=p.getString("recipe"+i,"");
        boolean blocked=end==0 && ("空闲".equals(state) || "已领取".equals(state))
                && !"联机最高时薪".equals(p.getString("manufacturingPreset",""))
                && RecipeAccess.blocked(p,pkg,StationLevel.current(p,i),i,selected);
        item=blocked?selected:"未解锁".equals(state)?"":name.isEmpty()?"暂无产物":name;
        running=end>now;
        warning=StationLevel.LOCKED.equals(state) || blocked || (end>0?!running:needsReview(state));
        long seconds=Math.max(0,(end-now+999)/1000);
        status=StationLevel.LOCKED.equals(state)?"未解锁":blocked?RecipeAccess.BLOCKED:end==0?state:!running?"待确认领取":
                String.format(Locale.ROOT,"%02d:%02d:%02d",seconds/3600,seconds/60%60,seconds%60);
    }

    static boolean hasLevelSkip(SharedPreferences p,int count){
        for(int i=0;i<count;i++)if(StationLevel.LOCKED.equals(p.getString("state"+i,"")))return true;
        return false;
    }
    private static boolean needsReview(String state){
        return state.contains("仓库空间不足") || state.contains("未找到该配方") || state.contains("待复查") || state.contains("待领取") || state.contains("列表中未识别到配方");
    }
    static boolean hasReview(SharedPreferences p,int count){
        for(int i=0;i<count;i++)if(needsReview(p.getString("state"+i,"")))return true;
        return false;
    }
    static String summary(SharedPreferences p,String pkg,String[] departments,long now){
        StringBuilder text=new StringBuilder(hasReview(p,departments.length)?"本轮已检查完，部分站点待复查":hasLevelSkip(p,departments.length)
                ?"任务异常\n本轮收菜完成，已跳过等级不足的制造站，请核对制造总览中的等级"
                :"成功完成一轮收菜");
        for(int i=0;i<departments.length;i++){
            StationStatus station=new StationStatus(p,pkg,i,now);
            text.append('\n').append(departments[i]).append("：");
            if(!station.item.isEmpty() && !"暂无产物".equals(station.item) && !"待同步产物".equals(station.item))
                text.append(station.item).append(" · ");
            if(station.running)text.append("制造中，剩余 ");
            text.append(station.status);
        }
        return text.toString();
    }
}
