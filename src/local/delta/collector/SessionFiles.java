package local.delta.collector;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.zip.*;

/** One opt-in recording per directory, also across app restarts. A previous export survives until a new one is complete. */
final class SessionFiles {
    static final class Journal {
        private final File first,older,last,lost;
        private final int cap;
        private long total;
        Journal(File dir,String name,int limit){
            cap=limit;
            first=new File(dir,name+".boot");
            older=new File(dir,name+".older");
            last=new File(dir,name+".tail");
            lost=new File(dir,name+".gap");
        }
        synchronized void add(String line)throws IOException{
            byte[] bytes=(line+"\n").getBytes(StandardCharsets.UTF_8);
            if(bytes.length>cap)throw new IOException("record too long");
            // The first segment is immutable once tail logging starts.
            boolean boot=!last.exists() && !older.exists() && first.length()+bytes.length<=Math.min(cap,256*1024);
            if(!boot && last.length()+bytes.length>cap){
                if(older.exists())lost.createNewFile();
                Files.move(last.toPath(),older.toPath(),StandardCopyOption.REPLACE_EXISTING);
            }
            try(OutputStream out=new FileOutputStream(boot?first:last,true)){out.write(bytes);}
            total++;
        }
        synchronized long lines(){return total;}
        synchronized void copyTo(OutputStream out)throws IOException{
            for(File f:new File[]{first,lost,older,last})if(f.isFile()){
                if(f.equals(lost))out.write("[达到容量上限，已保留启动和最近记录]\n".getBytes(StandardCharsets.UTF_8));
                else Files.copy(f.toPath(),out);
            }
        }
        synchronized byte[] snapshot()throws IOException{
            ByteArrayOutputStream data=new ByteArrayOutputStream();
            copyTo(data);
            return data.toByteArray();
        }
        synchronized void entry(ZipOutputStream zip,String name)throws IOException{
            zip.putNextEntry(new ZipEntry(name));copyTo(zip);zip.closeEntry();
        }
        synchronized void clear(){
            for(File f:new File[]{first,older,last,lost})if(f.isFile())f.delete();
        }
    }
    final String id;
    final Journal events,app,service;
    private final File dir,temporary;
    final File ready;
    SessionFiles(File root,String session)throws IOException{
        if(!session.matches("[a-f0-9]{32}"))throw new IOException("invalid debug session");
        id=session;
        dir=new File(root,"feedback-"+id);
        if(!dir.isDirectory() && !dir.mkdir())throw new IOException("cannot create session");
        temporary=new File(dir,"report.part");
        ready=new File(dir,"report.zip");
        events=new Journal(dir,"events",4*1024*1024);
        app=new Journal(dir,"app",2*1024*1024);
        service=new Journal(dir,"service",2*1024*1024);
    }
    static void text(ZipOutputStream zip,String name,String value)throws IOException{
        IncidentArchive.add(zip,name,value.getBytes(StandardCharsets.UTF_8));
    }
    interface Extras{void append(ZipOutputStream zip)throws IOException;}
    private File kept(int rank){return new File(dir,"frames-"+rank+".zip");}
    /** Pictures of the latest round with the most serious result: 2 error, 1 warning, 0 neither. */
    void keep(int rank,Extras pictures)throws IOException{
        for(int r=rank+1;r<=2;r++)if(kept(r).isFile())return;
        File part=new File(dir,"frames.part");
        try{
            try(ZipOutputStream zip=new ZipOutputStream(new BufferedOutputStream(new FileOutputStream(part)))){pictures.append(zip);}
            Files.move(part.toPath(),kept(rank).toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
        }finally{part.delete();}
        for(int r=0;r<rank;r++)kept(r).delete();
    }
    static final long RECENT=8L<<20,PINNED=4L<<20;
    private File[] shots(String kind){
        File[] found=dir.listFiles((parent,name)->name.startsWith(kind) && name.endsWith(".jpg"));
        if(found==null)return new File[0];
        java.util.Arrays.sort(found,java.util.Comparator.comparing(File::getName));
        return found;
    }
    private void trim(String kind,long limit){
        File[] all=shots(kind);
        long total=0;
        for(int i=all.length-1;i>=0;i--)if((total+=all[i].length())>limit)all[i].delete();
    }
    /** A smaller picture of the work in progress. The newest ones stay. Names sort by time. */
    void shot(String name,byte[] jpeg)throws IOException{
        Files.write(new File(dir,"recent-"+name+".jpg").toPath(),jpeg);
        trim("recent-",RECENT);
    }
    /** A warning or an error keeps the pictures that led to it, however long the recording goes on. */
    void pinShots()throws IOException{
        File[] all=shots("recent-");
        for(int i=Math.max(0,all.length-12);i<all.length;i++)
            Files.move(all[i].toPath(),new File(dir,"pinned-"+all[i].getName().substring(7)).toPath(),StandardCopyOption.REPLACE_EXISTING);
        trim("pinned-",PINNED);
    }
    private void timeline(ZipOutputStream zip)throws IOException{
        for(String kind:new String[]{"pinned-","recent-"})for(File f:shots(kind)){
            zip.putNextEntry(new ZipEntry("timeline/"+f.getName().substring(7)));
            Files.copy(f.toPath(),zip);
            zip.closeEntry();
        }
    }
    void pictures(ZipOutputStream zip)throws IOException{
        timeline(zip);
        for(int r=2;r>=0;r--)if(kept(r).isFile()){
            try(ZipFile saved=new ZipFile(kept(r))){
                for(ZipEntry e:java.util.Collections.list(saved.entries())){
                    zip.putNextEntry(new ZipEntry(e.getName()));
                    try(InputStream in=saved.getInputStream(e)){
                        byte[] block=new byte[16384];
                        for(int k;(k=in.read(block))!=-1;)zip.write(block,0,k);
                    }
                    zip.closeEntry();
                }
            }
            return;
        }
        text(zip,"frames/index.txt","没有可用的游戏识别帧，未补拍当前屏幕。\n");
    }
    void seal(String device,String reason,String steps,String task,Extras extras)throws IOException{
        try{
            try(ZipOutputStream zip=new ZipOutputStream(new BufferedOutputStream(new FileOutputStream(temporary)))){
                text(zip,"device.txt",device);
                text(zip,"feedback.txt",reason);
                text(zip,"steps.log",steps);
                events.entry(zip,"diagnostic.log");
                app.entry(zip,"app-logcat.log");
                service.entry(zip,"privileged-logcat.log");
                if(!"-".equals(task))IncidentArchive.add(zip,"failure.log",DebugStore.taskOnly(events.snapshot(),task));
                if(extras!=null)extras.append(zip);
            }
            try(ZipFile check=new ZipFile(temporary)){
                if(check.getEntry("diagnostic.log")==null || check.getEntry("feedback.txt")==null)
                    throw new IOException("incomplete ZIP");
            }
            Files.move(temporary.toPath(),ready.toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
        }finally{temporary.delete();}
    }
    void discard(boolean keepZip){
        events.clear();app.clear();service.clear();
        temporary.delete();
        for(int r=0;r<=2;r++)kept(r).delete();
        for(String kind:new String[]{"pinned-","recent-"})for(File f:shots(kind))f.delete();
        if(!keepZip)ready.delete();
        dir.delete();
    }
}
