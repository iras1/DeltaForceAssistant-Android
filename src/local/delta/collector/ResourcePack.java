package local.delta.collector;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.MessageDigest;
import java.security.PublicKey;
import java.security.Signature;
import java.security.spec.X509EncodedKeySpec;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/** A version replaces the entire overlay. No paths or code come from the server. */
final class ResourcePack {
    // Set by the local transport, never by fields in a signed manifest. Codes are persisted.
    enum Origin {
        GITHUB(1,"GitHub Releases"),R2(2,"Cloudflare");
        final int code;
        final String label;
        Origin(int code,String label){this.code=code;this.label=label;}
        static Origin decode(int code)throws IOException{
            for(Origin origin:values())if(origin.code==code)return origin;
            throw new IOException("Invalid cached origin");
        }
    }
    static final String MANIFEST="manifest.json", SIGNATURE="manifest.sig";
    static final int MAX_MANIFEST=4096, MAX_SIGNATURE=128;
    static final ResourcePack BUILTIN=new ResourcePack();
    final long version;
    final String fingerprint,notes,source;
    final Origin origin;
    final GameData game;
    final List<String> terms;
    final Map<String,String> directory;
    final int slot;

    private ResourcePack(){
        slot=-1;
        version=0;
        fingerprint="";
        origin=null;
        source="应用内置";
        notes="随应用提供的识别规则与配方目录";
        game=GameData.BUILTIN;
        terms=WarehouseTerms.BUILTIN;
        directory=Collections.singletonMap(WarehouseTerms.FILE,"{\"additionalTerms\":[]}");
    }

    private ResourcePack(int slot,Manifest manifest,byte[] data,Origin origin)throws Exception{
        if(data.length!=manifest.size || !sha256(data).equals(manifest.sha256))
            throw new IOException("Resource digest or size mismatch");
        this.slot=slot;
        version=manifest.version;
        fingerprint=manifest.fingerprint;
        this.origin=origin;
        source=(manifest.test?"本地测试 · ":"")+origin.label;
        notes=manifest.notes;
        game=GameData.parse(data);
        terms=game.terms;
        directory=Collections.singletonMap(WarehouseTerms.FILE,new String(data,StandardCharsets.UTF_8));
    }

    String id(){return version==0?"builtin":Long.toString(version);}
    String label(){return version==0?"应用内置":"资源 "+displayVersion();}

    String displayVersion(){
        if(version==0)return "内置";
        String v=id();
        return v.matches("20[0-9]{8}")?v.substring(0,4)+"."+v.substring(4,6)+"."+v.substring(6,8)+"."+v.substring(8):v;
    }

    static final class Verifier {
        private final PublicKey key;
        private final long apkCode;
        private final String channel;

        Verifier(byte[] spki,long apkCode,String channel)throws GeneralSecurityException{
            this.key=KeyFactory.getInstance("EC").generatePublic(new X509EncodedKeySpec(spki));
            this.apkCode=apkCode;
            this.channel=channel;
        }

        Manifest verify(byte[] raw,byte[] signature)throws Exception{
            if(raw.length>MAX_MANIFEST || signature.length>MAX_SIGNATURE)
                throw new IOException("Oversized manifest or signature");
            Signature verifier=Signature.getInstance("SHA256withECDSA");
            verifier.initVerify(key);
            verifier.update(raw);
            if(!verifier.verify(signature))throw new GeneralSecurityException("Untrusted resource");
            return new Manifest(raw,channel,apkCode);
        }
    }

    static final class Manifest {
        final long version;
        final int size;
        final String fingerprint,notes,sha256;
        final boolean test;

        private Manifest(byte[] raw,String channel,long apkCode)throws Exception{
            Map<String,Object> m=ResourceJson.object(raw,MAX_MANIFEST);
            if(m.size()!=10 || !"delta-game-v2".equals(m.get("format"))
                    || !channel.equals(m.get("channel")) || !WarehouseTerms.FILE.equals(m.get("file")))
                throw new IOException("Unexpected manifest");
            test=channel.equals("test");
            long min=number(m,"minApkCode"),max=number(m,"maxApkCode");
            if(number(m,"api")!=WarehouseTerms.API || apkCode<min || apkCode>max)
                throw new IOException("Incompatible resource");
            version=number(m,"version");
            long bytes=number(m,"size");
            if(bytes>WarehouseTerms.MAX_BYTES)throw new IOException("Oversized dictionary");
            size=(int)bytes;
            if(!(m.get("sha256") instanceof String) || !(m.get("notes") instanceof String))
                throw new IOException("Missing resource information");
            sha256=(String)m.get("sha256");
            notes=(String)m.get("notes");
            if(!sha256.matches("[0-9a-f]{64}") || notes.trim().isEmpty() || notes.length()>240)
                throw new IOException("Malformed resource information");
            for(int i=0;i<notes.length();){
                int cp=notes.codePointAt(i);
                if(Character.isISOControl(cp) || Character.getType(cp)==Character.FORMAT
                        || cp==0x2028 || cp==0x2029)throw new IOException("Invalid release note");
                i+=Character.charCount(cp);
            }
            fingerprint=sha256(raw);
        }

        private static long number(Map<String,Object> m,String key)throws IOException{
            Object value=m.get(key);
            if(!(value instanceof Long) || (Long)value<=0)throw new IOException("Invalid integer");
            return (Long)value;
        }

        ResourcePack load(int slot,byte[] data,Origin origin)throws Exception{
            return new ResourcePack(slot,this,data,origin);
        }
    }

    static String sha256(byte[] bytes)throws GeneralSecurityException{
        StringBuilder hex=new StringBuilder(64);
        for(byte b:MessageDigest.getInstance("SHA-256").digest(bytes)){
            hex.append(Character.forDigit((b>>>4)&15,16)).append(Character.forDigit(b&15,16));
        }
        return hex.toString();
    }
}
