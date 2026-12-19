package local.delta.collector;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;

public final class IncidentChecks {
    static int n;
    static void check(boolean ok){n++;if(!ok)throw new AssertionError(n);}
    static byte[] data(String s){return s.getBytes(StandardCharsets.UTF_8);}
    static void record(IncidentArchive a,String name,boolean png)throws Exception{
        IncidentPolicy.Kind kind=name.equals("A")?IncidentPolicy.Kind.STUCK:name.equals("B")?
                IncidentPolicy.Kind.STOP:IncidentPolicy.Kind.ERROR;
        String id=name.compareTo("C")<0?"ab1234cd":"e5000abc";
        IncidentArchive.Info info=new IncidentArchive.Info(id,kind,1700000000000L+name.charAt(0),png);
        a.save(out->{
            try(ZipOutputStream z=new ZipOutputStream(out)){
                z.setComment(info.key());
                IncidentArchive.add(z,"feedback.txt",data(name));
                IncidentArchive.add(z,"steps.log",data("当前步骤"));
                IncidentArchive.add(z,"failure.log",data("当时日志"));
                if(png)IncidentArchive.add(z,"screen.png",data(name+" snapshot"));
            }
        });
    }
    static Map<String,String> export(IncidentArchive a,boolean include)throws IOException{
        ByteArrayOutputStream dest=new ByteArrayOutputStream();
        a.bundle(dest,data("最新日志"),"设备",include?"ab1234cd":"-");
        Map<String,String> entries=new HashMap<>();
        try(ZipInputStream z=new ZipInputStream(new ByteArrayInputStream(dest.toByteArray()))){
            ZipEntry e;
            while((e=z.getNextEntry())!=null){
                ByteArrayOutputStream bytes=new ByteArrayOutputStream();
                byte[] b=new byte[512];
                for(int i;(i=z.read(b))!=-1;)bytes.write(b,0,i);
                check(entries.put(e.getName(),bytes.toString("UTF-8"))==null);
            }
        }
        return entries;
    }
    public static void main(String[] args)throws Exception{
        Path d=Files.createTempDirectory("incident-");
        IncidentArchive a=new IncidentArchive(d.toFile());
        try{
            check(export(a,true).size()==2 && !a.hasImage());
            record(a,"A",true);
            check(new IncidentArchive(d.toFile()).hasImage());
            Map<String,String> z=export(a,true);
            check(z.size()==7 && z.get("screen.png").equals("A snapshot"));
            check(z.get("index.txt").contains("本次任务 ab1234cd 画面卡住"));
            check(a.latestInfo().kind==IncidentPolicy.Kind.STUCK && a.latestInfo().belongsTo("ab1234cd"));
            check(z.get("diagnostic.log").equals("最新日志") && z.get("failure.log").equals("当时日志"));
            try{a.save(out->{out.write(1);throw new IOException();});throw new AssertionError();}
            catch(IOException expected){check(a.hasImage());}
            check(export(a,false).get("index.txt").contains("本次任务没有留档"));
            record(a,"B",false);
            check(!a.hasImage());
            z=export(a,true);
            check(z.size()==10 && !z.containsKey("screen.png") && z.get("feedback.txt").equals("B"));
            check(z.get("history/1/screen.png").equals("A snapshot"));
            check(z.get("index.txt").contains("手动停止") && z.get("index.txt").contains("无画面"));
            record(a,"C",true);
            z=export(a,true);
            check(z.get("screen.png").equals("C snapshot"));
            check(z.get("index.txt").contains("历史任务 e5000abc 任务异常"));
            check(z.get("index.txt").contains("本次任务 ab1234cd 手动停止"));
            record(a,"D",true);record(a,"E",true);
            z=export(new IncidentArchive(d.toFile()),false);
            check("E".equals(z.get("feedback.txt")) && "B".equals(z.get("history/3/feedback.txt")));
            check(!z.containsKey("history/4/feedback.txt") && !z.containsKey("history/3/screen.png"));
            Files.write(d.resolve("diagnostic-incident-0000000000000004.zip"),data("invalid"));
            z=export(a,true);
            check(z.get("index.txt").contains("损坏") && z.containsKey("history/2/feedback.txt"));
            a.clear();
            try{
                a.save(out->{
                    try(ZipOutputStream zip=new ZipOutputStream(out)){
                        IncidentArchive.add(zip,"feedback.txt",new byte[(int)IncidentArchive.MAX_EACH+1]);
                    }
                });
                throw new AssertionError("oversize");
            }catch(IOException expected){check(!a.exists());}
            for(int i=0;i<4;i++){
                byte[] noise=new byte[5*1024*1024];
                new Random(i).nextBytes(noise);
                a.save(out->{
                    try(ZipOutputStream zip=new ZipOutputStream(out)){
                        IncidentArchive.add(zip,"feedback.txt",data("legacy"));
                        IncidentArchive.add(zip,"screen.png",noise);
                    }
                });
            }
            try(java.util.stream.Stream<Path> files=Files.list(d)){
                check(files.mapToLong(p->p.toFile().length()).sum()<=IncidentArchive.MAX_BYTES);
            }
            check(a.latestInfo().kind==null && !a.latestInfo().belongsTo("-"));
            check(!Files.exists(d.resolve("diagnostic-incident-0000000000000001.zip")));
            a.clear();
            check(!a.exists() && export(a,true).size()==2);
            try(ZipOutputStream zold=new ZipOutputStream(Files.newOutputStream(d.resolve("diagnostic-incident.zip")))){
                IncidentArchive.add(zold,"feedback.txt",data("old"));
            }
            record(a,"B",false);
            z=export(a,true);
            check(z.get("history/1/feedback.txt").equals("old") && z.get("index.txt").contains("文件时间"));
            a.clear();
            String s=DebugStore.safeRun("用户手动领取\nUID123\nhttps://example.invalid/?access_token=secret\n密码=secret\n/data/user/0/private\n已识别大厅");
            check(!s.contains("secret") && !s.contains("private") && !s.contains("UID123") && s.contains("已识别大厅"));
            check(!DebugStore.safeRun("昵称 abc\n账号 abc\n验证码 abc\n手机号 abc\n12345678901").contains("abc"));
            check(!DebugStore.safeRun("未知 abc 123 4567 8910\n正在检查技术中心").contains("123"));
            check(DebugStore.safeRun("12-17 17:18:59\n用户手动停止").contains("12-17 17:18:59\n用户手动停止"));
            check(DebugStore.match("mode.title","烽火地").equals("miss"));
            check(DebugStore.match("mode.title","昵称abc 烽火地带").equals("烽火地带"));
            check(DebugStore.match("card.level","Lv.2").equals("level2"));
            check(DebugStore.match("card.timer","12:12:12").equals("clock"));
            check(DebugStore.match("card.product","nickname").equals("text"));
            check(DebugStore.match("recipe.row","secret").equals("text"));
            String subset=new String(DebugStore.taskOnly(data("time task=aaa old\n  old more\ntime task=bbb new\n  stack\ntime task=aaa delayed\n"),"bbb"),"UTF-8");
            check(subset.equals("time task=bbb new\n  stack\n"));
            check(DebugStore.taskOnly(data("time task=bbb new\n"),"-").length==0);
            StringBuilder logs=new StringBuilder();
            for(int i=0;i<80000;i++)logs.append("time task=bbb log ").append(i).append('\n');
            byte[] tail=DebugStore.taskOnly(data(logs.toString()),"bbb");
            check(tail.length<=1024*1024 && new String(tail,"UTF-8").endsWith("79999\n"));
            IncidentPolicy.Invitations prompts=new IncidentPolicy.Invitations();
            check(!prompts.failed("first"));
            check(!prompts.failed("first"));
            check(prompts.failed("second"));
            check(!prompts.failed("third"));
            prompts=new IncidentPolicy.Invitations();
            check(!prompts.failed("-"));
            check(prompts.failed("-"));
            check(!prompts.failed("-"));
            IncidentPolicy p=new IncidentPolicy();
            check(!p.sample(-1,true,0) && !p.sample(-1,true,10_000));
            check(!p.sample(1,true,10_000) && !p.sample(1,true,17_999));
            check(p.sample(1,true,18_000) && !p.sample(1,true,60_000));
            check(!p.sample(1,false,70_000) && !p.sample(1,true,71_000));
            check(!p.sample(1,true,99_999) && p.sample(1,true,100_000));
            check(!p.sample(1,false,100_010) && !p.sample(1,true,110_000) && !p.sample(1,true,200_000));
            check(p.finish(1) && !p.finish(1) && !p.sample(1,true,300_000));
            p=new IncidentPolicy();
            check(!p.sample(1,true,0) && !p.sample(3,true,30_000) && p.sample(3,true,38_000));
            check(!p.finish(-1) && !p.finish(3));
            p=new IncidentPolicy();
            check(!p.sample(1,true,0,true) && !p.sample(1,true,44_999,true));
            check(p.sample(1,true,45_000,true) && !p.sample(1,true,148_000,true));
            p=new IncidentPolicy();
            check(!p.sample(1,true,0,true) && !p.sample(1,false,25_000,true));
            check(!p.sample(1,true,26_000) && p.sample(1,true,34_000));
        }finally{a.clear();Files.delete(d);}
        System.out.println("PASS "+n+" incident, export, no-frame and privacy checks");
    }
}
