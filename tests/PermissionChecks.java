package local.delta.collector;

import java.util.*;
import static local.delta.collector.HelperSetup.*;

public final class PermissionChecks {
    private static int tests;
    static void check(boolean v){if(!v)throw new AssertionError("case "+tests);tests++;}
    public static void main(String[] args){
        check(state("10008","MIUIOP(10008): allow; rejectTime=earlier")==1);
        check(state("10021","MIUIOP(10021): ignore; time=earlier")==0);
        check(state("10008","MIUIOP(10021): allow")==-1);
        check(state("10008","Error: Unknown operation string")==-1);
        check(state("10008","MIUIOP(10008): allow\nMIUIOP(10008): deny")==-1);
        check(state("RUN_IN_BACKGROUND","No operations.\nDefault mode: allow")==1);
        check(state("RUN_ANY_IN_BACKGROUND","RUN_ANY_IN_BACKGROUND: foreground")==-1);
        check(state("10008",null)==-1);
        List<String> writes=new ArrayList<>();
        Read read=a->{
            String key=a[6];check(a[2].equals("get") && a[4].equals("10") && a[5].equals("local.delta.collector"));
            return (key.startsWith("1")?"MIUIOP("+key+")":key)+": "+(writes.contains(key)?"allow":"ignore");
        };
        Command write=a->{
            check(a.length==8 && a[2].equals("set") && a[4].equals("10") && a[5].equals("local.delta.collector") && a[7].equals("allow"));
            return writes.add(a[6]);
        };
        int all=BACKGROUND|VENDOR;
        check(background(10,true,READ_ONLY|all,read,write)==(all<<8) && writes.isEmpty());
        check(background(-1,true,all,read,write)==0);
        check(background(10,false,all,read,write)==(BACKGROUND|(BACKGROUND<<8)));
        check(writes.equals(Arrays.asList("RUN_IN_BACKGROUND","RUN_ANY_IN_BACKGROUND")));
        check(background(10,true,all,read,write)==(all|(all<<8)));
        check(writes.size()==4);
        check(background(10,true,all,read,write)==(all|(all<<8)) && writes.size()==4);
        check(background(10,true,AUTO,a->"MIUIOP(10008): ignore",a->true)==(AUTO<<8));
        check(background(10,true,AUTO,a->null,a->{throw new AssertionError();})==0);
        for(String brand:"Xiaomi Redmi POCO Huawei HONOR OPPO oneplus realme Vivo iQOO samsung meizu ZTE nubia REDMAGIC".split(" ")){
            check(AutoStartTargets.forBrand("unknown",brand).length>0);
            check(AutoStartTargets.xiaomi("unknown",brand)==Arrays.asList("Xiaomi","Redmi","POCO").contains(brand));
        }
        check(AutoStartTargets.forBrand("google","Pixel").length==0);
        System.out.println(tests+" permission checks passed");
    }
}
