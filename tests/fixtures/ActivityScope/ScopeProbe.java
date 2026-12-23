package local.delta.aa14test;

import android.content.ComponentName;
import android.content.Context;
import com.aliothmoon.maafw.remote.internal.ActivityUtils;
import com.aliothmoon.maafw.remote.internal.BoundedCommand;

/** Local adb-shell test only. Uses the installed test variant's ActivityUtils via the test class path.
 * No parameters for arbitrary packages, components, actions or application data. */
public final class ScopeProbe {
    private static final String PKG="local.delta.aa14test";
    public static void main(String[] args) throws Exception {
        if (android.os.Process.myUid()!=2000 || args.length!=2) throw new IllegalStateException();
        android.os.Looper.prepareMainLooper();
        Class<?> at=Class.forName("android.app.ActivityThread");
        Object thread=at.getMethod("systemMain").invoke(null);
        Context context=(Context)at.getMethod("getSystemContext").invoke(thread);
        int user=Integer.parseInt(args[1]);
        if(user<0)throw new IllegalArgumentException();
        ComponentName sample=new ComponentName(PKG,PKG+".Sample");
        ActivityUtils.Commands commands=(cancelled,argv)->{
            BoundedCommand.Result r=BoundedCommand.run(argv,8000,8192,cancelled);
            if(!r.success()||r.output.contains("Error:")||r.output.contains("Exception"))
                throw new IllegalStateException("fixture command failed");
            return r.output;
        };
        String result="";
        switch(args[0]){
            case "start": ActivityUtils.startApp(context,sample,user,0,()->false,commands); break;
            case "stop": result=ActivityUtils.stopApp(sample,user,commands); break;
            case "compat": result=ActivityUtils.stopPickerGame(sample,PKG,commands); break;
            default: throw new IllegalArgumentException();
        }
        if(!result.isEmpty())throw new IllegalStateException("fixture launcher could not be confirmed");
        System.out.println("SCOPE_FIXTURE_OK");
        System.exit(0);
    }
}
