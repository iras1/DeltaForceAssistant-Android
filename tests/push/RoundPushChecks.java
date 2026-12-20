package local.delta.collector;

import android.content.*;
import java.lang.reflect.Proxy;
import java.util.*;
import java.util.function.Consumer;

// Compile with production PatrolService, PushStore and StationStatus and android.jar.
// Only device preferences have channel switches. No legacy hook or level skip.
public class RoundPushChecks {
    static final List<PushChannel> sent=new ArrayList<>();
    static void expect(Main app,PushChannel... expected){
        sent.clear();
        PatrolService.roundCompleted(app);
        if(!sent.equals(Arrays.asList(expected)))throw new AssertionError(sent.toString());
    }
    public static void main(String[] args)throws Exception{
        Main app=new Main();
        expect(app);
        SharedPreferences settings=app.devicePrefs();
        String old="https://example.invalid/legacy";
        app.device.put("hook",old);
        PushStore.upgrade(app);
        if(!old.equals(app.device.get("hook")))throw new AssertionError("lost on unavailable keystore");
        java.security.Security.addProvider(new java.security.Provider("PushTest",1.0,"JVM only"){{
            put("KeyStore.AndroidKeyStore",TestKeys.class.getName());
        }});
        PushStore.upgrade(app);
        Object sealed=app.device.get("push.v1.AUTO");
        PushStore.upgrade(app);
        if(app.device.containsKey("hook") || sealed==null || sealed.toString().contains(old)
                || !sealed.equals(app.device.get("push.v1.AUTO"))
                || !old.equals(PushStore.read(settings,PushChannel.AUTO)[0]))throw new AssertionError("migration");
        expect(app,PushChannel.AUTO);
        app.id="other";
        expect(app);
        String second="https://example.invalid/other";
        app.other.put("hook",second);
        PushStore.upgrade(app);
        expect(app,PushChannel.AUTO);
        if(!second.equals(PushChannel.address) || app.other.containsKey("hook"))throw new AssertionError("second");
        app.id="test";
        expect(app,PushChannel.AUTO);
        if(!old.equals(PushChannel.address))throw new AssertionError("first");
        PushStore.save(settings,PushChannel.AUTO,new String[]{old},false);
        app.id="other";
        expect(app);
        app.id="test";
        PushStore.save(settings,PushChannel.EMAIL,new String[]{"smtp.example.invalid","me@example.invalid","dummy","to@example.invalid"},true);
        if(!PushStore.read(settings,PushChannel.EMAIL)[2].equals("dummy"))throw new AssertionError();
        expect(app,PushChannel.EMAIL);
        app.prefix="计划 2 · ";
        expect(app,PushChannel.EMAIL);
        app.id="new";
        PushChannel.last.accept(false);
        if(app.failed!=0)throw new AssertionError("late callback crossed profiles");
        app.id="test";
        app.runLog=new RunLog();
        PushChannel.last.accept(false);
        if(app.failed!=0)throw new AssertionError("old log");
        expect(app,PushChannel.EMAIL);
        PushChannel.last.accept(false);
        if(app.failed!=1)throw new AssertionError("missing failure");
        app.prefix="";
        app.device.put("push.v1.AUTO.on",true);
        expect(app,PushChannel.AUTO,PushChannel.EMAIL);
        app.device.put("push.v1.EMAIL.on",false);
        expect(app,PushChannel.AUTO);
        System.out.println("RoundPushChecks OK");
    }
}
class Main extends Context {
    String prefix="";
    String notificationPrefix(){PushChannel.expected=prefix;return prefix;}
    String id="test"; int failed;
    String profileId(){return id;}
    boolean isDestroyed(){return false;}
    SharedPreferences devicePrefs(){return prefs(device);}
    final Map<String,Object> device=new HashMap<>(),other=new HashMap<>();
    final Main desk=this;
    RunLog runLog=new RunLog();
    String activePackage="test";
    static final String[] DEPT={"A","B","C","D"};
    SharedPreferences prefs(Map<String,Object> map){
        return (SharedPreferences)Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class[]{SharedPreferences.class,SharedPreferences.Editor.class},(p,m,a)->{
                    String op=m.getName();
                    if(op.equals("edit"))return p;
                    if(op.equals("apply"))return null;
                    if(op.equals("contains"))return map.containsKey(a[0]);
                    if(op.equals("remove")){map.remove(a[0]);return p;}
                    if(op.startsWith("put")){map.put((String)a[0],a[1]);return p;}
                    return map.getOrDefault(a[0],a[1]);
                });
    }
    SharedPreferences getPreferences(int mode){return Profiles.prefs(this,id);}
    SharedPreferences getSharedPreferences(String name,int mode){return prefs(device);}
    int generation(){return 1;}
    void runOnUiThread(Runnable r){r.run();}
    void pushFailed(int generation,String name){failed++;}
}
class Profiles {
    static List<String> ids(Main app){return Arrays.asList("test","other");}
    static SharedPreferences prefs(Main app,String id){return app.prefs(id.equals("test")?app.device:app.other);}
}
class RunLog {int generation(){return 1;}}
enum PushChannel {

    AUTO,EMAIL;
    static Consumer<Boolean> last;
    static String expected,address;
    String title=name();
    String[] fields=new String[name().equals("EMAIL")?4:1];
    void dispatch(String[] values,String summary,Consumer<Boolean> callback){
        if(!summary.startsWith(expected+"成功完成一轮收菜") || summary.split("\n").length!=5)throw new AssertionError(summary);
        RoundPushChecks.sent.add(this);
        address=values[0];
        last=callback;
    }
}
class StationLevel {
    static final String LOCKED="未解锁";
    static int current(SharedPreferences p,int i){return 1;}
}
class RecipeAccess {
    static final String BLOCKED="blocked";
    static boolean blocked(SharedPreferences p,String pkg,int level,int i,String selected){return false;}
}
class Diagnostics {static void event(String s){}}
class Webhook {static String failureMessage(String s){return s;}}
