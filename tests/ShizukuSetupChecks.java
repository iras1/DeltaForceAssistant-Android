package local.delta.collector;

import java.io.*;
import java.nio.file.*;
import java.util.Arrays;
import java.util.zip.ZipFile;

/** Run with app classes and android.jar on the host classpath. Pass the built APK. */
public final class ShizukuSetupChecks {
    public static void main(String[] args)throws Exception{
        Path dir=Files.createTempDirectory("shizuku-checks");
        File dest=dir.resolve("manager.apk").toFile();
        try(ZipFile source=new ZipFile(args[0])){
            byte[] data;
            try(InputStream in=source.getInputStream(source.getEntry("assets/shizuku.apk"))){
                data=in.readAllBytes();
            }
            ShizukuSetup.copyVerified(new ByteArrayInputStream(data),dest);
            ShizukuSetup.copyVerified(new ByteArrayInputStream(data),dest);
            if(!Arrays.equals(data,Files.readAllBytes(dest.toPath())))throw new AssertionError();
            byte[] corrupt=data.clone();
            corrupt[0]^=1;
            for(byte[] invalid:new byte[][]{corrupt,new byte[0]}){
                try{
                    ShizukuSetup.copyVerified(new ByteArrayInputStream(invalid),dest);
                    throw new AssertionError("accepted invalid manager");
                }catch(IOException expected){}
                if(!Arrays.equals(data,Files.readAllBytes(dest.toPath())))throw new AssertionError();
            }
            System.out.println("PASS manager extraction, retry, tamper, empty, previous cache preserved");
        }finally{
            Files.deleteIfExists(dest.toPath());
            Files.delete(dir);
        }
    }
}
