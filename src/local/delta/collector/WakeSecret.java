package local.delta.collector;

import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;
import java.security.KeyStore;
import java.util.Arrays;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/** Only encrypted user-supplied data lives in app-private preferences. Never part of a strategy. */
final class WakeSecret {
    static final int NONE=0, GESTURE=1, PIN=2;
    static final String[] LABELS={"无密码","手动录制","PIN"};
    private static final String ALIAS="local.delta.collector.patrol.";
    static int mode(SharedPreferences p){return p.getInt("wakeMethod",NONE);}
    static boolean saved(SharedPreferences p,int mode){return p.contains("wakeSecret"+mode);}
    static void retireWakeSwitch(SharedPreferences p){
        if(!p.contains("patrolWake"))return;
        boolean wasEnabled=p.getBoolean("patrolWake",false);
        SharedPreferences.Editor edit=p.edit().remove("patrolWake");
        if(!wasEnabled)edit.putBoolean("patrolUnlock",false);
        edit.apply();
    }
    static boolean enabled(SharedPreferences p){return p.getBoolean("patrolUnlock",true);}
    // Like MaaFwApp, a failed unlock skips one round only. Five wrong entries make Android lock
    // the owner out as well, so stop before that and wait for the setting to be checked.
    private static final int FAILURES=3;
    static void outcome(SharedPreferences p,boolean unlocked){
        int failed=unlocked?0:p.getInt("unlockFailures",0)+1;
        SharedPreferences.Editor edit=p.edit();
        if(failed>=FAILURES)edit.putBoolean("patrolUnlock",false);
        if(failed==0 || failed>=FAILURES)edit.remove("unlockFailures");
        else edit.putInt("unlockFailures",failed);
        edit.apply();
    }
    static boolean automatic(SharedPreferences p){
        return enabled(p) && mode(p)!=NONE;
    }
    // A wake can arrive from the foreground timer, an OS alarm or Activity.onResume.
    // Persist the reservation before entering anything, including after process restoration.
    static synchronized boolean reserveAttempt(SharedPreferences alarm,String token){
        return !token.isEmpty() && token.equals(alarm.getString("token",""))
                && !alarm.getBoolean("unlockTried",false)
                && alarm.edit().putBoolean("unlockTried",true).commit();
    }
    private static KeyStore keys()throws Exception{
        KeyStore ks=KeyStore.getInstance("AndroidKeyStore");ks.load(null);return ks;
    }
    static void store(SharedPreferences p,int mode,byte[] data)throws Exception{
        try{
            KeyStore ks=keys();
            SecretKey key=(SecretKey)ks.getKey(ALIAS+mode,null);
            if(key==null){
                KeyGenerator gen=KeyGenerator.getInstance("AES","AndroidKeyStore");
                gen.init(new KeyGenParameterSpec.Builder(ALIAS+mode,
                    KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build());
                key=gen.generateKey();
            }
            Cipher c=Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.ENCRYPT_MODE,key);
            String value=Base64.encodeToString(c.getIV(),Base64.NO_WRAP)+"."+
                    Base64.encodeToString(c.doFinal(data),Base64.NO_WRAP);
            p.edit().putString("wakeSecret"+mode,value).putInt("wakeMethod",mode)
                    .putBoolean("patrolUnlock",true).remove("wakeResult").remove("unlockFailures").apply();
        }finally{Arrays.fill(data,(byte)0);}
    }
    static byte[] read(SharedPreferences p,int mode)throws Exception{
        String value=p.getString("wakeSecret"+mode,"");
        int sep=value.indexOf('.');
        if(sep<=0)throw new IllegalStateException();
        Cipher c=Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.DECRYPT_MODE,keys().getKey(ALIAS+mode,null),
                new GCMParameterSpec(128,Base64.decode(value.substring(0,sep),Base64.NO_WRAP)));
        return c.doFinal(Base64.decode(value.substring(sep+1),Base64.NO_WRAP));
    }
    static void clear(SharedPreferences p,int mode){
        SharedPreferences.Editor edit=p.edit().remove("wakeSecret"+mode).remove("wakeResult");
        if(mode==mode(p))edit.putInt("wakeMethod",NONE);
        edit.apply();
        try{keys().deleteEntry(ALIAS+mode);}catch(Exception ignored){}
    }
}
