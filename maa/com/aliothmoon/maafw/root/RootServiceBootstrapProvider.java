// Adapted 2026-12-21 for Delta Assistant (AGPL-3.0). MaaFwApp v0.3.0 @ 66ba63ed
// app/src/main/java/com/aliothmoon/maafw/root/RootServiceBootstrapProvider.kt
// Publish the authenticated owner only. Keep the project’s one-use UID/PID claim and app identity response.
package com.aliothmoon.maafw.root;

import android.content.*;
import android.database.Cursor;
import android.net.Uri;
import android.os.Binder;
import android.os.Bundle;
import android.os.IBinder;
import android.os.Process;

/** Manifest authority is supplied by the app. This provider never publishes a screen service. */
public abstract class RootServiceBootstrapProvider extends ContentProvider {
    static final String SUFFIX=".control.compat";
    static final String METHOD="lease";
    public static final int REGISTER=IBinder.FIRST_CALL_TRANSACTION, VALID=REGISTER+1, HEALTH=REGISTER+2;
    public static final int STOP=IBinder.LAST_CALL_TRANSACTION;

    public static String ownerDescriptor(String packageName){return packageName+SUFFIX+".owner";}

    @Override public boolean onCreate(){return true;}
    @Override public final Bundle call(String method,String token,Bundle extras){
        int uid=Binder.getCallingUid(),pid=Binder.getCallingPid();
        if(!METHOD.equals(method) || token==null || token.length()!=32
                || (uid!=2000 && uid!=0) || pid<=0)throw new SecurityException();
        IBinder owner=RootServiceBootstrapRegistry.claim(token,uid,pid);
        if(owner==null)throw new SecurityException();
        Bundle result=new Bundle();
        result.putBinder("owner",owner);
        result.putInt("uid",Process.myUid());
        result.putInt("pid",Process.myPid());
        return result;
    }
    public Cursor query(Uri u,String[] p,String s,String[] v,String o){return null;}
    public Uri insert(Uri u,ContentValues c){return null;}
    public String getType(Uri u){return null;}
    public int delete(Uri u,String s,String[] v){return 0;}
    public int update(Uri u,ContentValues c,String s,String[] v){return 0;}
}
