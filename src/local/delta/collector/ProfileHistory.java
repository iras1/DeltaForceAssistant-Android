package local.delta.collector;

import java.util.*;
import java.util.regex.*;

/** A read-only view of newest-first lastRun files. No profile data is copied back. */
final class ProfileHistory {
    private static final Pattern HEAD=Pattern.compile(
            "(?:\\A|\\r?\\n\\r?\\n)(\\d{2}-\\d{2} \\d{2}:\\d{2}(?::\\d{2})?)(?=\\r?\\n|\\z)");
    private static final class Entry {
        final int yearsBack;
        final String key,body;
        Entry(int yearsBack,String key,String body){
            this.yearsBack=yearsBack;this.key=key;this.body=body;
        }
    }
    private final List<Entry> entries=new ArrayList<>();
    private final String today;
    ProfileHistory(String today){this.today=today;}

    void add(String label,String log){
        if(log.isEmpty())return;
        Matcher m=HEAD.matcher(log);
        String day=today,stamp=null,key=null;
        int start=0,years=0;
        while(m.find()){
            if(stamp!=null){
                entries.add(new Entry(years,key,stamp+"  ·  "+label+log.substring(start,m.start())));
            }else if(m.start()>0){
                unknown(label,log.substring(0,m.start()));
            }
            stamp=m.group(1);
            start=m.end(1);
            // Legacy files omit years. Infer a rollover only on a date increase.
            String next=stamp.substring(0,5);
            if(next.compareTo(day)>0)years++;
            day=next;
            key=stamp.length()==14?stamp:stamp+":00";
        }
        if(stamp==null)unknown(label,log);
        else entries.add(new Entry(years,key,stamp+"  ·  "+label+log.substring(start)));
    }
    private void unknown(String label,String raw){
        if(!raw.trim().isEmpty())entries.add(new Entry(Integer.MAX_VALUE,"",label+"\n"+raw));
    }
    String text(){
        // Stable for equal timestamps, including multiple events within one second.
        Collections.sort(entries,(a,b)->a.yearsBack!=b.yearsBack
                ?Integer.compare(a.yearsBack,b.yearsBack):b.key.compareTo(a.key));
        StringBuilder out=new StringBuilder();
        for(Entry e:entries){
            if(out.length()>0)out.append("\n\n");
            out.append(e.body);
            while(out.length()>0 && (out.charAt(out.length()-1)=='\n'||out.charAt(out.length()-1)=='\r'))
                out.setLength(out.length()-1);
        }
        return out.toString();
    }
}
