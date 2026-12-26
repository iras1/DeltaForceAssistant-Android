package local.delta.collector;

import java.util.*;

/** What the script saw and did, in numbers. Shows at a glance whether pictures were old, recognition was
 *  slow or taps were not sent. No recognised text. */
final class WorkStats {
    private static final String[][] REASONS={
        {"frame expired","画面过期"},{"no fresh frame","没有新画面"},{"target changed","目标变了"},
        {"frame changed","画面变了"},{"expired","画面过期"},{"changed","画面变了"},{"error","触控出错"}};
    private static final class Screen {
        int pictures,repeats,none,looks,late,sent,missed;
        long oldest,slowTake,lookSum,slowLook,slowTap,frames,span;
        double slowest=-1;
        final Map<String,Integer> reasons=new TreeMap<>();
    }
    private final Map<Boolean,Screen> screens=new TreeMap<>();
    private Screen now;
    private long number=-1,received=-1;
    private Boolean last;
    private Screen on(boolean primary){
        if(last==null || last!=primary){number=received=-1;last=primary;}
        return now=screens.computeIfAbsent(primary,p->new Screen());
    }
    /** Pictures the game delivered per second since the previous look, or -1. Only the virtual screen counts them. */
    double rate=-1;
    /** False when the script got the picture it had already seen. */
    synchronized boolean picture(boolean primary,long id,long at,long ageMs,long tookMs){
        Screen s=on(primary);
        rate=-1;
        if(id==number){s.repeats++;s.oldest=Math.max(s.oldest,ageMs);return false;}
        if(!primary && number>=0 && id>number && at>received){
            rate=(id-number)*1000.0/(at-received);
            s.frames+=id-number;s.span+=at-received;
            if(s.slowest<0 || rate<s.slowest)s.slowest=rate;
        }
        number=id;received=at;
        s.pictures++;
        s.oldest=Math.max(s.oldest,ageMs);
        s.slowTake=Math.max(s.slowTake,tookMs);
        return true;
    }
    synchronized void none(boolean primary){on(primary).none++;}
    synchronized void looked(long ms){
        if(now==null)return;
        now.looks++;now.lookSum+=ms;now.slowLook=Math.max(now.slowLook,ms);
        if(ms>=Waits.frame)now.late++;
    }
    synchronized void sent(long ageMs){
        if(now==null)return;
        now.sent++;now.slowTap=Math.max(now.slowTap,ageMs);
    }
    synchronized void missed(String why){
        if(now==null)return;
        String label="其他";
        for(String[] r:REASONS)if(why.contains(r[0])){label=r[1];break;}
        now.missed++;now.reasons.merge(label,1,Integer::sum);
    }
    private static String sec(long ms){return String.format(Locale.ROOT,"%.1f 秒",ms/1000.0);}
    synchronized String report(){
        StringBuilder out=new StringBuilder();
        for(Map.Entry<Boolean,Screen> e:screens.entrySet()){
            Screen s=e.getValue();
            out.append(e.getKey()?"原生屏":"虚拟屏").append("：看了 ").append(s.pictures).append(" 张画面，拿到时最旧 ")
                .append(sec(s.oldest)).append("，取图最慢 ").append(sec(s.slowTake));
            if(s.span>0)out.append(String.format(Locale.ROOT,"，游戏平均每秒送来 %.1f 张，最慢每秒 %.1f 张",s.frames*1000.0/s.span,s.slowest));
            out.append("\n  没有新画面 ").append(s.repeats).append(" 次，等不到画面 ").append(s.none).append(" 次\n");
            if(s.looks>0)out.append("  看一张平均 ").append(sec(s.lookSum/s.looks)).append("，最慢 ").append(sec(s.slowLook))
                .append("，超过 ").append(sec(Waits.frame)).append(" 的有 ").append(s.late).append(" 次\n");
            out.append("  点击发出 ").append(s.sent).append(" 次");
            if(s.sent>0)out.append("，从画面到点击最久 ").append(sec(s.slowTap));
            out.append("；没发出 ").append(s.missed).append(" 次");
            if(s.missed>0)out.append(' ').append(s.reasons);
            out.append('\n');
        }
        return out.length()==0?"还没有识别过游戏画面\n":out.toString();
    }
}