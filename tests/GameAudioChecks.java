package local.delta.collector;
import java.util.*;
import java.util.concurrent.*;

// Only compiled in the isolated host fixture by GameAudioReplay.ps1.
public final class GameAudioChecks {
    static int checks;
    static void check(boolean ok){if(!ok)throw new AssertionError("audio check "+(checks+1));checks++;}
    static final List<AudioPlaybackConfiguration> tracks=IAudioService.live;
    static AudioPlaybackConfiguration add(int uid,int id,float v){
        AudioPlaybackConfiguration a=new AudioPlaybackConfiguration();
        a.uid=uid;a.id=id;a.volume=v;tracks.add(a);return a;
    }
    public static void main(String[] args)throws Exception{
        Context c=new Context();
        GameAudio audio=new GameAudio();
        Binder token=new Binder();
        int game=10588,clone=99910588;
        check(audio.tick(c,token,"")==-1);
        check(audio.tick(c,token,"0")==0);
        AudioPlaybackConfiguration other=add(20000,3,1),secondary=add(clone,4,1);
        check(audio.tick(c,token,"0")==0 && secondary.writes==0 && other.writes==0);
        AudioPlaybackConfiguration main=add(game,5,1),silent=add(game,6,0);
        check(audio.tick(c,token,"0")==2 && main.volume==0 && silent.writes==0);
        check(audio.tick(c,token,"0")==1);
        AudioPlaybackConfiguration next=add(game,7,1);
        check(audio.tick(c,token,"0")==1 && next.volume==0 && main.writes==1);
        check(audio.tick(c,token,"0")==1);
        main.volume=.35f;
        check(audio.tick(c,token,"0")==1 && main.volume==.35f);
        check(audio.stop(token)==1 && next.volume==1 && silent.volume==0 && main.volume==.35f);
        check(audio.stop(token)==0 && other.writes==0 && secondary.writes==0);
        check(audio.tick(c,token,"999")==0 && secondary.volume==0);
        check(audio.tick(c,token,"999")==1 && main.volume==.35f);
        check(audio.stop(new Binder())==0 && secondary.volume==0);
        token.die();check(secondary.volume==1 && silent.writes==0);
        tracks.clear();token=new Binder();
        AudioPlaybackConfiguration bad=add(game,8,1);bad.ignore=true;
        for(int i=0;i<3;i++)check(audio.tick(c,token,"0")==0);
        check(audio.tick(c,token,"0")==-1);
        check(audio.stop(token)==0 && bad.writes==1);
        tracks.clear();AudioPlaybackConfiguration paused=add(game,9,1);paused.state=3;
        check(audio.tick(c,token,"0")==0 && paused.writes==0);
        paused.state=2;audio.tick(c,token,"0");audio.tick(c,token,"0");paused.state=3;
        check(audio.stop(token)==1 && paused.volume==1);
        tracks.clear();add(-1,-1,1);
        check(audio.tick(c,token,"0")==-1);audio.stop(token);
        tracks.clear();add(game,10,1).missing=true;
        check(audio.tick(c,token,"0")==-1);audio.stop(token);
        tracks.clear();c.pm.shared=true;
        check(audio.tick(c,token,"0")==-1);c.pm.shared=false;
        Main app=new Main();RoundSound client=new RoundSound(app);
        try{
            IScreen s=new IScreen();
            client.start(s);app.timer.next();
            check(app.binds==0 && app.timer.delayed!=null);
            s.code=1;app.timer.delayed.run();app.timer.next();
            check(app.binds==0 && Toast.last.contains("单独"));
            client.stop();app.timer.next();
            check(s.stops==1 && Toast.last.contains("解除") && app.timer.delayed==null);
            s.code=-1;client.start(s);client.stop();app.timer.next();
            check(app.binds==0);
            client.start(s);app.timer.next();check(app.binds==1);
            client.start(s);check(app.binds==1);
            client.stop();check(app.unbinds==1);
            s.binder.alive=false;client.start(s);app.timer.next();check(app.binds==1);
        }finally{client.destroy();}
        System.out.println("PASS "+checks+" game audio checks");
    }
}
class Context {
    static final int BIND_AUTO_CREATE=1;
    final PackageManager pm=new PackageManager();
    PackageManager getPackageManager(){return pm;}
}
class PackageManager {
    boolean shared;
    public int getPackageUidAsUser(String name,int user){return 100000*user+10588;}
    public String[] getPackagesForUid(int uid){return shared?new String[]{"another","game"}:new String[]{"game"};}
}
class GuidePolicy {static final String GAME="game";}
interface IBinder {
    interface DeathRecipient{void binderDied();}
    boolean isBinderAlive();
    void linkToDeath(DeathRecipient d,int flags);
    boolean unlinkToDeath(DeathRecipient d,int flags);
}
class Binder implements IBinder {
    boolean alive=true;DeathRecipient d;
    public boolean isBinderAlive(){return alive;}
    public void linkToDeath(DeathRecipient d,int flags){this.d=d;}
    public boolean unlinkToDeath(DeathRecipient d,int flags){this.d=null;return true;}
    void die(){alive=false;d.binderDied();}
}
class ServiceManager {public static IBinder getService(String name){return new Binder();}}
class IAudioService {
    static List<AudioPlaybackConfiguration> live=new ArrayList<>();
    public static class Stub {public static IAudioService asInterface(IBinder b){return new IAudioService();}}
    public List<?> getActivePlaybackConfigurations(){return live;}
}
class AudioPlaybackConfiguration {
    public static final int PLAYER_STATE_STARTED=2,MUTED_BY_CLIENT_VOLUME=16;
    int state=2,id,uid,writes;float volume;
    boolean ignore,missing;
    public int getClientUid(){return uid;}
    public int getPlayerInterfaceId(){return id;}
    public int getPlayerState(){return state;}
    public int getMutedBy(){return volume==0?16:0;}
    public AudioPlaybackConfiguration getPlayerProxy(){return missing?null:this;}
    public void setVolume(float v){writes++;if(!ignore)volume=v;}
}
class Main extends Context {
    int binds,unbinds;
    final TimerQueue timer=new TimerQueue();
    boolean bindService(Intent i,ServiceConnection c,int flags){binds++;return true;}
    void unbindService(ServiceConnection c){unbinds++;}
    boolean isDestroyed(){return false;}
    void progress(String s){}
}
class TimerQueue {
    BlockingQueue<Runnable> q=new LinkedBlockingQueue<>();
    Runnable delayed;
    void post(Runnable r){q.add(r);}
    void postDelayed(Runnable r,long t){delayed=r;}
    void removeCallbacks(Runnable r){if(delayed==r)delayed=null;}
    void next()throws Exception{Runnable r=q.poll(3,TimeUnit.SECONDS);if(r==null)throw new AssertionError("no callback");r.run();}
}
class ComponentName {}
interface ServiceConnection{}
class Intent {Intent(Context c,Class<?> target){}}
class RoundAudio {}
class Toast{
    static final int LENGTH_SHORT=0;static String last="";
    static Toast makeText(Context app,String text,int len){last=text;return new Toast();}
    void show(){}
}
class DeadObjectException extends Exception {}
class IScreen{
    volatile int code,stops;
    Binder binder=new Binder();
    IBinder asBinder(){return binder;}
    int gameAudio(IBinder token,boolean enable)throws Exception{
        if(enable)return code;
        stops++;return code==1?1:0;
    }
}
