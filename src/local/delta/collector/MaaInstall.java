package local.delta.collector;

import android.content.Context;
import android.content.res.AssetManager;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;

/** APK-owned graph, templates and model. The round supplies data, never a native graph or model. */
final class MaaInstall {
    private MaaInstall(){}
    private static String hex(byte[] bytes){
        StringBuilder value=new StringBuilder(bytes.length*2);
        for(byte b:bytes)value.append(Character.forDigit((b>>>4)&15,16)).append(Character.forDigit(b&15,16));
        return value.toString();
    }
    private static String digest(InputStream input,OutputStream output)throws Exception{
        MessageDigest sha=MessageDigest.getInstance("SHA-256");
        byte[] b=new byte[32768];
        for(int n;(n=input.read(b))!=-1;){
            sha.update(b,0,n);
            if(output!=null)output.write(b,0,n);
        }
        return hex(sha.digest());
    }
    private static File unpack(Context app)throws Exception{
        AssetManager assets=app.getAssets();
        String hash;
        try(InputStream in=assets.open("maa.index")){hash=digest(in,null);}
        File root=new File(app.getNoBackupFilesDir(),"maa-"+hash);
        try(BufferedReader manifest=new BufferedReader(new InputStreamReader(assets.open("maa.index"),StandardCharsets.US_ASCII))){
            for(String line;(line=manifest.readLine())!=null;){
                String[] field=line.split(" ",-1);
                if(field.length!=3 || !field[0].matches("[0-9a-f]{64}") ||
                    !field[1].matches("[a-zA-Z0-9_.-]+") ||
                    !field[2].matches("(image|pipeline|model/ocr)/[a-zA-Z0-9_-]+\\.(png|json|onnx|txt)"))
                    throw new IOException("内置识别资源清单无效");
                File path=new File(root,"bundle/"+field[2]);
                if(path.isFile()){
                    try(InputStream old=new FileInputStream(path)){
                        if(field[0].equals(digest(old,null)))continue;
                    }
                }
                Files.createDirectories(path.getParentFile().toPath());
                File write=new File(path.getParentFile(),path.getName()+".part");
                try{
                    try(InputStream in=assets.open(field[1]);FileOutputStream out=new FileOutputStream(write)){
                        if(!field[0].equals(digest(in,out)))throw new IOException("内置识别资源校验失败");
                        out.getFD().sync();
                    }
                    Files.move(write.toPath(),path.toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
                }finally{Files.deleteIfExists(write.toPath());}
            }
        }
        return root;
    }
    static synchronized MaaReader open(Context app,RoundTerms round)throws Exception{
        File nativeDir=new File(app.getApplicationInfo().nativeLibraryDir);
        MaaReader reader=new MaaReader(unpack(app),round,new File(nativeDir,"libstation.so"));
        reader.useLegacy(app);
        return reader;
    }
}
