package local.delta.collector;

import java.util.*;
import java.util.regex.*;

/** Legacy entries refer to the current profile. A clone also pins its Android serial. */
final class AppProfile {
    static String base(String entry){
        int i=entry.indexOf('|');
        return i<0?entry:entry.substring(0,i);
    }
    static String suffix(String entry){return entry.substring(base(entry).length());}
    static String user(String suffix){return suffix.substring(1,suffix.indexOf(':'));}
    private static final Pattern HEADER=Pattern.compile("^\\s*UserInfo\\{(\\d+):.*\\}\\s+serialNo=(\\d+)\\b(.*)");
    private static final Pattern PARENT=Pattern.compile("\\bparentId=(\\d+)\\b");
    static Set<String> clones(String dump,String current){
        Set<String> out=new LinkedHashSet<>();
        String candidate=null;
        for(String line:dump.split("\\n")){
            Matcher h=HEADER.matcher(line);
            if(line.trim().startsWith("UserInfo{")){
                candidate=null;
                if(!h.matches())continue;
                Matcher p=PARENT.matcher(h.group(3));
                if(p.find() && current.equals(p.group(1)) && !h.group(1).equals(current)
                        && !"0".equals(h.group(1)) && !h.group(3).contains("partial=true"))
                    candidate="|"+h.group(1)+":"+h.group(2);
            }else if(line.trim().startsWith("Type:")){
                if(candidate!=null && line.trim().matches("Type:\\s*android\\.os\\.usertype\\.profile\\.CLONE"))
                    out.add(candidate);
                candidate=null;
            }
        }
        return out;
    }
    static boolean window(String line,String user,String pkg){
        return Pattern.compile("(?:^|[\\s{])u"+Pattern.quote(user)+"\\s+"+Pattern.quote(pkg)+"/").matcher(line).find();
    }
}
