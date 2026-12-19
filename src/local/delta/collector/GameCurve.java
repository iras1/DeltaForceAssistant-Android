package local.delta.collector;

import android.media.AudioPlaybackConfiguration;
import android.media.VolumeShaper;
import java.lang.reflect.Method;
import java.util.concurrent.ThreadLocalRandom;

/** Optional per-player attenuation, independent of the client gain. No persistent modes. */
final class GameCurve {
    final int mutedBit;
    private final Method apply, type;
    private final int aaudio;
    private final VolumeShaper.Configuration zero, handle;
    private final VolumeShaper.Operation terminate;

    static GameCurve available(Class<?> proxy){
        try{return new GameCurve(proxy);}
        catch(Exception | LinkageError unsupported){return null;}
    }

    private GameCurve(Class<?> proxy)throws Exception{
        Class<?> playback=AudioPlaybackConfiguration.class;
        mutedBit=playback.getField("MUTED_BY_VOLUME_SHAPER").getInt(null);
        type=playback.getMethod("getPlayerType");
        aaudio=playback.getField("PLAYER_TYPE_AAUDIO").getInt(null);
        Class<VolumeShaper.Configuration> config=VolumeShaper.Configuration.class;
        apply=proxy.getMethod("applyVolumeShaper",config,VolumeShaper.Operation.class);
        // Prepare the removal operation before touching any player. Use a private id
        // for this session, never replace or reverse an existing system fade.
        int id=ThreadLocalRandom.current().nextInt(0x10000,0x40000000);
        handle=config.getConstructor(int.class).newInstance(id);
        Class<?> builder=Class.forName(VolumeShaper.Operation.class.getName()+"$Builder");
        Object end=builder.getConstructor().newInstance();
        builder.getMethod("terminate").invoke(end);
        terminate=(VolumeShaper.Operation)builder.getMethod("build").invoke(end);
        VolumeShaper.Configuration.Builder b=new VolumeShaper.Configuration.Builder();
        b.getClass().getMethod("setId",int.class).invoke(b,id);
        zero=b.setDuration(10).setCurve(new float[]{0,1},new float[]{0,0}).build();
    }

    boolean attach(Object config,Object proxy){
        try{
            // AAudio can acknowledge a shape without applying it. Start with gain there.
            if((Integer)type.invoke(config)==aaudio)return false;
            apply.invoke(proxy,zero,VolumeShaper.Operation.PLAY);
            return true;
        }catch(Exception | LinkageError unavailable){return false;}
    }
    void remove(Object proxy)throws Exception{apply.invoke(proxy,handle,terminate);}
}
