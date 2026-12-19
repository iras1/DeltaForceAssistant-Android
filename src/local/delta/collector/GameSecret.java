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

final class GameSecret {
    private static final String ALIAS="local.delta.collector.game.secondary";
    private static KeyStore keys()throws Exception{
        KeyStore ks=KeyStore.getInstance("AndroidKeyStore");ks.load(null);return ks;
    }
    static void store(SharedPreferences p,byte[] data)throws Exception{
        try{
            KeyStore ks=keys();
            SecretKey key=(SecretKey)ks.getKey(ALIAS,null);
            if(key==null){
                KeyGenerator gen=KeyGenerator.getInstance("AES","AndroidKeyStore");
                gen.init(new KeyGenParameterSpec.Builder(ALIAS,
                    KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build());
                key=gen.generateKey();
            }
            Cipher c=Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.ENCRYPT_MODE,key);
            String value=Base64.encodeToString(c.getIV(),Base64.NO_WRAP)+"."+
                    Base64.encodeToString(c.doFinal(data),Base64.NO_WRAP);
            if(!p.edit().putString("sealed",value).commit())throw new java.io.IOException();

        }finally{Arrays.fill(data,(byte)0);}
    }
    static byte[] read(SharedPreferences p)throws Exception{
        String value=p.getString("sealed","");
        int sep=value.indexOf('.');
        if(sep<=0)throw new IllegalStateException();
        Cipher c=Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.DECRYPT_MODE,keys().getKey(ALIAS,null),
                new GCMParameterSpec(128,Base64.decode(value.substring(0,sep),Base64.NO_WRAP)));
        return c.doFinal(Base64.decode(value.substring(sep+1),Base64.NO_WRAP));
    }
    private static void clear(SharedPreferences p)throws Exception{
        keys().deleteEntry(ALIAS);
        if(!p.edit().clear().commit())throw new java.io.IOException();
    }

    static void show(android.app.Activity app){
        SharedPreferences p=app.getSharedPreferences("secondary_game",0);
        android.widget.EditText field=new android.widget.EditText(app);
        field.setSingleLine(true);
        field.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
        field.setSaveEnabled(false);
        field.setImportantForAutofill(android.view.View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
        field.setImportantForContentCapture(android.view.View.IMPORTANT_FOR_CONTENT_CAPTURE_NO_EXCLUDE_DESCENDANTS);
        field.setImeOptions(android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        field.setHint(p.contains("sealed")?"已保存，输入新密码可替换":"请输入游戏二级密码");
        android.app.AlertDialog dialog=new android.app.AlertDialog.Builder(app)
            .setTitle("游戏二级密码")
            .setMessage("仅在本机加密保存。补齐材料时遇到二级密码验证，助手会自动填写并确认一次。请确保当前游戏账号与密码匹配。")
            .setView(field).setPositiveButton("保存",null).setNegativeButton("取消",null)
            .setNeutralButton("清除",null).create();
        dialog.getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE);
        dialog.setOnDismissListener(d->field.getText().clear());
        dialog.show();
        dialog.getButton(-1).setOnClickListener(v->{
            if(field.length()==0){field.setError("请输入密码");return;}
            char[] chars=new char[field.length()];
            try{
                field.getText().getChars(0,chars.length,chars,0);
                store(p,SecretEncoding.encode(chars));
                dialog.dismiss();
                android.widget.Toast.makeText(app,"已加密保存",0).show();
            }catch(Exception e){field.setError("保存失败，请重新输入");}
            finally{Arrays.fill(chars,(char)0);field.getText().clear();}
        });
        dialog.getButton(-3).setOnClickListener(v->{
            try{
                clear(p);
                dialog.dismiss();
                android.widget.Toast.makeText(app,"已清除游戏二级密码",0).show();
            }catch(Exception e){field.setError("清除未完成，请重试");}
        });
    }
}
