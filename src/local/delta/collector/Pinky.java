// Java adaptation of DIYgod/pinky, internal/driver/android/clones.go (Apache-2.0).
// Changes: scoped Android service integration and component@user storage.
package local.delta.collector;

import java.util.*;
import java.util.regex.*;

final class Pinky {
    private static final Pattern SHORT=Pattern.compile("UserInfo\\{(\\d+):(.*):([a-fA-F0-9]+)\\}(.*)");
    private static final Pattern LONG=Pattern.compile("\\bid=(\\d+), name=(.*), type=([\\w.]+), flags=([\\w|]*)(.*)");
    private static final Pattern OWNER=Pattern.compile("Profile Owner \\(User (\\d+)\\)");
    private static final Pattern APP=Pattern.compile("([A-Za-z][\\w]*(?:\\.[A-Za-z0-9_]+)+)/([\\w.$]+)");
    private static final class User {
        String name="",type="";
        long flags;
        boolean running;
        boolean cloneSpace(int id){
            if(id<=0 || !running || (flags & 0xc4)!=0)return false;
            switch(type){
                case "profile.CLONE":return true;
                case "profile.PRIVATE":case "full.GUEST":case "full.DEMO":case "full.RESTRICTED":return false;
                case "profile.MANAGED":return id==999 || id==128 || name.equals("DUAL_APP");
                default:return true;
            }
        }
    }
    static Set<Integer> users(String list,String policy){
        Map<Integer,User> byId=new TreeMap<>();
        for(String line:list.split("\\r?\\n")){
            Matcher m=SHORT.matcher(line),v=LONG.matcher(line);
            try{
                if(m.find()){
                    long flags=Long.parseUnsignedLong(m.group(3),16);
                    User u=byId.computeIfAbsent(Integer.parseInt(m.group(1)),key->new User());
                    u.name=m.group(2);u.flags|=flags;u.running|=m.group(4).contains("running");
                }else if(v.find()){
                    User u=byId.computeIfAbsent(Integer.parseInt(v.group(1)),key->new User());
                    if(u.name.isEmpty())u.name=v.group(2);
                    u.type=v.group(3).replace("android.os.usertype.","");
                    for(String flag:v.group(4).split("\\|")){
                        if(flag.equals("GUEST"))u.flags|=4;
                        if(flag.equals("DISABLED"))u.flags|=64;
                        if(flag.equals("QUIET_MODE"))u.flags|=128;
                    }
                    u.running|=v.group(5).contains("(running)");
                }
            }catch(NumberFormatException ignored){}
        }
        byId.entrySet().removeIf(e->!e.getValue().cloneSpace(e.getKey()));
        Matcher m=OWNER.matcher(policy);
        while(m.find())byId.remove(Integer.valueOf(m.group(1)));
        return byId.keySet();
    }
    static void launchers(Map<String,List<String>> result,int user,String output){
        Set<String> seen=new HashSet<>();
        for(String line:output.split("\\r?\\n")){
            Matcher m=APP.matcher(line.trim());
            if(!m.matches() || !seen.add(m.group(1)))continue;
            String pkg=m.group(1),activity=m.group(2);
            if(activity.startsWith("."))activity=pkg+activity;
            result.computeIfAbsent(pkg,key->new ArrayList<>()).add(pkg+"/"+activity+"@"+user);
        }
    }
    static String component(String entry){
        int at=entry.lastIndexOf('@');
        return at<0?entry:entry.substring(0,at);
    }
    static String user(String entry){
        int at=entry.lastIndexOf('@');
        return at<0?"":entry.substring(at+1);
    }
    static String gameLabel(CharSequence value){
        return GameChoice.match(value);
    }
    // A single primary and a single clone can be distinguished even when reversed.
    static int option(List<String> marks,boolean clone){
        if(marks.size()!=2)return -1;
        int main=-1,copy=-1;
        for(int i=0;i<2;i++){
            String m=marks.get(i);
            if(m.matches("原应用|原版|主应用|本体|1|I|一"))main=i;
            else if(!m.isEmpty())copy=i;
        }
        if(main<0)main=copy<0?0:1-copy;
        return clone?1-main:main;
    }
    static String[] start(String user,String display,String component){
        return new String[]{"/system/bin/am","start","--user",user,"--display",display,
            "-a","android.intent.action.MAIN","-c","android.intent.category.LAUNCHER","-f","0x10200000","-n",component};
    }
}
