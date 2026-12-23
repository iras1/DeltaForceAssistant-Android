package local.delta.collector;

import android.os.IBinder;
import java.lang.reflect.Method;

/** Used only inside the privileged service, after the assistant UID check. */
final class VendorAppOps implements HelperSetup.VendorOps {
    private static final String SELF="local.delta.collector";
    private final int uid;
    private final Object service;
    private final Method check,set;

    VendorAppOps(int uid) throws Exception {
        if(uid<android.os.Process.FIRST_APPLICATION_UID)throw new IllegalArgumentException("Expected app UID");
        this.uid=uid;
        IBinder binder=(IBinder)Class.forName("android.os.ServiceManager")
                .getMethod("getService",String.class).invoke(null,"appops");
        Class<?> api=Class.forName("com.android.internal.app.IAppOpsService");
        service=Class.forName(api.getName()+"$Stub").getMethod("asInterface",IBinder.class).invoke(null,binder);
        if(service==null)throw new IllegalStateException("AppOps unavailable");
        check=api.getMethod("checkOperation",int.class,int.class,String.class);
        set=api.getMethod("setMode",int.class,int.class,String.class,int.class);
    }
    public int check(int code)throws Exception {
        return (Integer)check.invoke(service,code,uid,SELF);
    }
    public void allow(int code)throws Exception {
        set.invoke(service,code,uid,SELF,android.app.AppOpsManager.MODE_ALLOWED);
        android.util.Log.i("DeltaHelpers","AppOps Binder setMode returned for "+code);
    }
}
