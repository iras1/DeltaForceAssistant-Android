package local.delta.collector;

import java.io.*;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

public final class DebugStoreChecks {
    private static void check(boolean ok){if(!ok)throw new AssertionError();}
    public static void main(String[] args)throws Exception{
        File dir=Files.createTempDirectory("debug-test").toFile();
        DebugStore store=new DebugStore(dir,512);
        try{
            check(store.snapshot().length==0);
            String secret="UID987654321 https://example.invalid/test?access_token=SECRET /data/user/0/private 用户昵称 密码";
            Throwable e=new IOException(secret,new SecurityException("ADD_TRUSTED_DISPLAY "+secret));
            String summary=DebugStore.trace(e)+DebugStore.codes(secret);
            check(summary.contains("ADD_TRUSTED_DISPLAY") && summary.contains("DebugStoreChecks.main:"));
            for(String word:secret.split(" "))check(!summary.contains(word));
            for(int i=0;i<500;i++)store.add("步骤 "+i);
            byte[] bytes=new DebugStore(dir,512).snapshot();
            check(bytes.length<=1024 && bytes.length>512);
            String s=new String(bytes,StandardCharsets.UTF_8);
            check(s.endsWith("步骤 499\n") && !s.contains("步骤 0\n"));
            int n=500-s.split("\n").length;
            for(String line:s.split("\n"))check(line.equals("步骤 "+n++));
            store.clear();
            check(store.snapshot().length==0);
            store.add("restart");
            check(new String(store.snapshot(),StandardCharsets.UTF_8).equals("restart\n"));
            System.out.println("PASS privacy, cause, stack, rotation, restart, ordering, clear, reuse");
        }finally{store.clear();Files.delete(dir.toPath());}
    }
}
