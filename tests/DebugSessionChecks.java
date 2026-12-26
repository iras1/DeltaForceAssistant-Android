package local.delta.collector;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.Arrays;
import java.util.zip.*;

/** Host-only checks. No device recordings or private data are needed. */
public final class DebugSessionChecks {
    private static int n;
    private static void check(boolean pass,String name){
        if(!pass)throw new AssertionError(name);
        n++;
    }
    private static final long START=1780000000123L;
    private static String log(String tag,String message){
        return LogFilter.parse("1780000000.123  455  456 W "+tag+": "+message,455,START);
    }
    private static String text(ZipFile file,String name)throws Exception{
        ZipEntry e=file.getEntry(name);
        check(e!=null,"missing "+name);
        try(InputStream stream=file.getInputStream(e);ByteArrayOutputStream out=new ByteArrayOutputStream()){
            byte[] b=new byte[1024];
            for(int k;(k=stream.read(b))!=-1;)out.write(b,0,k);
            return new String(out.toByteArray(),StandardCharsets.UTF_8);
        }
    }
    private static void filter(){
        String record="1780000000.123  455  456 I DeltaDiag: application.attach";
        check(LogFilter.parse(record,455,START).endsWith("application.attach"),"at start");
        check(LogFilter.parse(record,455,START+1)==null,"before start");
        check(LogFilter.parse(record,45,START)==null,"different process");
        check(LogFilter.parse("garbage",455,START)==null,"unstructured");
        check(LogFilter.parse("    at example.xyz",455,START)==null,"unscoped continuation");
        check(LogFilter.parse(record+"\nforged record",455,0)==null,"multiline");
        check(log("DeltaDiag","binder code=17 ok=true ms=40").endsWith("ms=40"),"binder status");
        check(log("AndroidRuntime","  at local.delta.collector.Main.open(Main.java:77)").endsWith("(Main.java:77)"),"stack location");
        check(log("AndroidRuntime","java.lang.IllegalStateException: private").endsWith("IllegalStateException"),"throwable");
        check(log("HWUI","timeout after 54.1ms in /data/private").endsWith("timeout 54.1ms"),"duration");
        String cause="已暂停：防具台：原生屏不可用，已停止。请保持游戏独占前台、横屏亮屏并解锁";
        check(DebugStore.safeRun(cause).trim().equals(cause),"verbatim app reason");
        check(log("DeltaTask",cause).endsWith(cause),"logcat reason");
        String privateText="secret-user-id=12993993889 https://example.invalid/hook?secret=ABCDEF /data/user/0/path 用户昵称 验证码";
        for(String tag:new String[]{"secret-tag","DeltaTask","ActivityThread","GameFrames","DeltaDiag","Choreographer"}){
            String safe=log(tag,"timeout "+privateText);
            for(String word:new String[]{"12993993889","secret","example.invalid","ABCDEF","/data/","用户昵称","验证码"})
                check(!safe.contains(word),"private "+tag+" "+word);
        }
        check(log("GameFrames","Could not acquire game frame").contains("acquire game frame"),"game capture");
        check(log("DeltaTask","用户手机 16688887777").endsWith("[内容已隐藏]"),"user data");
        check(log("Choreographer","Skipped 120 frames! secret").endsWith("Skipped 120 frames"),"dropped frames");
    }
    private static void storage(File dir)throws Exception{
        SessionFiles.Journal journal=new SessionFiles.Journal(dir,"roll",52);
        try{
            journal.add("boot");
            for(int i=0;i<100;i++)journal.add("row "+i+" 事件");
            String result=new String(journal.snapshot(),StandardCharsets.UTF_8);
            check(result.startsWith("boot\n") && result.endsWith("row 99 事件\n"),"head & tail");
            check(result.contains("达到容量上限") && !result.contains("row 51 "),"gap marker");
            check(!result.contains("\ufffd"),"UTF-8 intact");
            check(journal.lines()==101,"journal count");
        }finally{journal.clear();}
        try{new SessionFiles(dir,"../other");throw new AssertionError("bad path");}catch(IOException expected){n++;}
        SessionFiles old=new SessionFiles(dir,"123456789012345678901234567890ab");
        SessionFiles run=new SessionFiles(dir,"bb3456789012345678901234567890ab");
        try{
            old.seal("device","old-report","","-",null);
            byte[] original=Files.readAllBytes(old.ready.toPath());
            old.discard(true);
            run.events.add("boot");
            run.events.add("1 task=aaa current");
            run.events.add("2 task=bbb irrelevant");
            run.app.add("app-lines");
            run.service.add("service-lines");
            SessionFiles recovered=new SessionFiles(dir,run.id);
            try{
                recovered.seal("","","","-",z->{throw new IOException("no space");});
                throw new AssertionError("interrupted ZIP");
            }catch(IOException expected){n++;}
            check(!run.ready.exists() && !new File(run.ready.getParentFile(),"report.part").exists(),"no partial report");
            check(Arrays.equals(original,Files.readAllBytes(old.ready.toPath())),"older report preserved");
            recovered.seal("device","new","steps","aaa",z->SessionFiles.text(z,"frames/index.txt","no screen"));
            try(ZipFile zip=new ZipFile(run.ready)){
                check(text(zip,"feedback.txt").equals("new"),"session isolation");
                check(text(zip,"diagnostic.log").equals("boot\n1 task=aaa current\n2 task=bbb irrelevant\n"),"recover prior events");
                check(text(zip,"failure.log").equals("1 task=aaa current\n"),"task isolation");
                check(text(zip,"app-logcat.log").equals("app-lines\n"),"app channel");
                check(text(zip,"privileged-logcat.log").equals("service-lines\n"),"service channel");
                check(text(zip,"frames/index.txt").equals("no screen") && zip.getEntry("screen.png")==null,"no fabricated screenshots");
            }
            check(!Arrays.equals(original,Files.readAllBytes(run.ready.toPath())),"independent ZIP");
        }finally{run.discard(false);old.discard(false);}
    }
    private static SessionFiles.Extras pictures(String label){
        return zip->{
            zip.putNextEntry(new ZipEntry("screen.png"));zip.write(new byte[40000]);zip.closeEntry();
            SessionFiles.text(zip,"frames/index.txt",label);
        };
    }
    private static String kept(SessionFiles run)throws Exception{
        run.seal("device","reason","steps","-",run::pictures);
        try(ZipFile zip=new ZipFile(run.ready)){
            check(zip.getEntry("screen.png")==null || zip.getEntry("screen.png").getSize()==40000,"whole picture");
            return text(zip,"frames/index.txt");
        }
    }
    /** The switch stays on for many rounds and across restarts. */
    private static void longRecording(File dir)throws Exception{
        String id="cc3456789012345678901234567890ab";
        SessionFiles run=new SessionFiles(dir,id);
        try{
            check(kept(run).startsWith("没有可用的游戏识别帧"),"no picture yet");
            run.events.add("first start");
            run.keep(0,pictures("round 1"));
            run.keep(0,pictures("round 2"));
            check(kept(run).equals("round 2"),"latest clean round");
            run.keep(1,pictures("warning"));
            run.keep(0,pictures("round 4"));
            check(kept(run).equals("warning"),"warning stays");
            run.keep(2,pictures("error"));
            // The app was closed by the system and started again.
            run=new SessionFiles(dir,id);
            run.events.add("second start");
            run.keep(0,pictures("round 6"));
            run.keep(1,pictures("later warning"));
            check(kept(run).equals("error"),"error survives a restart");
            try{run.keep(2,z->{throw new IOException("no space");});throw new AssertionError("full disk");}
            catch(IOException expected){n++;}
            check(kept(run).equals("error"),"previous pictures survive a failed write");
            run.keep(2,pictures("latest error"));
            check(kept(run).equals("latest error"),"latest error");
            try(ZipFile zip=new ZipFile(run.ready)){
                check(text(zip,"diagnostic.log").equals("first start\nsecond start\n"),"one log across restarts");
            }
        }finally{run.discard(false);}
        check(!new File(dir,"feedback-"+id).exists(),"nothing left behind");
    }
    private static void messages(){
        for(String own:new String[]{"整理失败，打开整理面板超时","仓库返回大厅超时 · 目标未识别或手势未发出","未进入制造站",
                "未恢复制造总览","本轮异常 · 仓库返回大厅超时 · 目标未识别或手势未发出 · 12-25 23:33:30 重试","已安排精确闹钟 · 下次上线时间 12-25 23:33:30",
                "前往仓库整理物品","制造中断","工作台 · Lv.3 · 制造中","打开整理面板 · 未取得操作位置，未发送"})
            check(DebugStore.safeRun(own).trim().replace(" ","").equals(own.replace(" ","")),"kept whole: "+own+" => "+DebugStore.safeRun(own).trim());
        check(DebugStore.safeRun("未返回 abc").trim().equals("未返回"),"negation stays");
        check(!DebugStore.safeRun("工作台 · 某个物品名 · 空闲").contains("某个物品名"),"unknown name hidden");
        DebugStore.items(Arrays.asList("某个物品名"));
        check(DebugStore.safeRun("工作台 · 某个物品名 · 空闲").trim().equals("工作台 · 某个物品名 · 空闲"),"game item kept");
        check(DebugStore.safeRun("昵称abc · 13812345678").trim().equals("[内容已隐藏]"),"account text hidden");
    }
    private static void work(){
        WorkStats w=new WorkStats();
        check(w.report().contains("还没有识别过"),"nothing yet");
        check(w.picture(false,100,1000,20,30) && w.rate<0,"first");w.looked(800);w.sent(900);
        check(!w.picture(false,100,1000,3000,5),"same picture");
        check(w.picture(false,130,2000,10,30) && w.rate==30,"rate");w.looked(5200);
        w.missed("maa.skip frame=130 整理 · 打开整理面板 frame expired before location");
        check(w.picture(false,132,6000,3900,30) && w.rate==0.5,"slow delivery");w.looked(700);w.missed("changed");
        w.none(false);
        check(w.picture(false,5,9000,10,30) && w.rate<0,"game restarted");
        String virtual=w.report();
        for(String part:new String[]{"虚拟屏：看了 4 张","最旧 3.9 秒","最慢每秒 0.5 张","没有新画面 1 次，等不到画面 1 次","最慢 5.2 秒","4.5 秒 的有 1 次",
                "点击发出 1 次","没发出 2 次","画面过期=1","画面变了=1"})check(virtual.contains(part),part+" in "+virtual);
        w.picture(true,1,20000,300,280);w.sent(1500);
        check(w.report().contains("原生屏：看了 1 张") && w.report().startsWith(virtual),"screens apart");
    }
    private static void timeline(File dir)throws Exception{
        SessionFiles run=new SessionFiles(dir,"dd3456789012345678901234567890ab");
        try{
            byte[] picture=new byte[100*1024];
            for(int i=0;i<20;i++)run.shot(String.format("1225-2301%02d-000-f%d",i,i),picture);
            run.pinShots();
            for(int i=0;i<200;i++)run.shot(String.format("1226-%06d-000-f%d",i,i),picture);
            run=new SessionFiles(dir,run.id);
            run.seal("device","reason","steps","-",run::pictures);
            try(ZipFile zip=new ZipFile(run.ready)){
                check(zip.getEntry("timeline/1225-230119-000-f19.jpg")!=null && zip.getEntry("timeline/1225-230108-000-f8.jpg")!=null,"before the warning");
                check(zip.getEntry("timeline/1225-230107-000-f7.jpg")==null,"older ones age out");
                check(zip.getEntry("timeline/1226-000199-000-f199.jpg")!=null && zip.getEntry("timeline/1226-000100-000-f100.jpg")==null,"newest stay");
                check(zip.stream().filter(e->e.getName().startsWith("timeline/")).mapToLong(ZipEntry::getSize).sum()<=SessionFiles.RECENT+SessionFiles.PINNED,"bounded");
            }
        }finally{run.discard(false);}
        check(!new File(dir,"feedback-"+run.id).exists(),"timeline removed");
    }
    public static void main(String[] args)throws Exception{
        filter();messages();work();
        File root=Files.createTempDirectory("debug-session").toFile();
        try{storage(root);longRecording(root);timeline(root);}finally{Files.delete(root.toPath());}
        System.out.println("PASS "+n+" debug session checks: privacy, process scope, time boundary, rotation, atomic recovery, isolation");
    }
}
