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
    public static void main(String[] args) throws Exception {
        RunLog.Warnings sample=new RunLog.Warnings();
        for(String message:new String[]{"已进入制造总览","整理失败，打开整理面板超时 privateXYZ",
                "读取余额路径超时，保留原记录","仓库返回大厅超时 · 目标未识别或手势未发出","任务已完成"}){
            sample.add("12-25 23:01:53",message,DebugStore.safeRun(message).trim());
        }
        java.io.File dir=java.nio.file.Files.createTempDirectory("yellow-check-").toFile();
        SessionFiles files=new SessionFiles(dir,"bb3456789012345678901234567890ab");
        try{
            files.seal("test",sample.report(),sample.steps(),"-",null);
            try(java.util.zip.ZipFile zip=new java.util.zip.ZipFile(files.ready)){
                String report=new String(zip.getInputStream(zip.getEntry("feedback.txt")).readAllBytes(),java.nio.charset.StandardCharsets.UTF_8);
                String steps=new String(zip.getInputStream(zip.getEntry("steps.log")).readAllBytes(),java.nio.charset.StandardCharsets.UTF_8);
                if(!report.contains("黄色警告 3 条") || !report.contains("打开整理面板超时")
                        || !report.contains("目标未识别或手势未发出") || !steps.contains("任务已完成")
                        || !steps.contains("已进入") || (report+steps).contains("privateXYZ"))
                    throw new AssertionError("warning ZIP or redaction");
            }
        }finally{files.discard(false);dir.delete();}
        System.out.println("PASS yellow warnings ZIP readback, before/after, warehouse messages and redaction");
        RunLog.Warnings capture=new RunLog.Warnings();
        if(capture.add("t","已暂停：整理失败","已暂停") || capture.any())throw new AssertionError("red");
        if(capture.add("t","已进入制造总览","已进入制造总览"))throw new AssertionError("normal");
        if(!capture.add("t","普通行\n整理失败，打开整理面板超时 private","整理失败，打开整理面板超时")
                || !capture.any() || capture.report().contains("private"))throw new AssertionError("yellow");
        capture.add("t","已完成","已完成");
        if(!capture.report().contains("打开整理面板超时") || !capture.steps().contains("已完成"))throw new AssertionError("saved");
        for(int i=0;i<1300;i++)capture.add("t","点击 · 未发送","点击 · 未发送");
        if(!capture.report().contains("1301 条") || capture.steps().length()>12000)throw new AssertionError("cap");
        System.out.println("PASS yellow capture, red precedence, multiline, filtered context, successful finish and bounded retention");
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
