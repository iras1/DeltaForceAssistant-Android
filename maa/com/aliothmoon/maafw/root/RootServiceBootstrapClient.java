// Adapted 2026-12-21 for Delta Assistant (AGPL-3.0). MaaFwApp v0.3.0 @ 66ba63ed
// app/src/main/java/com/aliothmoon/maafw/root/RootServiceBootstrapClient.java
// Use reflection for Android 30+ and the local two-way owner protocol. Verify provider, package, UID and PID.
package com.aliothmoon.maafw.root;

import android.content.Context;
import android.content.pm.PackageManager;
import android.content.pm.ProviderInfo;
import android.os.*;
import java.io.IOException;
import static com.aliothmoon.maafw.root.RootServiceBootstrapProvider.*;

/** The app owner is acquired exactly once, before the worker registers its IScreen. */
public final class RootServiceBootstrapClient {
    public final int uid,pid;
    final IBinder owner;
    private final String descriptor;

    private RootServiceBootstrapClient(String packageName,int uid,int pid,IBinder owner){
        this.uid=uid;
        this.pid=pid;
        this.owner=owner;
        this.descriptor=ownerDescriptor(packageName);
    }

    static RootServiceBootstrapClient attach(Context system,String packageName,String token,int workerUid)throws Exception{
        String authority=packageName+SUFFIX;
        PackageManager pm=system.getPackageManager();
        int appUid=pm.getPackageUid(packageName,0);
        ProviderInfo provider=pm.resolveContentProvider(authority,0);
        if(provider==null || !packageName.equals(provider.packageName) || provider.applicationInfo==null
                || provider.applicationInfo.uid!=appUid)throw new SecurityException();
        Bundle result=lease(authority,token,workerUid);
        if(result==null)throw new IOException("owner unavailable");
        IBinder owner=result.getBinder("owner");
        int pid=result.getInt("pid",-1);
        if(owner==null || owner instanceof Binder || result.getInt("uid",-1)!=appUid || pid<=0)
            throw new SecurityException();
        return new RootServiceBootstrapClient(packageName,appUid,pid,owner);
    }

    private static Bundle lease(String authority,String invitation,int uid)throws Exception{
        IBinder token=new Binder();
        Class<?> amType=Class.forName("android.app.IActivityManager");
        Object am=Class.forName("android.app.ActivityManager").getMethod("getService").invoke(null);
        Object holder=amType.getMethod("getContentProviderExternal",String.class,int.class,IBinder.class,String.class)
                .invoke(am,authority,uid/100000,token,"delta-compat");
        if(holder==null)throw new IOException("provider unavailable");
        try{
            Object peer=holder.getClass().getField("provider").get(holder);
            return RootIContentProviderCompat.call(peer,uid,authority,invitation);
        }finally{
            amType.getMethod("removeContentProviderExternal",String.class,IBinder.class).invoke(am,authority,token);
        }
    }

    int exchange(int code,IBinder service)throws RemoteException{
        Parcel req=Parcel.obtain(),reply=Parcel.obtain();
        try{
            req.writeInterfaceToken(descriptor);
            if(code==REGISTER)req.writeStrongBinder(service);
            if(!owner.transact(code,req,reply,0))return 0;
            reply.readException();
            return reply.readInt();
        }finally{req.recycle();reply.recycle();}
    }

    public int validate()throws RemoteException{return exchange(VALID,null);}

    boolean ownerPresent(){
        try{return exchange(HEALTH,null)>0;}
        catch(RemoteException | RuntimeException failure){return owner.isBinderAlive();}
    }
}
