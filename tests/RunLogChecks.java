package local.delta.collector;

import android.content.SharedPreferences;
import java.lang.reflect.Proxy;
import java.util.HashMap;
import java.util.Map;

/** Offline checks. The Android SDK jar is needed only for interface definitions. */
public final class RunLogChecks {
    private static final String HINT="小米／Redmi 用户请在『开发者选项』中开启『USB 调试（安全设置）』，若仍无效请重启手机后再试。";
    private static SharedPreferences storage(){
        Map<String,Object> data=new HashMap<>();
        return (SharedPreferences)Proxy.newProxyInstance(RunLogChecks.class.getClassLoader(),
                new Class<?>[]{SharedPreferences.class,SharedPreferences.Editor.class},(proxy,m,args)->{
                    switch(m.getName()){
                        case "getString":return data.getOrDefault(args[0],args[1]);
                        case "edit":return proxy;
                        case "putString":data.put((String)args[0],args[1]);return proxy;
                        case "remove":data.remove(args[0]);return proxy;
                        case "apply":return null;
                        default:throw new AssertionError(m);
                    }
                });
    }
    public static void main(String[] args){
        String[] positive={
            "已暂停：java.lang.IllegalStateException: Exception occurred while executing 'tap':\n"
                +"java.lang.SecurityException: Injecting input events requires the caller to have the INJECT_EVENTS permission.\n\tat android.Test.tap()",
            "已暂停：工作台：INJECT_EVENTS SecurityException",
            "已暂停：Permission Denial: requires android.permission.INJECT_EVENTS",
            "已暂停: INJECT_EVENTS permission denied",
            "已暂停：Injecting to another application requires INJECT_EVENTS permission"
        };
        for(String error:positive){
            SharedPreferences p=storage();
            RunLog log=new RunLog(p);
            log.add("t",error);
            String first="t\n"+error+"\n"+HINT+"\n\n";
            if(!first.equals(log.text()))throw new AssertionError(log.text());
            log.save();
            log=new RunLog(p);
            log.add("t",error);
            if(!("t\n"+error+"\n\n"+first).equals(log.text()))throw new AssertionError("duplicate");
            log.reset();
            log.add("t",error);
            if(!first.equals(log.text()))throw new AssertionError("reset");
        }
        String[] negative={
            "已暂停：java.lang.SecurityException: Permission Denial: CAPTURE_VIDEO_OUTPUT",
            "已暂停：等待大厅超时","已暂停：INJECT_EVENTS 查询超时",
            "已暂停：原生屏已变化或画面过期，已停止操作",
            "已暂停：SecurityException: OTHER\nINJECT_EVENTS 查询成功",
            "已暂停：SecurityException: INJECT_EVENTS_EXTRA",
            "INJECT_EVENTS SecurityException","已暂停：INJECT_EVENTS 已授权"
        };
        for(String line:negative){
            RunLog log=new RunLog(storage());
            log.add("t",line);
            if(!("t\n"+line+"\n\n").equals(log.text()))throw new AssertionError(line);
        }
        System.out.println("PASS "+positive.length+" denials with original error, save/reload, dedup and reset; "+negative.length+" negative cases");
    }
}
