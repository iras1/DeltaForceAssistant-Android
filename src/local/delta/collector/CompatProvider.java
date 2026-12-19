package local.delta.collector;

import android.content.*;
import android.database.Cursor;
import android.net.Uri;
import android.os.*;
import java.util.concurrent.atomic.AtomicReference;

/** Only a live, one-use invitation can obtain the app-side lease. No service is published. */
public final class CompatProvider extends ContentProvider {
    static final String AUTH="local.delta.collector.control.compat";
    static final String OWNER=AUTH+".owner";
    static final int REGISTER=IBinder.FIRST_CALL_TRANSACTION, VALID=REGISTER+1;
    static final AtomicReference<CompatLink> active=new AtomicReference<>();
    public boolean onCreate(){return true;}
    @Override public Bundle call(String method,String nonce,Bundle extras){
        CompatLink link=active.get();
        int uid=Binder.getCallingUid(),pid=Binder.getCallingPid();
        if(link==null || !"lease".equals(method) || !link.claim(uid,pid,nonce))throw new SecurityException();
        Bundle result=new Bundle();
        result.putBinder("owner",link.owner);
        result.putInt("uid",android.os.Process.myUid());
        result.putInt("pid",android.os.Process.myPid());
        return result;
    }
    public Cursor query(Uri u,String[] p,String s,String[] v,String o){return null;}
    public Uri insert(Uri u,ContentValues c){return null;}
    public String getType(Uri u){return null;}
    public int delete(Uri u,String s,String[] v){return 0;}
    public int update(Uri u,ContentValues c,String s,String[] v){return 0;}
}
