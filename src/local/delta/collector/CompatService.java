package local.delta.collector;

import android.content.Context;
import android.os.*;
import java.io.*;
import java.util.concurrent.atomic.AtomicBoolean;

/** Same service implementation and package Context; no LoadedApk.makeApplication call. */
public final class CompatService extends ScreenService {
    static final int STOP=IBinder.LAST_CALL_TRANSACTION;
    private final int client;
    private final IBinder owner;
    private final AtomicBoolean ending=new AtomicBoolean();
    private volatile int clientPid;
    private CompatService(Context context,IBinder owner,int uid){
        super(context);this.owner=owner;client=uid;
    }
    private int exchange(int code)throws RemoteException{
        Parcel req=Parcel.obtain(),reply=Parcel.obtain();
        try{
            req.writeInterfaceToken(CompatProvider.OWNER);
            if(code==CompatProvider.REGISTER)req.writeStrongBinder(this);
            if(!owner.transact(code,req,reply,0))return 0;
            reply.readException();return reply.readInt();
        }finally{req.recycle();reply.recycle();}
    }
    private void stop(){
        if(!ending.compareAndSet(false,true))return;
        new Thread(()->{SystemClock.sleep(1200);System.exit(0);},"compat-exit").start();
        new Thread(this::destroy,"compat-close").start();
    }
    @Override public boolean onTransact(int code,Parcel data,Parcel reply,int flags)throws RemoteException{
        if(code>=FIRST_CALL_TRANSACTION && code<=LAST_CALL_TRANSACTION){
            if(Binder.getCallingUid()!=client || Binder.getCallingPid()!=clientPid || clientPid<=0)
                throw new SecurityException("controller");
            if(code==STOP){stop();return true;}
            int grant=0;
            try{if(!ending.get())grant=exchange(CompatProvider.VALID);}
            finally{if(grant==0)stop();}
            if(grant==0 || ending.get())throw new SecurityException("lease expired");
            // The service has not dispatched any input yet. Use the same
            // re-read result as a frame change if authorization had to wait.
            if(grant==2 && (code==TRANSACTION_gesture || code==TRANSACTION_nativeGesture
                    || code==TRANSACTION_nativeRecipeScroll)){
                reply.writeNoException();
                reply.writeString(NativeScreen.CHANGED_BEFORE_INPUT+" reason=authority_reconnected");
                return true;
            }
            if(grant==2 && code==TRANSACTION_fillGameEditor){
                reply.writeNoException();reply.writeInt(0);return true;
            }
        }
        return super.onTransact(code,data,reply,flags);
    }

    private static Bundle lease(String nonce,int uid)throws Exception{
        IBinder token=new Binder();
        Class<?> amType=Class.forName("android.app.IActivityManager");
        Object am=Class.forName("android.app.ActivityManager").getMethod("getService").invoke(null);
        String authority=CompatProvider.AUTH;
        Object holder=amType.getMethod("getContentProviderExternal",String.class,int.class,IBinder.class,String.class)
            .invoke(am,authority,uid/100000,token,"delta-compat");
        if(holder==null)throw new IOException("provider unavailable");
        try{
            Object peer=holder.getClass().getField("provider").get(holder);
            Class<?> api=Class.forName("android.content.IContentProvider");
            String pkg=uid==2000?"com.android.shell":null;
            if(Build.VERSION.SDK_INT>=31){
                return Modern.call(api,peer,uid,pkg,authority,nonce);
            }
            return (Bundle)api.getMethod("call",String.class,String.class,String.class,String.class,String.class,Bundle.class)
                .invoke(peer,pkg,null,authority,"lease",nonce,null);
        }finally{
            amType.getMethod("removeContentProviderExternal",String.class,IBinder.class).invoke(am,authority,token);
        }
    }
    private static final class Modern {
        static Bundle call(Class<?> api,Object peer,int uid,String pkg,String authority,String nonce)throws Exception{
            android.content.AttributionSource source=new android.content.AttributionSource.Builder(uid).setPackageName(pkg).build();
            return (Bundle)api.getMethod("call",android.content.AttributionSource.class,String.class,
                String.class,String.class,Bundle.class).invoke(peer,source,authority,"lease",nonce,null);
        }
    }
    public static void main(String[] args){
        try{run();}catch(Throwable failure){
            android.util.Log.w("DeltaControl","compat.init "+failure.getClass().getSimpleName());
        }finally{System.exit(1);}
    }
    private static void run()throws Exception{
        int uid=android.os.Process.myUid();
        if(uid!=2000 && uid!=0)return;
        AtomicBoolean registered=new AtomicBoolean();
        new Thread(()->{SystemClock.sleep(15000);if(!registered.get())System.exit(1);},"compat-start-limit").start();
        String nonce=new BufferedReader(new InputStreamReader(System.in,"US-ASCII")).readLine();
        if(nonce==null || !nonce.matches("[0-9a-f]{32}"))return;
        if(Looper.getMainLooper()==null)Looper.prepareMainLooper();
        Class<?> at=Class.forName("android.app.ActivityThread");
        Object thread=at.getMethod("systemMain").invoke(null);
        Context sys=(Context)at.getMethod("getSystemContext").invoke(thread);
        String pkg="local.delta.collector";
        int client=sys.getPackageManager().getPackageUid(pkg,0);
        android.content.pm.ProviderInfo provider=sys.getPackageManager().resolveContentProvider(CompatProvider.AUTH,0);
        if(provider==null || !pkg.equals(provider.packageName) || provider.applicationInfo.uid!=client)return;
        Bundle result=lease(nonce,uid);
        IBinder owner=result.getBinder("owner");
        if(owner==null || owner instanceof Binder || result.getInt("uid",-1)!=client)return;
        Context c=sys.createPackageContext(pkg,0);
        CompatService service=new CompatService(c,owner,client);
        service.clientPid=result.getInt("pid",-1);
        if(service.clientPid<=0)return;
        owner.linkToDeath(service::stop,0);
        if(service.exchange(CompatProvider.REGISTER)==0)return;
        registered.set(true);
        Looper.loop();
    }
}
