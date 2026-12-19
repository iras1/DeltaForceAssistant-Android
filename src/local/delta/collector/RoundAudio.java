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
    private final Handler timer=new Handler(Looper.getMainLooper());
    private final Binder token=new Binder();
    private AudioManager audio;
    private static final int MUSIC=AudioManager.STREAM_MUSIC;
    private boolean owned;
    private final Runnable watch=new Runnable(){
        public void run(){
            if(!owned)return;
            try{
                // Never re-mute after a manual change, even if the user later mutes again.
                if(!audio.isStreamMute(MUSIC)){owned=false;return;}
            }catch(RuntimeException e){Log.w("RoundAudio","读取静音状态失败",e);}
            timer.postDelayed(this,300);
        }
    };
    private void notice(String message){
        try{Toast.makeText(this,message,Toast.LENGTH_SHORT).show();}
        catch(RuntimeException e){Log.w("RoundAudio","系统未显示提示",e);}
    }
    private void startMute(){
        if(owned)return;
        try{
            audio=getSystemService(AudioManager.class);
            if(audio==null || audio.isVolumeFixed() || audio.isStreamMute(MUSIC)
                    || audio.getStreamVolume(MUSIC)==0)return;
            audio.adjustStreamVolume(MUSIC,AudioManager.ADJUST_MUTE,0);
            owned=true;
            watch.run();
            if(owned && audio.isStreamMute(MUSIC))notice("已静音全部媒体");
        }catch(RuntimeException e){Log.w("RoundAudio","系统未允许媒体静音",e);}
    }
    private void releaseMute(){
        timer.removeCallbacks(watch);
        if(!owned)return;
        try{
            // Unmute only. Never write a saved volume index over a user's change.
            if(audio.isStreamMute(MUSIC)){
                audio.adjustStreamVolume(MUSIC,AudioManager.ADJUST_UNMUTE,0);
                if(audio.isStreamMute(MUSIC))return;
                notice("已恢复媒体声音");
            }
            owned=false;
        }catch(RuntimeException e){Log.w("RoundAudio","请检查媒体静音状态",e);}
    }
    @Override public IBinder onBind(Intent intent){startMute();return token;}
    @Override public void onRebind(Intent intent){startMute();}
    @Override public boolean onUnbind(Intent intent){releaseMute();return true;}
    @Override public void onDestroy(){releaseMute();super.onDestroy();}
}
