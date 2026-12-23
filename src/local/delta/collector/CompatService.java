// Delta Assistant, 2026-12-21. Local IScreen adapter for MaaFwApp @ 66ba63ed root/RootServiceStarter.java.
// Keep the 5cf4d30f caller checks and no-input-after-reconnect contract on both display paths.
package local.delta.collector;

import android.content.Context;
import android.os.*;
import java.util.concurrent.atomic.AtomicBoolean;
import com.aliothmoon.maafw.root.RootServiceBootstrapClient;
import com.aliothmoon.maafw.root.RootServiceStarter;
import static com.aliothmoon.maafw.root.RootServiceBootstrapProvider.STOP;

public final class CompatService extends ScreenService implements RootServiceStarter.Worker {
    private final int client,clientPid;
    private final RootServiceBootstrapClient owner;
    private final AtomicBoolean ending;
    private CompatService(Context context,RootServiceBootstrapClient owner,AtomicBoolean ending){
        super(context);
        this.owner=owner;
        this.ending=ending;
        client=owner.uid;
        clientPid=owner.pid;
    }
    @Override public void cleanup(){
        try{shutdownTimer();}finally{try{endLogs();}finally{closeScreen();}}
    }
    private void stop(){RootServiceStarter.stop(ending,this::cleanup);}
    @Override public void destroy(){stop();}
    @Override public boolean onTransact(int code,Parcel data,Parcel reply,int flags)throws RemoteException{
        if(code>=FIRST_CALL_TRANSACTION && code<=LAST_CALL_TRANSACTION){
            if(Binder.getCallingUid()!=client || Binder.getCallingPid()!=clientPid || clientPid<=0)
                throw new SecurityException("controller");
            if(code==STOP){stop();return true;}
            int grant=0;
            try{if(!ending.get())grant=owner.validate();}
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

    public static void main(String[] args){
        RootServiceStarter.start("local.delta.collector",CompatService::new);
    }
}
