// Adapted 2026-12-21 for Delta Assistant (AGPL-3.0). MaaFwApp v0.3.0 @ 66ba63ed
// app/src/main/java/com/aliothmoon/maafw/root/RootServiceStarter.java
// Also adapts root/RootUserService.java. Read token from stdin, use a fixed factory and verify the owner before service creation.
package com.aliothmoon.maafw.root;

import android.content.Context;
import android.os.*;
import com.aliothmoon.maafw.remote.OwnerHeartbeat;
import java.io.*;
import java.util.concurrent.atomic.AtomicBoolean;
import static com.aliothmoon.maafw.root.RootServiceBootstrapProvider.REGISTER;

/** Runs only inside the dedicated shell/rish process. No process scans or externally supplied class names. */
public final class RootServiceStarter {
    public interface Worker {
        IBinder asBinder();
        void cleanup();
    }
    public interface Factory {
        Worker create(Context app,RootServiceBootstrapClient owner,AtomicBoolean ending);
    }
    private RootServiceStarter(){}

    public static void start(String packageName,Factory factory){
        try{run(packageName,factory);}
        catch(Throwable failure){
            android.util.Log.w("DeltaControl","worker.init "+failure.getClass().getSimpleName());
        }finally{ProcessExit.fail("bootstrap ended");}
    }

    private static void run(String packageName,Factory factory)throws Exception{
        int uid=android.os.Process.myUid();
        if(uid!=2000 && uid!=0)return;
        AtomicBoolean registered=new AtomicBoolean();
        Thread limit=new Thread(()->{
            SystemClock.sleep(15000);
            if(!registered.get())ProcessExit.fail("bootstrap timeout");
        },"maa-start-limit");
        limit.setDaemon(true);
        limit.start();
        String token=new BufferedReader(new InputStreamReader(System.in,"US-ASCII")).readLine();
        if(token==null || !token.matches("[0-9a-f]{32}"))return;
        if(Looper.getMainLooper()==null)Looper.prepareMainLooper();
        Class<?> at=Class.forName("android.app.ActivityThread");
        Object thread=at.getMethod("systemMain").invoke(null);
        Context system=(Context)at.getMethod("getSystemContext").invoke(thread);
        RootServiceBootstrapClient client=RootServiceBootstrapClient.attach(system,packageName,token,uid);
        Context app=system.createPackageContext(packageName,0);
        AtomicBoolean ending=new AtomicBoolean();
        Worker service=factory.create(app,client,ending);
        if(service==null)return;
        IBinder.DeathRecipient died=()->stop(ending,service::cleanup);
        client.owner.linkToDeath(died,0);
        if(client.exchange(REGISTER,service.asBinder())==0 || ending.get())return;
        registered.set(true);
        OwnerHeartbeat.start(client.owner,ending,died::binderDied,client::ownerPresent);
        Looper.loop();
    }

    public static void stop(AtomicBoolean ending,Runnable release){
        if(!ending.compareAndSet(false,true))return;
        new Thread(()->ProcessExit.exit("owner released",release),"maa-service-close").start();
    }
}
