package local.delta.collector;

import android.os.Binder;
import android.os.IBinder;
import android.os.Parcel;
import java.lang.reflect.Proxy;

/**
 * Ask the window manager to leave the lock screen and hear whether it did.
 * Adapted from MaaFwApp 41c6c014 (AGPL-3.0), remote/internal/WakeKeyguardSupport.kt and
 * third/wrappers/WindowManager.java. Right after a wake the system may cancel the request.
 */
final class KeyguardDismissal {
    private static final String CALLBACK="com.android.internal.policy.IKeyguardDismissCallback";
    private volatile boolean interrupted;
    private final int error=code("onDismissError",0),cancelled=code("onDismissCancelled",2);
    private final Binder binder=new Binder(){
        @Override protected boolean onTransact(int code,Parcel data,Parcel reply,int flags)
                throws android.os.RemoteException {
            if(code==error || code==cancelled){interrupted=true;return true;}
            return code<IBinder.FIRST_CALL_TRANSACTION || code>IBinder.LAST_CALL_TRANSACTION
                    ?super.onTransact(code,data,reply,flags):true;
        }
    };

    private static int code(String name,int order){
        try{
            java.lang.reflect.Field field=Class.forName(CALLBACK+"$Stub").getDeclaredField("TRANSACTION_"+name);
            field.setAccessible(true);
            return field.getInt(null);
        }catch(ReflectiveOperationException | RuntimeException unknown){return IBinder.FIRST_CALL_TRANSACTION+order;}
    }

    boolean interrupted(){
        boolean result=interrupted;
        interrupted=false;
        return result;
    }

    boolean request(){
        interrupted=false;
        try{
            Class<?> type=Class.forName(CALLBACK);
            binder.attachInterface(null,CALLBACK);
            Object callback=Proxy.newProxyInstance(type.getClassLoader(),new Class<?>[]{type},(self,method,args)->{
                switch(method.getName()){
                    case "asBinder":return binder;
                    case "hashCode":return System.identityHashCode(self);
                    case "equals":return self==args[0];
                    case "toString":return "KeyguardDismissal";
                    default:return null;
                }
            });
            Object window=Class.forName("android.view.WindowManagerGlobal").getMethod("getWindowManagerService").invoke(null);
            Class.forName("android.view.IWindowManager").getMethod("dismissKeyguard",type,CharSequence.class)
                    .invoke(window,callback,null);
            return true;
        }catch(ReflectiveOperationException | RuntimeException unavailable){return false;}
    }
}