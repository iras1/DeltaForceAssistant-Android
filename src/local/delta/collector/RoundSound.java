package local.delta.collector;

import android.content.*;
import android.os.*;
import android.widget.Toast;
import java.util.concurrent.*;

/** The UI owns the round. All player queries and writes run off the task and UI threads. */
final class RoundSound {
    private final Main app;
    private final ExecutorService calls=Executors.newSingleThreadExecutor();
    private Session current;
    private boolean bound;
    private final ServiceConnection connection=new ServiceConnection(){
        public void onServiceConnected(ComponentName name,IBinder binder){}
        public void onServiceDisconnected(ComponentName name){}
    };
    RoundSound(Main app){this.app=app;}

    private final class Session implements Runnable {
        final IScreen remote;
        final IBinder token=new Binder();
        boolean announced;
        Session(IScreen remote){this.remote=remote;}
        public void run(){
            if(this!=current)return;
            calls.execute(()->{
                int result;
                try{result=remote.gameAudio(token,true);}
                catch(android.os.DeadObjectException disconnected){return;}
                catch(Exception | LinkageError unavailable){result=GameGain.UNSUPPORTED;}
                if(result==GameGain.UNSUPPORTED)release();
                final int status=result;
                app.timer.post(()->update(status));
            });
        }
        void update(int status){
            if(this!=current)return;
            if(status==GameGain.UNSUPPORTED){
                if(!remote.asBinder().isBinderAlive())return;
                try{
                    bound=app.bindService(new Intent(app,RoundAudio.class),connection,Context.BIND_AUTO_CREATE);
                }catch(RuntimeException ignored){bound=false;}
                if(!bound)app.progress("当前设备无法启用静音，继续执行任务");
                return;
            }
            if(!announced && status==GameGain.MUTED){
                announced=true;
                notice("已单独静音游戏");
            }
            app.timer.postDelayed(this,450);
        }
        int release(){
            try{return remote.gameAudio(token,false);}
            catch(Exception | LinkageError ignored){return -1;}
        }
    }
    void start(IScreen remote){
        if(current!=null && current.remote==remote)return;
        stop();
        if(remote==null)return;
        current=new Session(remote);
        current.run();
    }
    void stop(){
        Session previous=current;
        current=null;
        if(previous!=null){
            app.timer.removeCallbacks(previous);
            calls.execute(()->{
                int result=previous.release();
                if(result!=0)app.timer.post(()->{
                    if(current==null && !app.isDestroyed())
                        notice(result>0?"已解除游戏静音":"未能确认游戏声音恢复，请检查游戏音量");
                });
            });
        }
        if(bound){
            bound=false;
            try{app.unbindService(connection);}
            catch(RuntimeException ignored){notice("请检查媒体音量");}
        }
    }
    void destroy(){stop();calls.shutdown();}
    private void notice(String text){
        try{Toast.makeText(app,text,Toast.LENGTH_SHORT).show();}catch(RuntimeException ignored){}
    }
}
