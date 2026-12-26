package local.delta.collector;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.KeyPair;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import local.delta.collector.RecognitionResources.Control;

/** Packs that carry a script and pictures, and what happens to a version whose script failed. */
public final class ScriptPackChecks {
    static int n;
    static void check(boolean ok,String why){if(!ok)throw new AssertionError("script pack "+(n+1)+": "+why);n++;}
    static final byte[] RULES="{\"additionalTerms\":[]}".getBytes(StandardCharsets.UTF_8);
    static KeyPair key;
    static ResourcePack.Verifier trust;

    static Map<String,byte[]> files(Object... pairs){
        Map<String,byte[]> files=new LinkedHashMap<>();
        for(int i=0;i<pairs.length;i+=2)files.put((String)pairs[i],(byte[])pairs[i+1]);
        return files;
    }
    static ResourcePack load(byte[] data)throws Exception{
        byte[] raw=ResourcePackager.manifest(1,25,25,"脚本包",data);
        return trust.verify(raw,ResourcePackager.sign(key,raw)).load(0,data,ResourcePack.Origin.GITHUB);
    }
    static void rejects(byte[] data,String why)throws Exception{
        try{load(data);}catch(IOException expected){n++;return;}
        throw new AssertionError("accepted "+why);
    }
    static byte[] text(InputStream in)throws IOException{
        try(InputStream closing=in){
            byte[] all=new byte[100];int size=closing.read(all);
            return Arrays.copyOf(all,size);
        }
    }
    static byte[] renamed(byte[] zip,String from,String to){
        String text=new String(zip,StandardCharsets.ISO_8859_1);
        check(from.length()==to.length() && text.contains(from),"fixture name");
        return text.replace(from,to).getBytes(StandardCharsets.ISO_8859_1);
    }

    static void content()throws Exception{
        byte[] code={'d','e','x',1,2},picture={9,8,7};
        ResourcePack pack=load(ResourcePackager.pack(files(WarehouseTerms.FILE,RULES,"classes.dex",code,"assets/maa_NavPlay.png",picture)));
        check(Arrays.equals(pack.script,code) && pack.terms.equals(WarehouseTerms.BUILTIN),"script and rules");
        check(Arrays.equals(text(pack.open("maa_NavPlay.png")),picture),"replaced picture");
        check(pack.open("maa_claims.json")==null && pack.open("classes.dex")==null && pack.open("../classes.dex")==null,"APK picture otherwise");
        check(load(ResourcePackager.pack(RULES)).script==null && ResourcePack.BUILTIN.script==null && ResourcePack.BUILTIN.open("x")==null,"data only");
        check(Arrays.equals(ResourcePackager.pack(files(WarehouseTerms.FILE,RULES,"assets/a.png",picture)),
                ResourcePackager.pack(files("assets/a.png",picture,WarehouseTerms.FILE,RULES))),"same files, same bytes");

        rejects(ResourcePackager.pack(files("classes.dex",code)),"no rules");
        for(String name:new String[]{"other.dex","classes2.dex","lib/arm64-v8a/x.so","assets/","assets/a/b.png","assets/../classes.dex",
                "../game-data.json","/game-data.json","assets\\a.png","assets/图.png","ASSETS/a.png"})
            rejects(ResourcePackager.pack(files(WarehouseTerms.FILE,RULES,name,picture)),"name "+name);
        rejects(renamed(ResourcePackager.pack(files(WarehouseTerms.FILE,RULES,"assets/a1",code,"assets/a2",picture)),"assets/a2","assets/a1"),"repeated name");
        byte[] bomb=ResourcePackager.pack(files(WarehouseTerms.FILE,RULES,"assets/a.png",new byte[ResourcePack.MAX_UNPACKED]));
        check(bomb.length<ResourcePack.MAX_BYTES,"small when packed");
        rejects(bomb,"unpacked size");
        rejects(ResourcePackager.pack("{\"additionalTerms\":[],\"x\":1}".getBytes(StandardCharsets.UTF_8)),"bad rules");
        rejects(new byte[]{1,2,3},"not an archive");
        byte[] cut=ResourcePackager.pack(files(WarehouseTerms.FILE,RULES,"classes.dex",new byte[3000]));
        rejects(Arrays.copyOf(cut,40),"cut archive");
        System.out.println("PASS script, pictures and rules in one signed file, names, sizes, duplicates and damaged archives");
    }

    static void serve(LocalRelease r,long version,Object... more)throws Exception{
        Map<String,byte[]> files=files(more);
        files.put(WarehouseTerms.FILE,RULES);
        r.pack(key,version,files);
    }
    static RecognitionResources host(Path dir,LocalRelease r){
        return new RecognitionResources(new ResourceStore(dir,trust),new ResourceMirrors(r.client,null),Runnable::run,ResourceChecks.spacedChecks());
    }
    static void version(RecognitionResources h,long expected,String why){
        check(h.status().state.active.version==expected,why+", got "+h.status().state.active.version+" "+h.status().message);
    }

    static void retire(Path work)throws Exception{
        byte[] one={'d','e','x',1},two={'d','e','x',2};
        try(LocalRelease r=new LocalRelease()){
            Path dir=work.resolve("retire");
            RecognitionResources h=host(dir,r);
            check(h.control(Control.ENABLE),"enable");
            serve(r,1,"classes.dex",one);
            check(h.check(true),"first");
            try(RoundResources round=h.acquireRound("A")){
                check(round.pack==h.status().state.active && Arrays.equals(round.pack.script,one),"round runs this script");
                check(h.control(Control.RETIRE),"retire while running");
                version(h,1,"the running round keeps its version");
                version(host(dir,r),0,"closed before the round ended");
            }
            version(h,0,"built-in for the next round");
            check(h.status().message.contains("运行出错") && h.status().state.enabled,"says why, updates stay on");
            check(h.check(true),"same version offered again");
            version(h,0,"a failed version does not return");
            h=host(dir,r);
            version(h,0,"after a restart");
            check(h.status().state.enabled && h.check(true),"still on after a restart");
            version(h,0,"not again after a restart");
            serve(r,2,"classes.dex",two);
            check(h.check(true),"fixed version");
            version(h,2,"newer version is used");
            check(Arrays.equals(h.status().state.active.script,two),"new script");
            version(host(dir,r),2,"newer version survives a restart");

            try(RoundResources round=h.acquireRound("B")){
                serve(r,3,"classes.dex",one);
                check(h.check(true) && h.status().state.pending.version==3,"a fix is already waiting");
                check(h.control(Control.RETIRE) && h.status().state.pending.version==3 && round.version.equals("2"),"keep the waiting fix");
            }
            version(h,3,"waiting fix replaces the failed script");
            check(h.control(Control.BUILTIN),"restore");
            check(h.control(Control.RETIRE),"nothing to retire");
            version(h,0,"built-in stays");
        }
        System.out.println("PASS failed script: current round, next round, restart, same version, newer version and one already waiting");
    }

    public static void main(String[] args)throws Exception{
        key=ResourcePackager.ephemeral();
        trust=new ResourcePack.Verifier(key.getPublic().getEncoded(),25,"test");
        content();
        retire(Paths.get(args[0]));
        System.out.println("PASS script pack checks="+n);
    }
}
