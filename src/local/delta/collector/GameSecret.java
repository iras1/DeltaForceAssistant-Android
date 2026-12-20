package local.delta.collector;

import android.content.SharedPreferences;
import android.widget.*;
import android.view.*;
import android.text.method.PasswordTransformationMethod;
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
    static final String ALIAS="local.delta.collector.game.secondary";
    private static KeyStore keys()throws Exception{
        KeyStore ks=KeyStore.getInstance("AndroidKeyStore");ks.load(null);return ks;
    }
    static void store(SharedPreferences p,byte[] data,String alias)throws Exception{
        try{
            KeyStore ks=keys();
            SecretKey key=(SecretKey)ks.getKey(alias,null);
            if(key==null){
                KeyGenerator gen=KeyGenerator.getInstance("AES","AndroidKeyStore");
                gen.init(new KeyGenParameterSpec.Builder(alias,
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
    static byte[] read(SharedPreferences p,String alias)throws Exception{
        String value=p.getString("sealed","");
        int sep=value.indexOf('.');
        if(sep<=0)throw new IllegalStateException();
        Cipher c=Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.DECRYPT_MODE,keys().getKey(alias,null),
                new GCMParameterSpec(128,Base64.decode(value.substring(0,sep),Base64.NO_WRAP)));
        return c.doFinal(Base64.decode(value.substring(sep+1),Base64.NO_WRAP));
    }
    private static void clear(SharedPreferences p,String alias)throws Exception{
        keys().deleteEntry(alias);
        if(!p.edit().clear().commit())throw new java.io.IOException();
    }

    static void show(Ui ui){
        Main app=ui.app;
        String alias=app.secretAlias();
        SharedPreferences p=app.profileFile("secondary_game");
        android.widget.EditText field=new android.widget.EditText(app);
        field.setSingleLine(true);
        field.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
        field.setSaveEnabled(false);
        field.setImportantForAutofill(android.view.View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
        field.setImportantForContentCapture(android.view.View.IMPORTANT_FOR_CONTENT_CAPTURE_NO_EXCLUDE_DESCENDANTS);
        field.setImeOptions(android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        boolean enabled=p.contains("sealed");
        FeedbackCard card=new FeedbackCard(ui,"lock","设置二级密码",
                "密码仅在本机加密保存\nBeta版，如无法使用请反馈并等待更新",false);
        android.app.Dialog dialog=card.dialog;
        dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        ui.gap(card.body,18);
        LinearLayout pill=ui.row(card.body);
        pill.setBackground(ui.shape(ui.soft,100));
        pill.setPadding(ui.d(18),ui.d(2),ui.d(2),ui.d(2));
        field.setBackground(null);
        field.setPadding(0,ui.d(8),0,ui.d(8));
        field.setMinHeight(ui.d(48));
        field.setGravity(Gravity.CENTER_VERTICAL|Gravity.START);
        field.setHint("输入密码");
        field.setHintTextColor(ui.muted);
        field.setTextColor(ui.ink);
        field.setTextSize(14);
        field.setLongClickable(true);
        field.setTransformationMethod(PasswordTransformationMethod.getInstance());
        pill.addView(field,new LinearLayout.LayoutParams(0,-2,1));
        ImageButton eye=new ImageButton(app);
        eye.setImageDrawable(ui.icon("eye_off",21,ui.muted));
        eye.setContentDescription("显示密码");
        eye.setScaleType(ImageView.ScaleType.CENTER);
        eye.setPadding(0,0,0,0);
        ui.press(eye,ui.soft,24);
        pill.addView(eye,ui.d(48),ui.d(48));
        eye.setOnClickListener(v->{
            int start=field.getSelectionStart(),end=field.getSelectionEnd();
            boolean show=field.getTransformationMethod() instanceof PasswordTransformationMethod;
            field.setTransformationMethod(show?null:PasswordTransformationMethod.getInstance());
            if(start>=0 && end>=0)field.setSelection(start,end);
            eye.setImageDrawable(ui.icon(show?"eye":"eye_off",21,show?ui.accent:ui.muted));
            eye.setContentDescription(show?"隐藏密码":"显示密码");
        });
        dialog.setOnDismissListener(d->field.getText().clear());
        card.saveAction(()->{
            char[] chars=new char[field.length()];
            boolean disable=chars.length==0;
            try{
                if(disable){
                    if(enabled)clear(p,alias);
                }else{
                    field.getText().getChars(0,chars.length,chars,0);
                    if(Profiles.ids(app).size()>1 && !Profiles.bindCurrent(app,ui.prefs))
                        throw new IllegalStateException("请先核实分身入口");
                    store(p,SecretEncoding.encode(chars),alias);
                }
                dialog.dismiss();
                android.widget.Toast.makeText(app,disable?"已关闭二级密码自动填写":"已保存并开启自动填写",0).show();
            }catch(Exception e){
                field.setError(disable?"清除未完成，请重试":"保存失败，请重试");
            }finally{Arrays.fill(chars,(char)0);}
        });
        card.show();
    }
}
