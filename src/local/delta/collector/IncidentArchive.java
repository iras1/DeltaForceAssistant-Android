package local.delta.collector;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.zip.*;

/** Single writer, app-private storage. Replace image, report and logs as a unit. */
final class IncidentArchive {
    interface Writer { void write(OutputStream stream)throws IOException; }
    final File latest;
    private final File tmp;

    IncidentArchive(File dir){
        latest=new File(dir,"diagnostic-incident.zip");
        tmp=new File(dir,"diagnostic-incident.part");
    }
    void discardPending()throws IOException{Files.deleteIfExists(tmp.toPath());}
    void save(Writer writer)throws IOException{
        try{
            try(OutputStream out=new BufferedOutputStream(new FileOutputStream(tmp))){writer.write(out);}
            try(ZipFile z=new ZipFile(tmp)){
                if(z.getEntry("feedback.txt")==null)throw new IOException("missing incident details");
            }
            Files.move(tmp.toPath(),latest.toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
        }finally{discardPending();}
    }
    boolean hasImage()throws IOException{
        if(!latest.isFile())return false;
        try(ZipFile z=new ZipFile(latest)){return z.getEntry("screen.png")!=null;}
    }
    void clear()throws IOException{
        discardPending();
        Files.deleteIfExists(latest.toPath());
    }
    static void add(ZipOutputStream zip,String name,byte[] bytes)throws IOException{
        zip.putNextEntry(new ZipEntry(name));
        zip.write(bytes);
        zip.closeEntry();
    }
    // Build a local snapshot on the same queue as writes/clear. Never wait for a document provider here.
    void bundle(OutputStream out,byte[] logs,String summary,boolean includeIncident)throws IOException{
        try(ZipOutputStream zip=new ZipOutputStream(new BufferedOutputStream(out))){
            add(zip,"diagnostic.log",logs);
            add(zip,"device.txt",summary.getBytes(StandardCharsets.UTF_8));
            if(includeIncident && latest.isFile()){
                try(ZipFile src=new ZipFile(latest)){
                    byte[] buf=new byte[32768];
                    for(String name:new String[]{"feedback.txt","steps.log","screen.png","failure.log"}){
                        ZipEntry entry=src.getEntry(name);
                        if(entry==null)continue;
                        zip.putNextEntry(new ZipEntry(name));
                        try(InputStream in=src.getInputStream(entry)){
                            for(int n;(n=in.read(buf))!=-1;)zip.write(buf,0,n);
                        }
                        zip.closeEntry();
                    }
                }
            }
        }
    }
}
