package local.delta.collector;
import java.util.*;
final class ChoiceGuardChecks {
    public static void main(String[] args){
        String sig=Integer.toHexString(ChoiceGuard.hash(Arrays.asList("a","b")));
        String reverse=Integer.toHexString(ChoiceGuard.hash(Arrays.asList("b","a")));
        if(ChoiceGuard.retain(2,sig,2,sig,2)!=2 || ChoiceGuard.retain(2,reverse,2,sig,2)!=0
                || ChoiceGuard.retain(3,sig,2,sig,2)!=0 || ChoiceGuard.retain(2,sig,2,sig,3)!=0
                || ChoiceGuard.retain(2,sig,2,sig,0)!=0 || ChoiceGuard.hash(Arrays.asList("a","a"))!=0
                || ChoiceGuard.retain(2,"0",2,"0",1)!=0)throw new AssertionError();
        Object old=new Object(),restart=new Object();
        if(!ServiceGuard.current(old,old,true) || ServiceGuard.current(old,old,false)
                || ServiceGuard.current(old,restart,true) || ServiceGuard.current(null,null,true))
            throw new AssertionError("service restart");
        Object preview=new Object();
        if(!ServiceGuard.current(preview,preview,true) || ServiceGuard.current(preview,restart,true)
                || ServiceGuard.current(null,restart,true))throw new AssertionError("preview reconnect");
        System.out.println("7 service and preview lifecycle checks passed");
        System.out.println("7 selection guard checks passed");
    }
}
