package local.delta.collector;

import android.graphics.Bitmap;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.zip.*;

final class FeedbackReport {
    final Bitmap image;
    final String description,log;
    FeedbackReport(Bitmap image,String description,String log){
        this.image=image;this.description=description;this.log=log;
    }
    void write(OutputStream out)throws IOException{
        write(out,null,null);
    }
    void write(OutputStream out,byte[] frozen,IncidentArchive.Info info)throws IOException{
        if(out==null)throw new IOException("无法写入");
        try(ZipOutputStream zip=new ZipOutputStream(out)){
            if(info!=null)zip.setComment(info.key());
            zip.putNextEntry(new ZipEntry("feedback.txt"));
            zip.write(description.getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
            if(!log.isEmpty()){
                zip.putNextEntry(new ZipEntry("steps.log"));
                zip.write(log.getBytes(StandardCharsets.UTF_8));
                zip.closeEntry();
            }
            if(frozen!=null)IncidentArchive.add(zip,"failure.log",frozen);
            if(image!=null){
                zip.putNextEntry(new ZipEntry("screen.png"));
                if(!image.compress(Bitmap.CompressFormat.PNG,100,zip))throw new IOException("保存画面失败");
                zip.closeEntry();
            }
        }
    }
}
