param([Parameter(Mandatory)][string]$Jdk,[Parameter(Mandatory)][string]$Work)
$ErrorActionPreference='Stop'
$null=New-Item -ItemType Directory -Force $Work
$code=Get-Content "$PSScriptRoot/../src/local/delta/collector/PatrolHandoff.java" -Raw
# Use the actual service with a deterministic clock. No Android devices or real lock data.
$body=$code.Substring($code.IndexOf('public final class PatrolHandoff')).Replace('public final class','static final class')
$fixture=@'
package local.delta.collector;
import java.util.*;
import java.util.function.BooleanSupplier;
public class HandoffReplay {
    static void check(boolean value){if(!value)throw new AssertionError();}
    static class SystemClock{static long t;static long elapsedRealtime(){return t;}}
    static class Looper{static Object getMainLooper(){return null;}}
    static class Handler{
        TreeMap<Long,Runnable> q=new TreeMap<>();
        Handler(Object o){}
        void postDelayed(Runnable r,long ms){q.put(SystemClock.t+ms,r);}
        void post(Runnable r){postDelayed(r,0);}
        void removeCallbacksAndMessages(Object o){q.clear();}
        void tick(){Map.Entry<Long,Runnable> e=q.pollFirstEntry();SystemClock.t=e.getKey();e.getValue().run();}
        void drain(){for(int i=0;i<300 && !q.isEmpty();i++)tick();check(q.isEmpty());}
    }
    static class Thread{Runnable r;Thread(Runnable job,String n){r=job;}void start(){r.run();}}
    static class Intent{
        String token;Intent(Context c,Class<?> cls){}
        Intent putExtra(String k,String t){token=t;return this;}String getStringExtra(String k){return token;}
    }
    static class Context{
        SharedPreferences getSharedPreferences(String k,int mode){return settings;}
        Object startForegroundService(Intent i){if(deny)throw new IllegalStateException();return i;}
        PowerManager getSystemService(Class<?> c){return new PowerManager();}
    }
    static class Service extends Context {
        static final int START_NOT_STICKY=1;
        IBinder onBind(Intent i){return null;}int onStartCommand(Intent i,int f,int id){return 0;}
        void onDestroy(){}void stopSelf(int... ids){}void startForeground(int id,Object n){if(deny)throw new IllegalStateException();}
    }
    static class PowerManager{
        static int PARTIAL_WAKE_LOCK;WakeLock newWakeLock(int f,String s){return new WakeLock();}
        static class WakeLock{boolean held;void acquire(long t){held=true;}boolean isHeld(){return held;}void release(){held=false;}}
    }
    static class SharedPreferences{
        boolean root,automatic;
        boolean getBoolean(String k,boolean d){return k.equals("useRoot")?root:true;}
        SharedPreferences edit(){return this;}SharedPreferences putBoolean(String k,boolean v){automatic=v;return this;}
        void apply(){}
    }
    static class Diagnostics{static void event(String e){}}
    static class GuidePolicy{static final String COMPLETE="guide";}
    static class PatrolService{
        static PatrolService notification(Object... args){return new PatrolService();}
        PatrolService setContentTitle(String t){return this;}PatrolService setContentText(String t){return this;}
        Object build(){return this;}
    }
    static class Main{static boolean deliverPatrolAlarm(Object p){if(warm)deliveries++;return warm;}}
    static class IBinder{boolean isBinderAlive(){return true;}}
    static class Shizuku{static IBinder getBinder(){return online?new IBinder():null;}}
    static class CompatLink{interface Listener{void ready(IBinder b);void lost(String reason);}}
    static class TransientControl{
        CompatLink.Listener listener;TransientControl(Context c,String s,BooleanSupplier needed,CompatLink.Listener l){listener=l;}
        void start(){starts++;if(fail)listener.lost("fail");else listener.ready(new IBinder());}
        void close(){closes++;}
    }
    static class PatrolAlarmReceiver{
        static class Pass{
            String token="a";boolean due(){return true;}Pass exclusions(Context c){return this;}
            boolean blockedNow(){return blocked;}
        }
        static Pass pending(Context c){return ticket;}
        static boolean current(Context c,Pass p){return ticket==p;}
        static boolean deferExcluded(Context c,Pass p){return blocked;}
        static boolean reserveUnlock(Context c,Pass p){return current(c,p)&&reserves++==0;}
    }
    static class WakeSecret{
        static boolean enabled(SharedPreferences p){return true;}
        static boolean automatic(SharedPreferences p){return p.automatic;}
        static int mode(SharedPreferences p){return 1;}
        static byte[] read(SharedPreferences p,int n){if(cancel)PatrolHandoff.cancelPending();return secret;}
    }
    static class PatrolWake{
        static boolean isReady(Context c){return screen;}
        static void notifyDue(Context c,Object p){}
        static void openDue(Context c,Object p){opens++;}
    }
    static class IScreen{
        static class Stub{static IScreen asInterface(IBinder b){return new IScreen();}}
        void wakeForPatrol(boolean dismiss){if(dismiss)screen=true;}
        void submitUnlock(int m,byte[] b){submits++;if(!delayed)screen=true;}
    }
    static PatrolAlarmReceiver.Pass ticket;
    static SharedPreferences settings;
    static boolean cancel,screen,blocked,online,warm,deny,delayed,fail;
    static int opens,starts,reserves,submits,deliveries,closes;
    static byte[] secret;
    static PatrolHandoff reset(){
        check(PatrolHandoff.active==null);
        ticket=new PatrolAlarmReceiver.Pass();settings=new SharedPreferences();secret=new byte[]{42};
        cancel=screen=blocked=warm=deny=delayed=fail=false;online=true;
        opens=starts=reserves=submits=deliveries=closes=0;SystemClock.t=0;
        return new PatrolHandoff();
    }
    static void start(PatrolHandoff s){s.onStartCommand(new Intent(s,null).putExtra("","a"),0,1);}
    public static void main(String[] args){
        PatrolHandoff s=reset();start(s);start(s);s.ui.drain();
        check(starts==1 && opens==1 && closes==1 && submits==0 && screen);
        s=reset();online=false;start(s);s.ui.tick();online=true;s.ui.drain();check(opens==1 && starts==1);
        s=reset();online=false;start(s);s.ui.drain();check(opens==1 && starts==0);
        s=reset();fail=true;start(s);check(opens==1 && closes==1);
        s=reset();deny=true;check(!PatrolHandoff.dispatch(s,ticket));start(s);check(opens==1 && starts==0);
        s=reset();settings.root=true;check(!PatrolHandoff.dispatch(s,ticket));
        s=reset();warm=true;start(s);check(deliveries==1 && starts==0);
        s=reset();online=false;start(s);ticket=null;s.ui.drain();check(opens==0 && starts==0);
        s=reset();online=false;start(s);blocked=true;s.ui.drain();check(opens==0 && starts==0);
        s=reset();settings.automatic=true;cancel=true;start(s);s.ui.drain();
        check(submits==0 && opens==0 && secret[0]==0 && closes==1);
        s=reset();settings.automatic=true;delayed=true;start(s);s.ui.tick();screen=true;s.ui.drain();
        check(submits==1 && opens==1 && settings.automatic && secret[0]==0);
        s=reset();settings.automatic=true;delayed=true;start(s);s.ui.drain();
        check(submits==1 && opens==1 && !settings.automatic && secret[0]==0);
        System.out.println("PASS 12 cold handoff scenarios: duplicate, delay, no server, failure, FGS denied, root, warm, stale, exclusion, cancel, delayed and failed unlock");
    }
'@
[IO.File]::WriteAllText("$Work/HandoffReplay.java",$fixture+"`n"+$body+"`n}")
& "$Jdk/bin/javac.exe" --release 8 -encoding UTF-8 -d $Work "$Work/HandoffReplay.java"
if($LASTEXITCODE){throw 'handoff compile'}
& "$Jdk/bin/java.exe" -cp $Work local.delta.collector.HandoffReplay
if($LASTEXITCODE){throw 'handoff failed'}
