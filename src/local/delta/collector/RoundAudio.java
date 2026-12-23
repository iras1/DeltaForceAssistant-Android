package local.delta.collector;

import android.app.Service;
import android.content.Intent;
import android.media.AudioManager;
import android.os.*;
import android.util.Log;
import android.widget.Toast;

// Only the active round binds. Android also unbinds when the UI process dies.
public final class RoundAudio extends Service {
    static final String KEY="muteMediaDuringRound";
    private final Binder token=new Binder();
    private static final int MUSIC=AudioManager.STREAM_MUSIC;
    private void notice(String message){
        try{Toast.makeText(this,message,Toast.LENGTH_SHORT).show();}
        catch(RuntimeException e){Log.w("RoundAudio","系统未显示提示",e);}
    }
    private void startMute(){
        try{
            AudioManager audio=getSystemService(AudioManager.class);
            if(audio==null || audio.isVolumeFixed() || audio.isStreamMute(MUSIC)
                    || audio.getStreamVolume(MUSIC)==0)return;
            audio.adjustStreamVolume(MUSIC,AudioManager.ADJUST_MUTE,0);
            if(audio.isStreamMute(MUSIC))notice("已静音全部媒体");
        }catch(RuntimeException e){Log.w("RoundAudio","系统未允许媒体静音",e);}
    }
    @Override public IBinder onBind(Intent intent){startMute();return token;}
    @Override public void onRebind(Intent intent){startMute();}
    @Override public boolean onUnbind(Intent intent){return true;}
}
