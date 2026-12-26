param([Parameter(Mandatory)][string]$Jdk,[Parameter(Mandatory)][string]$Work)
$ErrorActionPreference='Stop'
$null=New-Item -ItemType Directory -Force $Work
$code=Get-Content "$PSScriptRoot/../src/local/delta/collector/PatrolHandoff.java" -Raw
# Use the actual service with a deterministic clock. No Android devices or real lock data.
$body=$code.Substring($code.IndexOf('public final class PatrolHandoff')).Replace('public final class','static final class')
# Keep this JDK-only entry point. Embed the production Java service/receiver/timers in the same
# fixture. The Android PowerManager implementation is exercised separately by maa-runtime.ps1.
foreach($name in 'ScheduleReceiver','ScheduleExecutionService','ScheduleAlarmManager','ScheduleRemoteTimer','ScheduleTimer'){
    $java=Get-Content "$PSScriptRoot/../maa/com/aliothmoon/maafw/schedule/$name.java" -Raw
    $start=[regex]::Match($java,'public (abstract|final) class '+$name+'\b')
    if(!$start.Success){throw "Missing production class $name"}
    $body+="`n"+($java.Substring($start.Index) -replace '^public (abstract|final) class','static $1 class')
}
$body+="`n"+(Get-Content "$PSScriptRoot/lifecycle/ScheduleChecks.java.in" -Raw)
$receiver=Get-Content "$PSScriptRoot/../src/local/delta/collector/PatrolAlarmReceiver.java" -Raw
$receiver=$receiver.Substring($receiver.IndexOf('public final class PatrolAlarmReceiver')).Replace('public final class','static final class').Replace('android.util.Log.', 'Log.')
$body+="`n"+(Get-Content "$PSScriptRoot/lifecycle/PatrolRecords.java.in" -Raw).Replace('/* production receiver */',$receiver)
$fixture=@'
package local.delta.collector;
import java.util.*;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
public class HandoffReplay {
    static void check(boolean value){if(!value)throw new AssertionError();}
    static class SystemClock{static long t;static long elapsedRealtime(){return t;}}
    static class Looper{static Object getMainLooper(){return null;}}
    static class Handler{
        TreeMap<Long,Runnable> q=new TreeMap<>();
        Handler(Object o){}
        boolean postDelayed(Runnable r,long ms){q.put(SystemClock.t+ms,r);return true;}
        boolean post(Runnable r){return postDelayed(r,0);}
        void removeCallbacks(Runnable r){q.values().removeIf(task->task==r);}
        void removeCallbacksAndMessages(Object o){q.clear();}
        void tick(){Map.Entry<Long,Runnable> e=q.pollFirstEntry();SystemClock.t=e.getKey();e.getValue().run();}
        void drain(){for(int i=0;i<300 && !q.isEmpty();i++)tick();check(q.isEmpty());}
    }
    static class Thread{Runnable r;Thread(Runnable job,String n){r=job;}void start(){r.run();}}
    static class Intent{
        static final int FLAG_RECEIVER_FOREGROUND=4;
        String token,action;int flags;Intent(Context c,Class<?> cls){}
        Intent setAction(String a){action=a;return this;}String getAction(){return action;}
        Intent addFlags(int f){flags|=f;return this;}
        Intent putExtra(String k,String t){token=t;return this;}String getStringExtra(String k){return token;}
    }
    static class Context{
        static final int MODE_PRIVATE=0;
        Object getContentResolver(){return this;}
        SharedPreferences getSharedPreferences(String k,int mode){return settings;}
        Object startForegroundService(Intent i){if(deny)throw new IllegalStateException();return i;}
        Context createPackageContext(String name,int flags){return this;}
        <T> T getSystemService(Class<T> c){return c.cast(c==PowerManager.class?power:alarms);}
    }
    static class Service extends Context {
        static final int START_NOT_STICKY=1;
        IBinder onBind(Intent i){return null;}int onStartCommand(Intent i,int f,int id){return 0;}
        static final int STOP_FOREGROUND_REMOVE=1;
        int currentStart=1,stops;boolean foreground;
        void onDestroy(){}
        boolean stopSelfResult(int id){if(id!=currentStart)return false;stops++;return true;}
        void stopForeground(int flags){check(flags==STOP_FOREGROUND_REMOVE);foreground=false;}
        void startForeground(int id,Notification n){if(deny)throw new IllegalStateException();foreground=true;}
    }
    static class PowerManager{
        boolean isInteractive(){return screen;}
        static class WakeLock{boolean held;long timeout;}
    }
    static class SharedPreferences{
        boolean root,automatic;
        Map<String,Object> values=new HashMap<>();
        boolean contains(String k){return values.containsKey(k);}
        boolean getBoolean(String k,boolean d){
            if(this==settings)return k.equals("useRoot")?root:true;
            return (boolean)values.getOrDefault(k,d);
        }
        String getString(String k,String d){return (String)values.getOrDefault(k,d);}
        int getInt(String k,int d){return (int)values.getOrDefault(k,d);}
        long getLong(String k,long d){return (long)values.getOrDefault(k,d);}
        SharedPreferences edit(){return this;}
        SharedPreferences putBoolean(String k,boolean v){if(this==settings)automatic=v;values.put(k,v);return this;}
        SharedPreferences putString(String k,String v){values.put(k,v);return this;}
        SharedPreferences putInt(String k,int v){values.put(k,v);return this;}
        SharedPreferences putLong(String k,long v){values.put(k,v);return this;}
        SharedPreferences remove(String k){values.remove(k);return this;}
        SharedPreferences clear(){values.clear();return this;}
        boolean commit(){return true;}
        void apply(){}
    }
    static class Diagnostics{static void event(String e){}}
    static class GuidePolicy{static final String COMPLETE="guide";}
    static class PatrolService{
        static int unowned;
        static int rescheduled;
        static void stopUnowned(){unowned++;}
        static void rescheduleUnowned(){rescheduled++;}
        static PatrolService notification(Object... args){return new PatrolService();}
        PatrolService setContentTitle(String t){return this;}PatrolService setContentText(String t){return this;}
        Notification build(){return new Notification();}
    }
    static class WakeGuard{
        static String token;
        static void waiting(Context c,String t){token=t;}
        static void taken(Context c){token=null;}
    }
    static class Main{static boolean deliverPatrolAlarm(Object p){if(warm)deliveries++;return warm;}}
    static class IBinder{
        interface DeathRecipient{void binderDied();}
        DeathRecipient linked;
        void linkToDeath(DeathRecipient d,int f){linked=d;}
        boolean unlinkToDeath(DeathRecipient d,int f){if(linked!=d)return false;linked=null;return true;}
        boolean isBinderAlive(){return true;}
    }
    static class Shizuku{static IBinder getBinder(){
        if(binderRefused)throw new SecurityException();
        return online?new IBinder():null;
    }}
    static class CompatLink{interface Listener{void ready(IBinder b);void lost(String reason);}}
    static class TransientControl{
        CompatLink.Listener listener;TransientControl(Context c,String s,BooleanSupplier needed,CompatLink.Listener l){listener=l;}
        void start(){starts++;lastLink=listener;if(stall)return;if(fail)listener.lost("fail");else listener.ready(new IBinder());}
        void close(){closes++;}
    }
    static class PatrolAlarmReceiver{
        static class Pass implements ScheduleReceiver.Ticket{
            String token="a";boolean due=true;
            public String token(){return token;}public boolean due(){return due;}Pass exclusions(Context c){return this;}
            boolean blockedNow(){return blocked;}
        }
        static Pass pending(Context c){return ticket;}
        static boolean matches(Context c,String token){return ticket!=null && ticket.token.equals(token);}
        static boolean current(Context c,Pass p){return ticket==p;}
        static boolean deferExcluded(Context c,Pass p){return blocked;}
        static boolean reserveUnlock(Context c,Pass p){return current(c,p)&&reserves++==0;}
    }
    static class WakeSecret{
        static int passed,failed;
        static void outcome(SharedPreferences p,boolean unlocked){if(unlocked)passed++;else failed++;}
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
        check(ScheduleExecutionService.active==null && heldLocks==0);
        stall=denyLock=binderRefused=false;lastLink=null;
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
        check(WakeSecret.passed==1 && WakeSecret.failed==0);
        s=reset();settings.automatic=true;delayed=true;start(s);s.ui.drain();
        check(submits==1 && opens==1 && settings.automatic && secret[0]==0);
        check(WakeSecret.passed==1 && WakeSecret.failed==1);
        scheduleChecks();
        PatrolRecords.run();
        System.out.println("PASS 12 cold handoff scenarios: duplicate, delay, no server, failure, FGS denied, root, warm, stale, exclusion, cancel, delayed and failed unlock");
    }
'@
[IO.File]::WriteAllText("$Work/HandoffReplay.java",$fixture+"`n"+$body+"`n}")
& "$Jdk/bin/javac.exe" --release 8 -encoding UTF-8 -d $Work "$Work/HandoffReplay.java" "$PSScriptRoot/../src/local/delta/collector/RoundLockPolicy.java"
if($LASTEXITCODE){throw 'handoff compile'}
& "$Jdk/bin/java.exe" -cp $Work local.delta.collector.HandoffReplay
if($LASTEXITCODE){throw 'handoff failed'}
