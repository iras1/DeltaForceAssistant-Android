param([string]$Jdk,[string]$Work)
$ErrorActionPreference='Stop'
$null=New-Item -ItemType Directory -Force $Work
$src=Get-Content "$PSScriptRoot/../src/local/delta/collector/RoundAudio.java" -Raw
$src=$src -replace '(?m)^import android.*;', ''
$src+=@"
class Toast {
    static final int LENGTH_SHORT=0;
    static String notices="";
    static Toast makeText(Service s,String text,int length){notices+=text;return new Toast();}
    void show(){}
}
class Intent {}
interface IBinder {}
class Binder implements IBinder {}
class Log {static void w(String tag,String msg,Throwable t){}}
class Looper {static Looper getMainLooper(){return null;}}
class Handler {
    static Runnable tick;
    Handler(Looper l){}
    void postDelayed(Runnable r,int ms){tick=r;}
    void removeCallbacks(Runnable r){tick=null;}
}
class AudioManager {
    static final int STREAM_MUSIC=3,ADJUST_MUTE=-100,ADJUST_UNMUTE=100;
    boolean mute,fixed,deny;
    int index=6,writes;
    boolean isVolumeFixed(){return fixed;}
    boolean isStreamMute(int s){return mute;}
    int getStreamVolume(int s){return mute?0:index;}
    void adjustStreamVolume(int s,int d,int f){
        if(deny)throw new SecurityException();
        if(s!=3 || Math.abs(d)!=100)throw new AssertionError();
        mute=d<0;writes++;
    }
}
class Service {
    AudioManager a=new AudioManager();
    AudioManager getSystemService(Class<?> c){return a;}
    public IBinder onBind(Intent i){return null;}
    public void onRebind(Intent i){}
    public boolean onUnbind(Intent i){return false;}
    public void onDestroy(){}
}
class AudioChecks {
    static void check(boolean ok){if(!ok)throw new AssertionError();}
    public static void main(String[] args){
        for(int i=0;i<4;i++){
            RoundAudio r=new RoundAudio();
            r.a.mute=i==0;r.a.fixed=i==1;r.a.deny=i==2;if(i==3)r.a.index=0;
            r.onBind(null);r.onUnbind(null);r.onDestroy();check(r.a.writes==0 && Toast.notices.isEmpty());
        }
        RoundAudio r=new RoundAudio();
        r.onBind(null);check(r.a.mute);r.onUnbind(null);check(!r.a.mute && Handler.tick==null);
        r.onRebind(null);check(r.a.mute);r.onDestroy();check(!r.a.mute && r.a.writes==4);
        r.onBind(null);r.a.mute=false;r.a.index=9;r.onUnbind(null);
        check(r.a.index==9 && r.a.writes==5);
        r.onBind(null);r.a.mute=false;Handler.tick.run();r.a.mute=true;r.onUnbind(null);
        check(r.a.mute && r.a.writes==6 && Handler.tick==null);
        String pair="已静音全部媒体已恢复媒体声音";
        check(Toast.notices.equals(pair+pair+"已静音全部媒体已静音全部媒体"));
        System.out.println("PASS mute and restore notices");
        System.out.println("PASS pre-muted, fixed, denied, zero, unbind, rebind, destroy, manual volume and re-mute");
    }
}
"@
Set-Content "$Work/RoundAudio.java" $src
& "$Jdk/bin/javac.exe" -encoding UTF-8 -d $Work "$Work/RoundAudio.java"
if($LASTEXITCODE){throw 'compile'}
& "$Jdk/bin/java.exe" -cp $Work local.delta.collector.AudioChecks
if($LASTEXITCODE){throw 'audio regression'}
