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
        a.save(out->{
            try(ZipOutputStream z=new ZipOutputStream(out)){
                IncidentArchive.add(z,"feedback.txt",data(name));
                IncidentArchive.add(z,"steps.log",data("当前步骤"));
                IncidentArchive.add(z,"failure.log",data("当时日志"));
                if(png)IncidentArchive.add(z,"screen.png",data(name+" snapshot"));
            }
        });
    }
    static Map<String,String> export(IncidentArchive a,boolean include)throws IOException{
        ByteArrayOutputStream dest=new ByteArrayOutputStream();
        a.bundle(dest,data("最新日志"),"设备",include);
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
            check(z.size()==6 && z.get("screen.png").equals("A snapshot"));
            check(z.get("diagnostic.log").equals("最新日志") && z.get("failure.log").equals("当时日志"));
            try{a.save(out->{out.write(1);throw new IOException();});throw new AssertionError();}
            catch(IOException expected){check(a.hasImage());}
            check(export(a,false).size()==2);
            record(a,"B",false);
            check(!a.hasImage());
            z=export(a,true);
            check(z.size()==5 && !z.containsKey("screen.png") && z.get("feedback.txt").equals("B"));
            record(a,"C",true);
            check(export(a,true).get("screen.png").equals("C snapshot"));
            a.clear();
            check(!a.latest.exists() && export(a,true).size()==2);
            String s=DebugStore.safeRun("用户手动领取\nUID123\nhttps://example.invalid/?access_token=secret\n密码=secret\n/data/user/0/private\n已识别大厅");
            check(!s.contains("secret") && !s.contains("private") && !s.contains("UID123") && s.contains("已识别大厅"));
        }finally{a.clear();Files.delete(d);}
        System.out.println("PASS "+n+" incident, export, no-frame and privacy checks");
    }
}
