package local.delta.collector;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.zip.*;

/** Only one opt-in run per directory. A previous export survives until a new one is complete. */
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
        if(!keepZip)ready.delete();
        dir.delete();
    }
}
