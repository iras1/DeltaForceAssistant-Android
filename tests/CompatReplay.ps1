param([Parameter(Mandatory)][string]$Jdk,[Parameter(Mandatory)][string]$Work)
$ErrorActionPreference='Stop'
$src=Join-Path $PSScriptRoot '../src/local/delta/collector'
$null=New-Item -ItemType Directory -Force -Path $Work
function Get-Excerpt([string]$name,[string]$first,[string]$last){
    $s=Get-Content "$src/$name.java" -Raw
    $a=$s.IndexOf($first)
    if($a -lt 0){throw $first}
    $b=$s.IndexOf($last,$a)
    if($b -le $a){throw $last}
    return $s.Substring($a,$b-$a)
}
$claim=Get-Excerpt CompatLink '    boolean claim(' '    final Binder owner='
$dispatch=Get-Excerpt CompatService '    @Override public boolean onTransact(' '    private static Bundle lease('
$replay=@"
package local.delta.collector;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import java.util.function.*;
public class CompatReplay {
    static class RemoteException extends Exception {}
    static class Binder {
        static int uid,pid;
        static int getCallingUid(){return uid;}
        static int getCallingPid(){return pid;}
    }
    static class IBinder {}
    static class NativeScreen{static final String CHANGED_BEFORE_INPUT="not_sent";}
    static class Parcel {
        String result;
        void writeNoException(){}
        void writeString(String s){result=s;}
        void writeInt(int n){result=""+n;}
    }
    static class CompatLink {
        final int uid=2000;
        int pid;
        final String nonce="test-session";
        final AtomicBoolean closed=new AtomicBoolean(),failed=new AtomicBoolean(),claimed=new AtomicBoolean();
        void log(String stage){}
$claim
    }

    static class CompatProvider{static final int VALID=2;}
    static class ScreenService {
        static final int FIRST_CALL_TRANSACTION=1,LAST_CALL_TRANSACTION=16777215;
        int calls;
        public boolean onTransact(int code,Parcel data,Parcel reply,int flags)throws RemoteException{calls++;return true;}
    }
    static class Child extends ScreenService {
        final int client=10123, clientPid=9090, STOP=LAST_CALL_TRANSACTION;
        final AtomicBoolean ending=new AtomicBoolean();
        boolean granted=true,dead;
        final int TRANSACTION_gesture=3,TRANSACTION_nativeGesture=19,TRANSACTION_nativeRecipeScroll=32,TRANSACTION_fillGameEditor=34;
        boolean resumed;
        int exchange(int code)throws RemoteException{if(dead)throw new RemoteException();return granted?(resumed?2:1):0;}
        final Parcel reply=new Parcel();
        void stop(){ending.set(true);}
$dispatch
        boolean request(int uid,int pid,int code){
            Binder.uid=uid;Binder.pid=pid;
            try{return onTransact(code,null,reply,0);}
            catch(RemoteException|SecurityException expected){return false;}
        }
    }
    static void check(boolean ok){if(!ok)throw new AssertionError();}
    public static void main(String[] args)throws Exception{
        Child delayed=new Child();delayed.resumed=true;
        for(int code:new int[]{3,19,32,34}){
            delayed.reply.result=null;
            check(delayed.request(10123,9090,code) && delayed.calls==0);
            check(code==34?"0".equals(delayed.reply.result):delayed.reply.result.startsWith("not_sent"));
        }
        delayed.resumed=false;
        check(delayed.request(10123,9090,3) && delayed.calls==1);
        System.out.println("PASS delayed authority: native and virtual input withheld, fresh call accepted");
        CompatLink c=new CompatLink();
        check(!c.claim(1,10,c.nonce) && !c.claim(2000,0,c.nonce) && !c.claim(2000,10,"stale"));
        check(c.claim(2000,10,c.nonce) && !c.claim(2000,11,c.nonce) && c.pid==10);
        CompatLink cancelled=new CompatLink();cancelled.closed.set(true);
        check(!cancelled.claim(2000,10,c.nonce));
        Child b=new Child();
        check(!b.request(1,9090,17) && !b.request(10123,1,17) && b.calls==0);
        check(b.request(10123,9090,17) && b.calls==1);
        b.granted=false;check(!b.request(10123,9090,18) && b.ending.get() && b.calls==1);
        b.granted=true;check(!b.request(10123,9090,18) && b.calls==1);
        Child dead=new Child();dead.dead=true;check(!dead.request(10123,9090,17) && dead.ending.get() && dead.calls==0);
        Child stop=new Child();check(stop.request(10123,9090,stop.STOP) && stop.ending.get() && stop.calls==0);
        System.out.println("PASS extracted guard: caller, nonce, stale and duplicate claims, revoke, death, stop");
    }
}
"@
[IO.File]::WriteAllText("$Work/CompatReplay.java",$replay)
& "$Jdk/bin/javac.exe" --release 8 -encoding UTF-8 -d $Work "$Work/CompatReplay.java"
if($LASTEXITCODE){throw 'compile'}
foreach($name in 'CompatReplay'){
    & "$Jdk/bin/java.exe" -cp $Work "local.delta.collector.$name"
    if($LASTEXITCODE){throw $name}
}
