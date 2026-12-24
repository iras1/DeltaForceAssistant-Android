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

    static byte[] manifest(long version,long min,long max,String notes,byte[] data)throws Exception{
        return manifest(version,min,max,notes,data,"test");
    }
    static byte[] manifest(long version,long min,long max,String notes,byte[] data,String channel)throws Exception{
        String escaped=notes.replace("\\","\\\\").replace("\"","\\\"");
        String json="{\"format\":\"delta-game-v2\",\"channel\":\""+channel+"\","
                +"\"version\":"+version+",\"minApkCode\":"+min+",\"maxApkCode\":"+max+","
                +"\"api\":"+WarehouseTerms.API+",\"file\":\""+WarehouseTerms.FILE+"\","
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
        if(args.length!=6 && args.length!=8)throw new IllegalArgumentException("dictionary version minApkCode maxApkCode notes output");
        Path dictionary=Paths.get(args[0]),output=Paths.get(args[5]);
        long version=Long.parseLong(args[1]),min=Long.parseLong(args[2]),max=Long.parseLong(args[3]);
        if(Files.size(dictionary)>WarehouseTerms.MAX_BYTES)throw new IOException("Dictionary too large");
        byte[] data=Files.readAllBytes(dictionary);
        WarehouseTerms.parse(data);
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
        Path latest=Files.createDirectories(output.resolve("releases/latest/download"));
        Path objects=output.resolve("r2/recognition/v2");
        Path r2Release=Files.createDirectories(objects.resolve("resources-v"+version));
        Path r2Latest=Files.createDirectories(objects.resolve("latest"));
        write(output,production?"resource-public.spki":"test-public.spki",publicKey);
        // Both channels receive the identical bytes, including a single detached signature.
        for(Path dir:new Path[]{release,r2Release})write(dir,WarehouseTerms.FILE,data);
        for(Path dir:new Path[]{release,latest,r2Release,r2Latest}){
            write(dir,ResourcePack.MANIFEST,raw);
            write(dir,ResourcePack.SIGNATURE,signature);
        }
        System.out.println("GitHub Releases: releases/    Cloudflare R2: r2/recognition/v2/");
        System.out.println((production?"STABLE OFFLINE  resources-v":"LOCAL TEST ONLY  resources-v")+version+"  API "+WarehouseTerms.API
                +"  APK "+min+".."+max+"  terms="+verified.terms.size());
        System.out.println("manifest.json SHA256 "+verified.fingerprint);
        System.out.println("game-data.json SHA256 "+ResourcePack.sha256(data));
    }
}
