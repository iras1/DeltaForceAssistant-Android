package local.delta.collector;

import android.content.Context;
import java.util.Base64;
import java.util.concurrent.Executors;

/** The production root of trust belongs to the APK. No intents, preferences or downloaded keys. */
final class ResourceUpdates {
    private static final String REPOSITORY="";
    private static final String R2_DOMAIN="";
    private static final String PUBLIC_KEY_SPKI="";
    private static RecognitionResources shared;

    static synchronized RecognitionResources get(Context context){
        if(shared!=null)return shared;
        if((REPOSITORY.isEmpty() && R2_DOMAIN.isEmpty()) || PUBLIC_KEY_SPKI.isEmpty())
            return shared=RecognitionResources.offline("此安装包未配置资源更新源和公钥，使用内置资源");
        try{
            ResourceMirrors mirrors=ResourceMirrors.configured(REPOSITORY,R2_DOMAIN);
            if(mirrors==null)return shared=RecognitionResources.offline("资源更新渠道不可用，使用内置资源");
            long code=context.getPackageManager().getPackageInfo(context.getPackageName(),0).getLongVersionCode();
            ResourcePack.Verifier verifier=new ResourcePack.Verifier(Base64.getDecoder().decode(PUBLIC_KEY_SPKI),code,"stable");
            ResourceStore store=new ResourceStore(context.getNoBackupFilesDir().toPath().resolve("recognition-v2"),verifier);
            shared=new RecognitionResources(store,mirrors,
                    Executors.newFixedThreadPool(2,r->new java.lang.Thread(r,"recognition-resources")),
                    android.os.SystemClock::elapsedRealtime);
        }catch(Exception invalid){
            shared=RecognitionResources.offline("资源更新配置不可用，使用内置资源");
        }
        return shared;
    }
}
