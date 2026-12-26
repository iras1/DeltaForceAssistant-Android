package local.delta.collector;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.Signature;
import java.security.spec.ECGenParameterSpec;
import java.util.Collections;
import java.util.Map;
import java.util.TreeMap;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import local.delta.bridge.ScriptHost;

/** Offline only. Test mode uses an ephemeral key. Stable mode requires a separate local PKCS12. */
public final class ResourcePackager {
    static KeyPair ephemeral()throws Exception{
        KeyPairGenerator generator=KeyPairGenerator.getInstance("EC");
        generator.initialize(new ECGenParameterSpec("secp256r1"));
        return generator.generateKeyPair();
    }

    static byte[] sign(KeyPair keys,byte[] raw)throws Exception{
        Signature signature=Signature.getInstance("SHA256withECDSA");
        signature.initSign(keys.getPrivate());
        signature.update(raw);
        return signature.sign();
    }

    /** The same files always give the same bytes. */
    static byte[] pack(Map<String,byte[]> files)throws IOException{
        java.io.ByteArrayOutputStream out=new java.io.ByteArrayOutputStream();
        try(ZipOutputStream zip=new ZipOutputStream(out)){
            zip.setLevel(9);
            for(Map.Entry<String,byte[]> file:new TreeMap<>(files).entrySet()){
                ZipEntry entry=new ZipEntry(file.getKey());
                entry.setTimeLocal(java.time.LocalDateTime.of(2026,1,1,0,0));
                zip.putNextEntry(entry);
                zip.write(file.getValue());
                zip.closeEntry();
            }
        }
        return out.toByteArray();
    }
    static byte[] pack(byte[] data)throws IOException{
        return pack(Collections.singletonMap(WarehouseTerms.FILE,data));
    }

    static byte[] manifest(long version,long min,long max,String notes,byte[] data)throws Exception{
        return manifest(version,min,max,notes,data,"test");
    }
    static byte[] manifest(long version,long min,long max,String notes,byte[] data,String channel)throws Exception{
        String escaped=notes.replace("\\","\\\\").replace("\"","\\\"");
        String json="{\"format\":\""+ResourcePack.FORMAT+"\",\"channel\":\""+channel+"\","
                +"\"version\":"+version+",\"minApkCode\":"+min+",\"maxApkCode\":"+max+","
                +"\"api\":"+ScriptHost.API+",\"file\":\""+ResourcePack.FILE+"\","
                +"\"size\":"+data.length+",\"sha256\":\""+ResourcePack.sha256(data)+"\","
                +"\"notes\":\""+escaped+"\"}\n";
        return json.getBytes(StandardCharsets.UTF_8);
    }

    private static void write(Path dir,String file,byte[] data)throws IOException{
        Files.write(dir.resolve(file),data,java.nio.file.StandardOpenOption.CREATE_NEW);
    }

    private static KeyPair stable(String path,String alias)throws Exception{
        java.security.KeyStore store=java.security.KeyStore.getInstance("PKCS12");
        String env=System.getenv("DF_RESOURCE_SIGN_PASSWORD");
        char[] pass=env!=null?env.toCharArray():System.console()!=null?System.console().readPassword("Resource keystore password: "):null;
        if(pass==null || pass.length==0)throw new IOException("Missing resource signing password");
        try(java.io.InputStream in=Files.newInputStream(Paths.get(path))){
            store.load(in,pass);
            if(!store.isKeyEntry(alias))throw new IOException("Missing resource signing entry");
            java.security.PublicKey pub=store.getCertificate(alias).getPublicKey();
            if(!(pub instanceof java.security.interfaces.ECPublicKey)
                    || ((java.security.interfaces.ECPublicKey)pub).getParams().getCurve().getField().getFieldSize()!=256)
                throw new IOException("Use a P-256 resource signing key");
            return new KeyPair(pub,(java.security.PrivateKey)store.getKey(alias,pass));
        }finally{java.util.Arrays.fill(pass,'\0');}
    }

    public static void main(String[] args)throws Exception{
        if(args.length!=6 && args.length!=8)throw new IllegalArgumentException("content version minApkCode maxApkCode notes output");
        Path content=Paths.get(args[0]),output=Paths.get(args[5]);
        long version=Long.parseLong(args[1]),min=Long.parseLong(args[2]),max=Long.parseLong(args[3]);
        Map<String,byte[]> files=new TreeMap<>();
        try(java.util.stream.Stream<Path> found=Files.walk(content)){
            for(Path file:(Iterable<Path>)found.filter(Files::isRegularFile)::iterator)
                files.put(content.relativize(file).toString().replace('\\','/'),Files.readAllBytes(file));
        }
        byte[] script=files.get(ResourcePack.SCRIPT);
        if(script!=null && !new String(script,StandardCharsets.ISO_8859_1).matches("(?s)dex\n.*Llocal/delta/script/GameScript;.*"))
            throw new IOException("Not a game script module");
        byte[] data=pack(files);
        boolean production=args.length==8;
        String channel=production?"stable":"test";
        KeyPair keys=production?stable(args[6],args[7]):ephemeral();
        byte[] raw=manifest(version,min,max,args[4],data,channel);
        byte[] signature=sign(keys,raw);
        byte[] publicKey=keys.getPublic().getEncoded();
        ResourcePack.Verifier client=new ResourcePack.Verifier(publicKey,min,channel);
        ResourcePack verified=client.verify(raw,signature).load(0,data,ResourcePack.Origin.GITHUB);

        Files.createDirectory(output);
        Path release=Files.createDirectories(output.resolve("releases/download/resources-v"+version));
        Path latest=Files.createDirectories(output.resolve("releases/download/recognition-v3"));
        Path objects=output.resolve("r2/recognition/v3");
        Path r2Release=Files.createDirectories(objects.resolve("resources-v"+version));
        Path r2Latest=Files.createDirectories(objects.resolve("latest"));
        write(output,production?"resource-public.spki":"test-public.spki",publicKey);
        // Both channels receive the identical bytes, including a single detached signature.
        for(Path dir:new Path[]{release,r2Release})write(dir,ResourcePack.FILE,data);
        for(Path dir:new Path[]{release,latest,r2Release,r2Latest}){
            write(dir,ResourcePack.MANIFEST,raw);
            write(dir,ResourcePack.SIGNATURE,signature);
        }
        System.out.println("GitHub Releases: releases/    Cloudflare R2: r2/recognition/v3/");
        System.out.println((production?"STABLE OFFLINE  resources-v":"LOCAL TEST ONLY  resources-v")+version+"  API "+ScriptHost.API
                +"  APK "+min+".."+max+"  script="+(verified.script!=null)+"  files="+files.keySet());
        System.out.println("manifest.json SHA256 "+verified.fingerprint);
        System.out.println(ResourcePack.FILE+" "+data.length+" bytes SHA256 "+ResourcePack.sha256(data));
    }
}
