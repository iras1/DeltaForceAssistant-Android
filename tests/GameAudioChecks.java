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
        check(audio.tick(c,token,"0")==GameGain.PENDING && main.volume==0 && silent.writes==0);
        check(audio.tick(c,token,"0")==1);
        AudioPlaybackConfiguration next=add(game,7,1);
        check(audio.tick(c,token,"0")==GameGain.PENDING && next.volume==0 && main.writes==1);
        check(audio.tick(c,token,"0")==1);
        main.volume=.35f;
        check(audio.tick(c,token,"0")==GameGain.PENDING && main.volume==0 && main.writes==2);
        check(audio.tick(c,token,"0")==1);
        main.volume=.35f;
        check(audio.tick(c,token,"0")==-1 && main.writes==2);
        check(audio.stop(token)==0 && next.volume==0 && next.writes==1 && silent.volume==0 && main.volume==.35f);
        check(audio.stop(token)==0 && other.writes==0 && secondary.writes==0);
        check(audio.tick(c,token,"999")==GameGain.PENDING && secondary.volume==0);
        check(audio.tick(c,token,"999")==1 && main.volume==.35f);
        check(audio.stop(new Binder())==0 && secondary.volume==0);
        token.die();check(secondary.volume==0 && secondary.writes==1 && silent.writes==0);
        tracks.clear();token=new Binder();
        AudioPlaybackConfiguration quiet=add(game,12,0);
        check(audio.tick(c,token,"0")==2 && quiet.writes==0);
        quiet.volume=1;
        check(audio.tick(c,token,"0")==GameGain.PENDING && quiet.volume==0);
        check(audio.tick(c,token,"0")==1);
        AudioPlaybackConfiguration late=add(game,13,1);
        quiet.volume=1;
        check(audio.tick(c,token,"0")==GameGain.PENDING && late.volume==0 && quiet.volume==0);
        check(audio.stop(token)==0 && late.volume==0 && quiet.volume==0);
        tracks.clear();
        AudioPlaybackConfiguration bad=add(game,8,1);bad.ignore=true;
        for(int i=0;i<3;i++)check(audio.tick(c,token,"0")==GameGain.PENDING);
        check(audio.tick(c,token,"0")==-1);
        check(audio.stop(token)==0 && bad.writes==1);
        tracks.clear();AudioPlaybackConfiguration paused=add(game,9,1);paused.state=3;
        check(audio.tick(c,token,"0")==0 && paused.writes==0);
        paused.state=2;audio.tick(c,token,"0");audio.tick(c,token,"0");paused.state=3;
        check(audio.stop(token)==0 && paused.volume==0);
        tracks.clear();add(-1,-1,1);
        check(audio.tick(c,token,"0")==-1);audio.stop(token);
        tracks.clear();add(game,10,1).missing=true;
        check(audio.tick(c,token,"0")==-1);audio.stop(token);
        tracks.clear();c.pm.shared=true;
        check(audio.tick(c,token,"0")==-1);c.pm.shared=false;
        // Mixed OpenSL/AAudio, a pre-existing system fade and a short empty read.
        tracks.clear();
        AudioPlaybackConfiguration music=add(game,14,.34f),voice=add(game,15,1),faded=add(game,16,1);
        music.kind=1;faded.kind=1;faded.curveId=17;
        check(audio.tick(c,token,"0")==GameGain.PENDING);
        check(music.curveId!=0 && music.writes==0 && voice.volume==0 && voice.applies==0);
        check(audio.tick(c,token,"0")==1);
        tracks.remove(music);
        check(audio.tick(c,token,"0")==1);
        music.volume=.68f;tracks.add(music);
        check(audio.tick(c,token,"0")==1 && music.applies==1);
        music.failRemove=true;
        check(audio.stop(token)==0 && music.removes==0 && music.curveId!=0 && music.volume==.68f);
        check(faded.curveId==17 && faded.removes==0 && faded.writes==0);
        tracks.clear();
        AudioPlaybackConfiguration ignored=add(game,17,1);
        ignored.kind=1;ignored.skipCurve=true;
        check(audio.tick(c,token,"0")==GameGain.PENDING && ignored.writes==0);
        check(audio.tick(c,token,"0")==GameGain.PENDING && ignored.volume==0);
        check(audio.tick(c,token,"0")==1);
        check(audio.stop(token)==0 && ignored.volume==0 && ignored.removes==0);
        tracks.clear();
        AudioPlaybackConfiguration quick=add(game,18,.6f);quick.kind=1;
        check(audio.tick(c,token,"0")==GameGain.PENDING && quick.curveId!=0);
        token.die();check(quick.curveId!=0 && quick.volume==.6f);
        token=new Binder();
        tracks.clear();
        AudioPlaybackConfiguration transientTrack=add(game,19,1);
        check(audio.tick(c,token,"0")==GameGain.PENDING);
        IAudioService.failedReads=1;
        check(audio.stop(token)==0 && transientTrack.volume==0 && transientTrack.writes==1);
        check(IAudioService.failedReads==1);
        IAudioService.failedReads=0;
        check(audio.tick(c,token,"0")==GameGain.ALREADY);
        transientTrack.volume=.41f;
        check(audio.stop(token)==0 && transientTrack.volume==.41f);
        tracks.clear();
        Main app=new Main();RoundSound client=new RoundSound(app);
        try{
            IScreen s=new IScreen();
            client.start(s);app.timer.next();
            check(app.binds==0 && app.timer.delayed!=null && app.timer.delay==450);
            AudioManager.AudioPlaybackCallback callback=app.manager.callback;
            callback.onPlaybackConfigChanged(tracks);
            check(app.timer.delay==35);
            s.code=GameGain.PENDING;app.timer.delayed.run();app.timer.next();
            check(app.timer.delay==140);
            s.code=1;app.timer.delayed.run();app.timer.next();
            check(app.binds==0 && Toast.last.contains("单独") && app.timer.delay==1500);
            client.stop();s.awaitStop();
            callback.onPlaybackConfigChanged(tracks);
            check(app.manager.callback==null);
            check(s.stops==1 && Toast.last.contains("单独") && app.timer.delayed==null);
            s.code=-1;client.start(s);client.stop();app.timer.next();
            check(app.binds==0);
            client.start(s);app.timer.next();check(app.binds==1);
            client.start(s);check(app.binds==1);
            client.stop();check(app.unbinds==1);
            s.binder.alive=false;client.start(s);app.timer.next();check(app.binds==1);
            check(app.manager.callback==null);
            client.stop();
            s.dead=true;client.start(s);app.timer.next();
            check(app.manager.callback==null && app.timer.delayed==null);
            s.dead=false;s.binder.alive=true;s.code=0;app.manager=null;
            client.start(s);app.timer.next();check(app.timer.delay==450);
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
    static int missingReads,failedReads;
    public List<?> getActivePlaybackConfigurations(){
        if(failedReads>0){failedReads--;throw new IllegalStateException();}
        if(missingReads>0){missingReads--;return Collections.emptyList();}
        return live;
    }
}
class AudioPlaybackConfiguration {
    public static final int PLAYER_STATE_STARTED=2,MUTED_BY_CLIENT_VOLUME=16;
    public static final int PLAYER_TYPE_AAUDIO=13,MUTED_BY_VOLUME_SHAPER=32;
    int state=2,id,uid,writes,kind=13,curveId,applies,removes;
    boolean skipCurve,failRemove;
    public int getPlayerType(){return kind;}
    public void applyVolumeShaper(VolumeShaper.Configuration config,VolumeShaper.Operation op){
        if(op==VolumeShaper.Operation.PLAY){
            applies++;
            if(!skipCurve)curveId=config.id;
        }else{
            removes++;
            if(failRemove){failRemove=false;throw new IllegalStateException();}
            if(config.id==curveId)curveId=0;
        }
    }
    float volume;
    boolean ignore,missing;
    public int getClientUid(){return uid;}
    public int getPlayerInterfaceId(){return id;}
    public int getPlayerState(){return state;}
    public int getMutedBy(){return (volume==0?16:0)|(curveId==0?0:32);}
    public AudioPlaybackConfiguration getPlayerProxy(){return missing?null:this;}
    public void setVolume(float v){writes++;if(!ignore)volume=v;}
}
class Main extends Context {
    int binds,unbinds;
    AudioManager manager=new AudioManager();
    AudioManager getSystemService(Class<?> type){return manager;}
    final TimerQueue timer=new TimerQueue();
    boolean bindService(Intent i,ServiceConnection c,int flags){binds++;return true;}
    void unbindService(ServiceConnection c){unbinds++;}
    boolean isDestroyed(){return false;}
    void progress(String s){}
}
class TimerQueue {
    BlockingQueue<Runnable> q=new LinkedBlockingQueue<>();
    Runnable delayed;long delay;
    void post(Runnable r){q.add(r);}
    void postDelayed(Runnable r,long t){delayed=r;delay=t;}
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
class IScreen {
    final CountDownLatch stopped=new CountDownLatch(1);
    void awaitStop()throws Exception{checkStopped(stopped.await(3,TimeUnit.SECONDS));}
    void checkStopped(boolean ok){if(!ok)throw new AssertionError("no stop");}
    volatile int code,stops;boolean dead;
    Binder binder=new Binder();
    IBinder asBinder(){return binder;}
    int gameAudio(IBinder token,boolean enable)throws Exception{
        if(dead && enable)throw new DeadObjectException();
        if(enable)return code;
        stops++;stopped.countDown();return code==1?1:0;
    }
}
class VolumeShaper {
    static class Configuration {
        int id;
        public Configuration(int id){this.id=id;}
        static class Builder {
            int id;
            public Builder setId(int i){id=i;return this;}
            Builder setDuration(long ms){return this;}
            Builder setCurve(float[] x,float[] y){return this;}
            Configuration build(){return new Configuration(id);}
        }
    }
    static class Operation {
        static final Operation PLAY=new Operation();
        public static class Builder {
            public Builder(){}
            public Builder terminate(){return this;}
            public Operation build(){return new Operation();}
        }
    }
}
class AudioManager {
    abstract static class AudioPlaybackCallback {
        public abstract void onPlaybackConfigChanged(List<AudioPlaybackConfiguration> items);
    }
    AudioPlaybackCallback callback;
    void registerAudioPlaybackCallback(AudioPlaybackCallback c,TimerQueue timer){callback=c;}
    void unregisterAudioPlaybackCallback(AudioPlaybackCallback c){if(c==callback)callback=null;}
}
