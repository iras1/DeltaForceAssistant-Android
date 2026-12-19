package local.delta.collector;
import java.util.*;
final class PinkyChecks {
    static int n;
    static void check(boolean ok){if(!ok)throw new AssertionError("case "+n);n++;}
    public static void main(String[] args){
        String x="UserInfo{999:XSpace:801010} running\n";
        String h="UserInfo{128:Twin:4000410} running\nid=128, name=Twin, type=full.SECONDARY, flags=INITIALIZED (running)\n";
        String a="id=10, name=test, type=android.os.usertype.profile.CLONE, flags=PROFILE (running)\n";
        String z="UserInfo{95:DUAL_APP:10} running\n";
        check(Pinky.users(x+h+a+z,"").toString().equals("[10, 95, 128, 999]"));
        check(Pinky.users(x+h,"Profile Owner (User 999):").toString().equals("[128]"));
        for(String no:new String[]{"UserInfo{999:test:10}","UserInfo{128:test:4} running","UserInfo{999:test:80} running",
               "UserInfo{999:test:40} running","UserInfo{0:DUAL_APP:10} running","UserInfo{95:Private:10}",
               "id=128, name=t, type=profile.PRIVATE, flags=PROFILE (running)",a.replace("PROFILE","QUIET_MODE")})
            check(Pinky.users(no,"").isEmpty());
        Map<String,List<String>> list=new HashMap<>();
        Pinky.launchers(list,128,"com.example.game/.Splash\ncom.example.game/.Other\ninvalid");
        Pinky.launchers(list,999,"com.example.game/com.example.Launch");
        List<String> entries=list.get("com.example.game");
        check(entries.size()==2);
        check(entries.get(0).equals("com.example.game/com.example.game.Splash@128"));
        check(Pinky.user(entries.get(1)).equals("999"));
        check(Pinky.user("com.example.game/.Splash").isEmpty());
        for(String d:new String[]{"0","12"}){
            String e=entries.get(1);
            String cmd=String.join(" ",Pinky.start(Pinky.user(e),d,Pinky.component(e)));
            check(cmd.contains("--user 999 --display "+d+" ") && cmd.endsWith("-f 0x10200000 -n com.example.game/com.example.Launch"));
        }
        check(Pinky.users("UserInfo{152:OEM:10} running","").contains(152));
        check(Pinky.users("UserInfo{152:OEM:10} running","Profile Owner (User 152)").isEmpty());
        System.out.println(n+" Pinky checks passed");
    }
}
