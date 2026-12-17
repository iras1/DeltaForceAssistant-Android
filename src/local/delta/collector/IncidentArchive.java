package local.delta.collector;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.zip.*;

/** Single writer. Each incident is a complete ZIP before it can replace a previous one. */
final class IncidentArchive {
    interface Writer { void write(OutputStream stream)throws IOException; }
    static final int MAX_RECORDS=4;
    static final long MAX_BYTES=16L*1024*1024, MAX_EACH=MAX_BYTES/2;
    private static final String[] ALLOWED={"feedback.txt","steps.log","screen.png","failure.log"};
    private static final String PREFIX="diagnostic-incident-";
    private final File dir,tmp,legacy;
    boolean cleanupFailed;

    static final class Info {
        final String task;
        final IncidentPolicy.Kind kind;
        final long time;
        final boolean image;
        Info(String id,IncidentPolicy.Kind k,long ms,boolean hasImage){
            task=id;kind=k;time=ms;image=hasImage;
        }
        String key(){return "v2 "+task+" "+kind.name()+" "+time;}
        String label(){return kind==null?"旧版异常":kind.label;}
        boolean belongsTo(String current){return !task.equals("-") && task.equals(current);}
        private static Info from(ZipFile z,long fallback){
            boolean image=z.getEntry("screen.png")!=null;
            String comment=z.getComment();
            if(comment!=null && comment.matches("v2 [a-f0-9]{8,32} (STOP|STUCK|ERROR) [0-9]{1,15}")){
                String[] fields=comment.split(" ");
                return new Info(fields[1],IncidentPolicy.Kind.valueOf(fields[2]),Long.parseLong(fields[3]),image);
            }
            return new Info("-",null,fallback,image);
        }
    }
    IncidentArchive(File dir){
        this.dir=dir;
        legacy=new File(dir,"diagnostic-incident.zip");
        tmp=new File(dir,"diagnostic-incident.part");
    }
    void discardPending()throws IOException{Files.deleteIfExists(tmp.toPath());}
    // Numbering is local and monotonic even across a reboot or wall-clock adjustment.
    // The original v1.0.3 file stays last until it naturally ages out.
    private File[] records()throws IOException{
        File[] files=dir.listFiles((parent,name)->name.equals(legacy.getName())
                || name.matches("diagnostic-incident-[0-9]{16}\\.zip"));
        if(files==null)throw new IOException("cannot read archive");
        java.util.Arrays.sort(files,(a,b)->a.equals(b)?0:a.equals(legacy)?1:b.equals(legacy)?-1:
                b.getName().compareTo(a.getName()));
        return files;
    }
    private File next()throws IOException{
        File[] files=records();
        long seq=0;
        if(files.length!=0 && !files[0].equals(legacy))
            seq=Long.parseLong(files[0].getName().substring(PREFIX.length(),PREFIX.length()+16));
        if(seq>=9999999999999999L)throw new IOException("archive full");
        return new File(dir,String.format(java.util.Locale.ROOT,PREFIX+"%016d.zip",seq+1));
    }
    private static void validate(ZipFile z)throws IOException{
        if(z.getEntry("feedback.txt")==null)throw new IOException("missing incident details");
        long size=0;
        for(String name:ALLOWED){
            ZipEntry e=z.getEntry(name);
            if(e==null)continue;
            if(e.getSize()<0 || e.getSize()>MAX_EACH-size)throw new IOException("oversize data");
            size+=e.getSize();
        }
    }
    Info save(Writer writer)throws IOException{
        try{
            try(OutputStream out=new BufferedOutputStream(new FileOutputStream(tmp))){writer.write(out);}
            if(tmp.length()>MAX_EACH)throw new IOException("oversize record");
            Info record;
            try(ZipFile z=new ZipFile(tmp)){
                validate(z);
                record=Info.from(z,tmp.lastModified());
            }
            // Commit exactly once. No existing incident is renamed or removed before this succeeds.
            Files.move(tmp.toPath(),next().toPath(),StandardCopyOption.ATOMIC_MOVE);
            try{trim();}catch(IOException | SecurityException failed){cleanupFailed=true;}
            return record;
        }finally{discardPending();}
    }
    void trim()throws IOException{
        long remaining=MAX_BYTES;
        int kept=0;
        for(File f:records()){
            if(kept>=MAX_RECORDS || f.length()>remaining)Files.deleteIfExists(f.toPath());
            else{remaining-=f.length();kept++;}
        }
        cleanupFailed=false;
    }
    Info latestInfo()throws IOException{
        File[] files=records();
        if(files.length==0)return null;
        try(ZipFile z=new ZipFile(files[0])){validate(z);return Info.from(z,files[0].lastModified());}
    }
    boolean hasImage()throws IOException{Info info=latestInfo();return info!=null && info.image;}
    boolean exists()throws IOException{return records().length>0;}
    void clear()throws IOException{
        discardPending();
        for(File f:records())Files.deleteIfExists(f.toPath());
        cleanupFailed=false;
    }
    static void add(ZipOutputStream zip,String name,byte[] bytes)throws IOException{
        zip.putNextEntry(new ZipEntry(name));
        zip.write(bytes);
        zip.closeEntry();
    }
    // Build a local snapshot on the writer queue. Provider I/O happens after this returns.
    void bundle(OutputStream out,byte[] logs,String summary,String current)throws IOException{
        try(ZipOutputStream zip=new ZipOutputStream(new BufferedOutputStream(out))){
            add(zip,"diagnostic.log",logs);
            add(zip,"device.txt",summary.getBytes(StandardCharsets.UTF_8));
            File[] files=records();
            if(files.length==0)return;
            StringBuilder index=new StringBuilder("本次任务 "+current+"（- 表示本次启动尚无任务）\n"
                    +"根目录为最近一次留档，history 为之前的留档。以任务编号、时间和类型区分。\n");
            byte[] buf=new byte[32768];
            long remaining=MAX_BYTES;
            boolean hasCurrent=false;
            for(int i=0;i<Math.min(MAX_RECORDS,files.length);i++){
                File f=files[i];
                if(!f.isFile() || f.length()>remaining)continue;
                remaining-=f.length();
                String prefix=i==0?"":"history/"+i+"/";
                String path=i==0?"根目录":prefix;
                ZipFile src;
                try{
                    if(f.length()>MAX_EACH)throw new IOException("oversize");
                    src=new ZipFile(f);
                }catch(IOException corrupt){index.append(path).append(" 记录损坏，已跳过\n");continue;}
                try(ZipFile z=src){
                    try{validate(z);}catch(IOException bad){index.append(path).append(" 记录不完整，已跳过\n");continue;}
                    Info info=Info.from(z,f.lastModified());
                    boolean belongs=info.belongsTo(current);
                    hasCurrent|=belongs;
                    index.append(path).append(belongs?" 本次任务 ":" 历史任务 ").append(info.task)
                            .append(" ").append(info.label()).append(info.kind==null?" 文件时间 ":" ").append(java.time.Instant.ofEpochMilli(info.time))
                            .append(info.image?" 有画面\n":" 无画面\n");
                    for(String name:ALLOWED){
                        ZipEntry entry=z.getEntry(name);
                        if(entry==null)continue;
                        zip.putNextEntry(new ZipEntry(prefix+name));
                        try(InputStream in=z.getInputStream(entry)){
                            for(int n;(n=in.read(buf))!=-1;)zip.write(buf,0,n);
                        }
                        zip.closeEntry();
                    }
                }
            }
            if(!hasCurrent)index.append("本次任务没有留档，请勿将历史画面视作本次问题。\n");
            add(zip,"index.txt",index.toString().getBytes(StandardCharsets.UTF_8));
        }
    }
}
