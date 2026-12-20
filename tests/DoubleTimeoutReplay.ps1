param([Parameter(Mandatory)][string]$Jdk,[Parameter(Mandatory)][string]$Work)
$ErrorActionPreference='Stop'
$null=New-Item -ItemType Directory -Force -Path $Work
$main=Get-Content "$PSScriptRoot/../src/local/delta/collector/Main.java" -Raw
function Get-ControlCode([string]$start,[string]$end){
    $a=$main.IndexOf($start)
    $b=$main.IndexOf($end,$a+1)
    if($a -lt 0 -or $b -le $a){throw $start}
    $main.Substring($a,$b-$a).Replace('@Override ','').Replace('android.util.Log.w','Log.w')
}
$bind=Get-ControlCode '    private void startIndependent(' '    private void saveControl('
$callbacks=Get-ControlCode '        void release(){' '    private void closeBoundGame('
$clear=Get-ControlCode '    private void cancelBindTimeout(' '    private ScreenConnection detachScreenService('
$java=@"
package local.delta.collector;
public class DoubleTimeoutReplay{
    static void check(boolean ok){if(!ok)throw new AssertionError();}
    static class IBinder{boolean alive=true;boolean isBinderAlive(){return alive;}}
    static class ComponentName{}
    static class IScreen{
        static class Stub{static IScreen asInterface(IBinder b){return b==null?null:new IScreen();}}
        IBinder asBinder(){return new IBinder();}
    }
    static class Diagnostics{
        static boolean enabled(){return false;}
        static void step(String s,String r){} static void error(String s,Throwable e){}
        static void event(String s){}static void connected(IScreen s,boolean r){}static void disconnected(IScreen s){}
    }
    static class Log{static void w(String t,String s){}}
    static class SystemClock{static long elapsedRealtime(){return 1;}}
    static class RootService{static void unbind(ScreenConnection p){}}
    static class Shizuku{
        static IBinder provider;
        static IBinder getBinder(){return provider;}
        static void bindUserService(Object a,ScreenConnection p){p.attempt();}
        static void unbindUserService(Object a,ScreenConnection p,boolean remove){}
    }
    static class CompatLink{
        static CompatLink independent(DoubleTimeoutReplay app,Listener l){return new CompatLink(app,Shizuku.provider,l);}
        boolean canFallback(){return Shizuku.provider!=null && Shizuku.provider.alive;}
        interface Listener{void ready(IBinder b);void lost(String s);}
        final DoubleTimeoutReplay app;final IBinder source;final Listener listener;
        boolean closed;
        CompatLink(DoubleTimeoutReplay a,IBinder s,Listener l){app=a;source=s;listener=l;}
        boolean available(){return !closed && source==Shizuku.provider && app.allowed;}
        void start(){app.checks++;if(available())app.compat++;else listener.lost("denied");}
        void close(){closed=true;}
    }
    static class Fake{
        Fake home=this,permissions=this;
        void postDelayed(Runnable r,long t){check(t==15000||t==32000);}
        void removeCallbacks(Runnable r){}
        void refresh(boolean b){}void connected(IScreen s){}boolean due(){return false;}
    }
    Fake timer=new Fake(),desk=timer,catalog=timer,waitingPass;
    int standard,compat,opens,errors,roots,checks,auth;
    boolean destroying,bound,pickAfterBind,searchAfterBind,lockingForTest,openAfterBind=true,allowed=true;
    String closeAfterBind;
    IScreen service; Runnable bindTimeout;ScreenConnection binding,connection;
    void launch(){opens++;}
    void progress(String x){}void msg(String x){}void saveControl(boolean root){}
    void lockAndTest(){throw new AssertionError();}void runSearch(){throw new AssertionError();}
    void chooseApp(boolean b){throw new AssertionError();}void closeBoundGame(){throw new AssertionError();}
    void planRemoteWake(){}void handlePatrolAlarm(Fake f){}
    void runOnUiThread(Runnable r){r.run();}
    boolean shizukuRunning(){return Shizuku.provider!=null;}
    boolean shizukuGranted(){auth++;return allowed;}
    void bindingFailed(ScreenConnection p,String s){
        errors++;
        if(p==binding)cancelBinding();else if(p==connection){connection=null;service=null;p.release();}
        else throw new AssertionError();
    }
$bind
$clear
    final class ScreenConnection{
        boolean root,retry,released;long connectedAt;Object args;
        IBinder firstTimeout;CompatLink compat;
        RootBootstrap<Object> rootBoot;
        void closeShell(Object session){throw new AssertionError("unexpected Root session in timeout replay");}
        ScreenConnection(boolean r,boolean again){root=r;retry=again;}
        void requestRoot(){roots++;}void attempt(){standard++;}
$callbacks
    DoubleTimeoutReplay(boolean root){Shizuku.provider=new IBinder();startBinding(new ScreenConnection(root,false));}
    DoubleTimeoutReplay(){Shizuku.provider=new IBinder();startIndependent();}
    void event(int type){
        if(type==0)bindTimeout.run();
        if(type==1)binding.onServiceDisconnected(null);
        if(type==2)binding.onServiceConnected(null,null);
        if(type==3)binding.onServiceConnected(null,new IBinder());
        if(type==4){IBinder b=new IBinder();b.alive=false;binding.onServiceConnected(null,b);}
    }
    static DoubleTimeoutReplay both(){
        DoubleTimeoutReplay a=new DoubleTimeoutReplay(false);a.event(0);a.event(0);return a;
    }
    public static void main(String[] args){
        DoubleTimeoutReplay direct=new DoubleTimeoutReplay();
        CompatLink d=direct.binding.compat;
        d.listener.ready(new IBinder());
        d.listener.ready(new IBinder());
        check(direct.opens==1 && direct.standard==0 && direct.errors==0);
        d.listener.lost("remote death");
        check(direct.opens==1 && direct.standard==0 && direct.errors==1 && d.closed);
        DoubleTimeoutReplay fallback=new DoubleTimeoutReplay();
        CompatLink f=fallback.binding.compat;
        f.listener.lost("unsupported");
        f.listener.ready(new IBinder());
        f.listener.lost("stale");
        check(fallback.standard==1 && fallback.opens==0 && f.closed);
        fallback.event(3);
        check(fallback.opens==1 && fallback.errors==0);
        DoubleTimeoutReplay cancelled=new DoubleTimeoutReplay();
        CompatLink c=cancelled.binding.compat;
        cancelled.cancelBinding();
        c.listener.ready(new IBinder()); c.listener.lost("late");
        check(cancelled.opens==0 && cancelled.standard==0 && c.closed);
        DoubleTimeoutReplay revoked=new DoubleTimeoutReplay();
        Shizuku.provider=null;
        revoked.binding.compat.listener.lost("denied");
        check(revoked.opens==0 && revoked.standard==0 && revoked.errors==1);
        System.out.println("PASS independent: single launch, no replay, unsupported fallback, stale, cancel, revoke");
        int cases=0;
        for(int first=0;first<5;first++)for(int second=0;second<5;second++){
            DoubleTimeoutReplay a=new DoubleTimeoutReplay(false);
            ScreenConnection original=a.binding;Runnable stale=a.bindTimeout;
            a.event(first);
            if(first==3){check(a.auth==0 && a.standard==1 && a.opens==1 && a.checks==0);continue;}
            check(a.standard==2 && a.compat==0);
            ScreenConnection retry=a.binding;
            stale.run();original.onServiceConnected(null,new IBinder());original.onServiceDisconnected(null);
            check(a.binding==retry && a.opens==0);
            a.event(second);cases++;
            if(first==0 && second==0){
                check(a.compat==1 && a.opens==0 && a.errors==0);
                CompatLink link=a.binding.compat;
                retry.onServiceConnected(null,new IBinder());retry.onServiceDisconnected(null);
                check(a.opens==0);
                link.listener.ready(new IBinder());link.listener.ready(new IBinder());
                check(a.opens==1 && a.standard==2 && a.compat==1);
                link.listener.lost("dead");link.listener.ready(new IBinder());
                check(a.opens==1 && a.errors==1 && link.closed);
            }else{
                check(a.compat==0 && a.checks==0 && a.standard==2);
                check(a.opens==(second==3?1:0) && a.errors==(second==3?0:1));
            }
        }
        for(int mode=0;mode<4;mode++){
            DoubleTimeoutReplay a=both();CompatLink link=a.binding.compat;
            if(mode==0)a.cancelBinding();
            if(mode==1)a.event(0);
            if(mode==2)link.listener.lost("failed");
            if(mode==3)a.allowed=false;
            link.listener.ready(new IBinder());check(a.opens==0 && link.closed && a.compat==1);
        }
        for(int mode=0;mode<3;mode++){
            DoubleTimeoutReplay a=new DoubleTimeoutReplay(false);a.event(0);
            if(mode==0)a.allowed=false;
            if(mode==1)Shizuku.provider=null;
            if(mode==2)Shizuku.provider=new IBinder();
            a.event(0);check(a.opens==0 && a.compat==0 && a.errors==1);
        }
        DoubleTimeoutReplay r=new DoubleTimeoutReplay(true);r.event(0);
        check(r.roots==1 && r.standard==0 && r.compat==0 && r.errors==1);
        DoubleTimeoutReplay ok=new DoubleTimeoutReplay(false);ok.event(3);
        ok.connection.onServiceDisconnected(null);check(ok.opens==1 && ok.standard==1 && ok.compat==0 && ok.errors==1);
        System.out.println("PASS Main extracted: first success, "+cases+" ordinary retry pairs, stale timers, dead/null/disconnect, revoke, cancel, Root, one OPEN");
    }
}
"@
[IO.File]::WriteAllText("$Work/DoubleTimeoutReplay.java",$java)
& "$Jdk/bin/javac.exe" --release 8 -encoding UTF-8 -d $Work "$Work/DoubleTimeoutReplay.java" "$PSScriptRoot/../src/local/delta/collector/RootBootstrap.java"
if($LASTEXITCODE){throw 'compile'}
& "$Jdk/bin/java.exe" -cp $Work local.delta.collector.DoubleTimeoutReplay
if($LASTEXITCODE){throw 'replay'}
