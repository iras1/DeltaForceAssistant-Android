package local.delta.collector;
import java.util.*;
public final class AppProfileChecks {
    static int n;
    static void test(boolean value){ if(!value)throw new AssertionError(n);n++; }
    static String row(int user,int serial,int parent,String type){
        return "  UserInfo{"+user+":profile:801010} serialNo="+serial+" isPrimary=false parentId="+parent+"\n    Type: android.os.usertype.profile."+type+"\n";
    }
    public static void main(String[] args){
        String dump=row(999,10,0,"CLONE")+row(21,24,0,"CLONE")+row(15,18,0,"MANAGED")
                +row(25,31,10,"CLONE")+row(13,9,0,"PRIVATE");
        Set<String> result=AppProfile.clones(dump,"0");
        test(result.size()==2);
        test(result.contains("|999:10") && result.contains("|21:24"));
        test(!AppProfile.clones(row(999,11,0,"CLONE"),"0").contains("|999:10"));
        test(AppProfile.clones(row(999,10,0,"MANAGED"),"0").isEmpty());
        test(AppProfile.clones("unknown","0").isEmpty());
        test(AppProfile.clones(dump,"10").equals(Collections.singleton("|25:31")));
        String component="com.example.game/com.example.game.Main";
        test(AppProfile.suffix(component).isEmpty());
        test(AppProfile.base(component+"|21:24").equals(component));
        test(AppProfile.user(AppProfile.suffix(component+"|21:24")).equals("21"));
        String line="Window{cef01 u999 "+component+"}";
        test(AppProfile.window(line,"999","com.example.game"));
        test(!AppProfile.window(line,"0","com.example.game"));
        test(!AppProfile.window(line,"999","com.example"));
        System.out.println(n+" profile checks passed");
    }
}
