package local.delta.collector;

import android.content.Context;
import android.content.pm.PackageManager;
import android.media.AudioPlaybackConfiguration;
import android.os.IBinder;
import java.lang.reflect.Method;
import java.util.*;

/** Runs inside the existing Shizuku or Root controller. No AppOps writes. */
final class GameAudio {
    private IBinder owner;
    private IBinder.DeathRecipient death;
    private Players players;
    private GameGain gain;
    private int failures;

    synchronized int tick(Context context,IBinder token,String user){
        if(token==null || !token.isBinderAlive())return GameGain.WAIT;
        try{
            if(owner!=token){
                clear();
                // A system chooser ordinal does not identify an Android user.
                if(user.isEmpty())return GameGain.UNSUPPORTED;
                int profile=Integer.parseInt(user);
                PackageManager pm=context.getPackageManager();
                int uid=(Integer)PackageManager.class.getMethod("getPackageUidAsUser",String.class,int.class)
                        .invoke(pm,GuidePolicy.GAME,profile);
                if(uid<0 || uid/100000!=profile)return GameGain.UNSUPPORTED;
                String[] packages=pm.getPackagesForUid(uid);
                if(packages==null || packages.length!=1 || !GuidePolicy.GAME.equals(packages[0]))
                    return GameGain.UNSUPPORTED;
                Players source=new Players(uid);
                IBinder.DeathRecipient listener=()->stop(token);
                token.linkToDeath(listener,0);
                owner=token;death=listener;players=source;gain=new GameGain(uid);
            }
            int result=gain.poll(players.read());
            failures=0;
            return result;
        }catch(ReflectiveOperationException | LinkageError | SecurityException e){
            return GameGain.UNSUPPORTED;
        }catch(Exception e){
            return ++failures<3?GameGain.WAIT:GameGain.UNSUPPORTED;
        }
    }

    synchronized int stop(IBinder token){return owner==token?clear():0;}
    synchronized int clear(){
        if(owner==null)return 0;
        try{
            owner.unlinkToDeath(death,0);
        }catch(RuntimeException ignored){}
        try{return gain.restore(players::read);}
        catch(Exception | LinkageError unavailable){return -1;}
        finally{owner=null;death=null;players=null;gain=null;failures=0;}
    }

    private static final class Players {
        final int uid;
        final Object audio;
        final Method read,client,id,state,muted,proxy,set;
        final int clientVolume,started;
        final GameCurve curve;
        Players(int uid)throws Exception{
            this.uid=uid;
            IBinder binder=(IBinder)Class.forName("android.os.ServiceManager").getMethod("getService",String.class)
                    .invoke(null,"audio");
            audio=Class.forName("android.media.IAudioService$Stub").getMethod("asInterface",IBinder.class)
                    .invoke(null,binder);
            read=Class.forName("android.media.IAudioService").getMethod("getActivePlaybackConfigurations");
            Class<?> type=AudioPlaybackConfiguration.class;
            client=type.getMethod("getClientUid");
            id=type.getMethod("getPlayerInterfaceId");
            state=type.getMethod("getPlayerState");
            started=type.getField("PLAYER_STATE_STARTED").getInt(null);
            // Without a client mute flag we cannot distinguish a pre-muted player from ours.
            muted=type.getMethod("getMutedBy");
            clientVolume=type.getField("MUTED_BY_CLIENT_VOLUME").getInt(null);
            proxy=type.getMethod("getPlayerProxy");
            set=proxy.getReturnType().getMethod("setVolume",float.class);
            curve=GameCurve.available(proxy.getReturnType());
        }
        List<GameGain.Track> read()throws Exception{
            List<?> configs=(List<?>)read.invoke(audio);
            List<GameGain.Track> result=new ArrayList<>();
            boolean identified=false;
            for(Object c:configs){
                int actual=(Integer)client.invoke(c);
                if(actual>=0)identified=true;
                if(actual!=uid)continue;
                int player=(Integer)id.invoke(c);
                if(player<=0)throw new SecurityException("anonymous player");
                boolean playing=(Integer)state.invoke(c)==started;
                int flags=(Integer)muted.invoke(c);
                result.add(new GameGain.Track(){
                    public int uid(){return actual;}
                    public int id(){return player;}
                    public boolean started(){return playing;}
                    public boolean silent(){return (flags&clientVolume)!=0;}
                    public boolean shaped(){return curve!=null && (flags&curve.mutedBit)!=0;}
                    public boolean shape()throws Exception{return curve!=null && curve.attach(c,proxy.invoke(c));}
                    public void removeShape()throws Exception{curve.remove(proxy.invoke(c));}
                    public void gain(float value)throws Exception{
                        Object target=proxy.invoke(c);
                        if(target==null)throw new SecurityException("no player proxy");
                        set.invoke(target,value);
                    }
                });
            }
            if(!configs.isEmpty() && !identified)throw new SecurityException("anonymous audio");
            return result;
        }
    }
}
