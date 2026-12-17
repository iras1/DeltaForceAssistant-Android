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
    public static void main(String[] args)throws Exception{
        filter();
        File root=Files.createTempDirectory("debug-session").toFile();
        try{storage(root);}finally{Files.delete(root.toPath());}
        System.out.println("PASS "+n+" debug session checks: privacy, process scope, time boundary, rotation, atomic recovery, isolation");
    }
}
