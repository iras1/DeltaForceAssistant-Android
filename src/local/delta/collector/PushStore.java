package local.delta.collector;

import android.content.SharedPreferences;
import android.security.keystore.*;
import java.security.KeyStore;
import java.util.*;
import javax.crypto.*;
import javax.crypto.spec.GCMParameterSpec;
import org.json.JSONArray;
import static java.nio.charset.StandardCharsets.UTF_8;

final class PushStore {
    private static final String ALIAS="local.delta.collector.push.v1";
    static SharedPreferences device(Main app){return app.devicePrefs();}
    // The previous profile beta stored hook in each plan. Never widen a recipient's
    // scope on upgrade. Explicitly saving AUTO switches to one device destination.
    private static final String SCOPED="push.v1.legacyScoped";
    static boolean scoped(Main app){return device(app).getBoolean(SCOPED,false);}
    static SharedPreferences source(Main app,PushChannel channel){
        return channel==PushChannel.AUTO && scoped(app)?app.getPreferences(0):device(app);
    }
    static void upgrade(Main app){
        SharedPreferences device=device(app);
        for(String profile:Profiles.ids(app)){
            SharedPreferences p=Profiles.prefs(app,profile);
            if(!p.getString("hook","").isEmpty() && !device.contains(SCOPED))
                device.edit().putBoolean(SCOPED,true).apply();
            migrate(p);
        }
    }
    private static String id(PushChannel channel){return "push.v1."+channel.name();}
    static boolean enabled(SharedPreferences p,PushChannel channel){
        return p.getBoolean(id(channel)+".on",channel==PushChannel.AUTO && !p.getString("hook","").isEmpty());
    }
    static int count(Main app){
        int n=0;
        for(PushChannel channel:PushChannel.values())if(enabled(source(app,channel),channel))n++;
        return n;
    }
    private static SecretKey key(boolean create)throws Exception{
        KeyStore store=KeyStore.getInstance("AndroidKeyStore");
        store.load(null);
        SecretKey key=(SecretKey)store.getKey(ALIAS,null);
        if(key!=null)return key;
        if(!create)throw new java.security.KeyStoreException();
        KeyGenerator gen=KeyGenerator.getInstance("AES","AndroidKeyStore");
        gen.init(new KeyGenParameterSpec.Builder(ALIAS,KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build());
        return gen.generateKey();
    }
    static synchronized void save(SharedPreferences p,PushChannel channel,String[] values,boolean enabled)throws Exception{
        store(p,channel,values,enabled,false);
    }
    private static void store(SharedPreferences p,PushChannel channel,String[] values,boolean enabled,boolean migration)throws Exception{
        String name=id(channel);
        String sealed=null;
        if(values!=null){
            Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE,key(true));
            cipher.updateAAD(name.getBytes(UTF_8));
            byte[] data=cipher.doFinal(new JSONArray(Arrays.asList(values)).toString().getBytes(UTF_8));
            sealed=Base64.getEncoder().encodeToString(cipher.getIV())+"."+Base64.getEncoder().encodeToString(data);
        }
        SharedPreferences.Editor edit=p.edit().putBoolean(name+".on",enabled);
        if(channel==PushChannel.AUTO){
            edit.remove("hook");
            if(!migration)edit.putBoolean(SCOPED,false);
        }
        if(sealed==null)edit.remove(name);
        else edit.putString(name,sealed);
        edit.apply();
    }
    static synchronized void migrate(SharedPreferences p){
        if(!p.contains("hook"))return;
        String old=p.getString("hook","");
        try{
            if(p.contains(id(PushChannel.AUTO)) || old.isEmpty())p.edit().remove("hook").apply();
            else store(p,PushChannel.AUTO,new String[]{old},true,true);
        }catch(Exception ignored){ /* Keep old settings intact until Keystore is available. */ }
    }
    static synchronized String[] read(SharedPreferences p,PushChannel channel)throws Exception{
        String name=id(channel);
        String value=p.getString(name,null);
        String[] values=new String[channel.fields.length];
        if(value==null){
            Arrays.fill(values,"");
            if(channel==PushChannel.AUTO)values[0]=p.getString("hook","");
            return values;
        }
        String[] parts=value.split("[.]",2);
        Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE,key(false),new GCMParameterSpec(128,Base64.getDecoder().decode(parts[0])));
        cipher.updateAAD(name.getBytes(UTF_8));
        JSONArray array=new JSONArray(new String(cipher.doFinal(Base64.getDecoder().decode(parts[1])),UTF_8));
        for(int i=0;i<values.length;i++)values[i]=array.getString(i);
        return values;
    }
}
