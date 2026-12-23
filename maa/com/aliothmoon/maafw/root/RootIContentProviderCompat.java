// Adapted 2026-12-21 for Delta Assistant (AGPL-3.0). MaaFwApp v0.3.0 @ 66ba63ed
// app/src/main/java/com/aliothmoon/maafw/root/RootIContentProviderCompat.java
// Use public SDK compilation, reflective API 30/31 calls and no second call after a possibly consumed invitation.
package com.aliothmoon.maafw.root;

import android.os.Build;
import android.os.Bundle;
import static com.aliothmoon.maafw.root.RootServiceBootstrapProvider.METHOD;

final class RootIContentProviderCompat {
    private RootIContentProviderCompat(){}

    static Bundle call(Object peer,int uid,String authority,String token)throws Exception{
        Class<?> api=Class.forName("android.content.IContentProvider");
        String pkg=uid==2000?"com.android.shell":null;
        if(Build.VERSION.SDK_INT>=31){
            try{return Modern.call(api,peer,uid,pkg,authority,token);}
            catch(NoSuchMethodException | LinkageError unsupported){
                // Only fall back when the signature is missing. An InvocationTargetException
                // may represent an already-consumed invitation and must not be retried.
            }
        }
        return (Bundle)api.getMethod("call",String.class,String.class,String.class,String.class,String.class,Bundle.class)
                .invoke(peer,pkg,null,authority,METHOD,token,null);
    }

    private static final class Modern {
        static Bundle call(Class<?> api,Object peer,int uid,String pkg,String authority,String token)throws Exception{
            android.content.AttributionSource source=new android.content.AttributionSource.Builder(uid).setPackageName(pkg).build();
            return (Bundle)api.getMethod("call",android.content.AttributionSource.class,String.class,
                    String.class,String.class,Bundle.class).invoke(peer,source,authority,METHOD,token,null);
        }
    }
}
