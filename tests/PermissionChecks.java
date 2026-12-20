package local.delta.collector;

import java.util.*;
import static local.delta.collector.HelperSetup.*;

public final class PermissionChecks {
    private static int tests;
    static void check(boolean v){if(!v)throw new AssertionError("case "+tests);tests++;}
    public static void main(String[] args){
        check("已自动获取".equals(PermissionOptions.autoAction(true,true,true)));
        check("已授权".equals(PermissionOptions.autoAction(true,true,false)));
        check("授权".equals(PermissionOptions.autoAction(true,false,true)));
        check("去设置".equals(PermissionOptions.autoAction(false,true,true)));
        check("去设置".equals(PermissionOptions.autoAction(false,false,false)));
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
        check(background(10,true,READ_ONLY|all,read,write,null)==(all<<8) && writes.isEmpty());
        check(background(-1,true,all,read,write,null)==0);
        check(background(10,false,all,read,write,null)==(BACKGROUND|(BACKGROUND<<8)));
        check(writes.equals(Arrays.asList("RUN_IN_BACKGROUND","RUN_ANY_IN_BACKGROUND")));
        check(background(10,true,all,read,write,null)==(all|(all<<8)));
        check(writes.size()==4);
        check(writes.get(2).equals("10021") && writes.get(3).equals("10008"));
        check(background(10,true,all,read,write,null)==(all|(all<<8)) && writes.size()==4);
        check(background(10,true,AUTO,a->"MIUIOP(10008): ignore",a->true,null)==(AUTO<<8));
        writes.clear();
        check(background(10,true,AUTO,a->null,write,null)==0 && writes.size()==1);
        check(background(10,true,READ_ONLY|VENDOR,a->null,write,null)==0 && writes.size()==1);
        check(background(10,true,BACKGROUND,a->null,write,null)==0 && writes.size()==1);
        class Fake implements VendorOps {
            int start=3,popup=1,count;
            public int check(int code)throws Exception {
                if(start==3 && code==10008)throw new Exception("first read unavailable");
                return code==10008?start:popup;
            }
            public void allow(int code){
                count++;
                if(code==10008)start=0;
                else if(code==10021)popup=0;
                else throw new AssertionError();
            }
        }
        Fake ops=new Fake();
        Fake coupled=new Fake(){
            public void allow(int code){
                super.allow(code);
                if(code==10021)start=1;
            }
        };
        check(background(10,true,VENDOR,a->{throw new AssertionError();},write,coupled)==(VENDOR|(VENDOR<<8)) && coupled.start==0);
        Read never=a->{throw new AssertionError();};
        check(background(10,false,VENDOR,never,write,ops)==0 && ops.count==0);
        check(background(10,true,VENDOR,never,write,ops)==(VENDOR|(VENDOR<<8)) && ops.count==2);
        check(background(10,true,VENDOR,never,write,ops)==(VENDOR|(VENDOR<<8)) && ops.count==2);
        ops.start=1;
        check(background(10,true,READ_ONLY|VENDOR,never,write,ops)==(POPUP|(VENDOR<<8)) && ops.count==2);
        VendorOps failed=new Fake(){public void allow(int code){}};
        writes.clear();
        check(background(10,true,VENDOR,read,write,failed)==(VENDOR|(VENDOR<<8)) && writes.size()==2);
        Fake rollback=new Fake(){
            long requested;
            public void allow(int code){requested=System.nanoTime();}
            public int check(int code){
                return requested!=0 && System.nanoTime()-requested<100000000L?0:1;
            }
        };
        writes.clear();
        check(background(10,true,AUTO,read,write,rollback)==(AUTO|(AUTO<<8)) && writes.size()==1);
        check(background(10,true,AUTO|READ_ONLY,read,write,rollback)==(AUTO<<8) && writes.size()==1);
        check(AutoStartTargets.popupSettings("BBK","iQOO") && AutoStartTargets.popupSettings("OPPO","OnePlus"));
        check(!AutoStartTargets.popupSettings("google","Pixel"));
        for(String brand:"Xiaomi Redmi POCO Huawei HONOR OPPO oneplus realme Vivo iQOO samsung meizu ZTE nubia REDMAGIC".split(" ")){
            check(AutoStartTargets.forBrand("unknown",brand).length>0);
            check(AutoStartTargets.xiaomi("unknown",brand)==Arrays.asList("Xiaomi","Redmi","POCO").contains(brand));
        }
        check(AutoStartTargets.forBrand("google","Pixel").length==0);
        System.out.println(tests+" permission checks passed");
    }
}
