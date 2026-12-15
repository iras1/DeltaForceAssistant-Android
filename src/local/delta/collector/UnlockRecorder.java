package local.delta.collector;

import android.content.SharedPreferences;
import android.os.SystemClock;
import android.widget.Toast;
import java.util.Arrays;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 应用侧的手动录制流程：请求控制服务锁屏并录制真实解锁操作，
 * 回到前台或定时轮询时取回结果并加密保存。
 */
final class UnlockRecorder {
    private static final long BIND_WAIT_MS=35_000, POLL_MS=600, OVERALL_MS=150_000;
    private static final ExecutorService calls=Executors.newSingleThreadExecutor();
    private static boolean active;
    private static long startedAt;
    private static Runnable listener;
    private static String lastMessage="";

    private UnlockRecorder(){}

    static boolean recording(){return active;}
    static String lastMessage(){return lastMessage;}
    /** 唤醒解锁面板打开时注册，录制状态变化后重绘。 */
    static void listen(Runnable onChange){listener=onChange;}

    static void start(Main app){
        if(active)return;
        if(!app.canStartTask()){app.msg("请先停止任务并完成当前操作");return;}
        if(!app.controlAvailable()){app.msg("请先在首页授权 Shizuku 或 Root");return;}
        active=true;
        startedAt=SystemClock.elapsedRealtime();
        lastMessage="正在准备录制…";
        changed(app);
        if(app.service==null){
            app.bindWakeService();
            awaitService(app);
        }else begin(app);
    }

    private static void awaitService(Main app){
        app.timer.postDelayed(new Runnable(){public void run(){
            if(!active)return;
            if(app.service!=null){begin(app);return;}
            if(SystemClock.elapsedRealtime()-startedAt>BIND_WAIT_MS){finish(app,"无法连接控制服务，请重试");return;}
            app.timer.postDelayed(this,300);
        }},300);
    }

    private static void begin(Main app){
        IScreen remote=app.service;
        calls.execute(()->{
            String problem;
            try{problem=remote.startGestureRecord();}
            catch(Exception | LinkageError error){problem="录制服务不可用，请在首页重新加载服务";}
            String result=problem;
            app.runOnUiThread(()->{
                if(!active)return;
                if(result!=null && !result.isEmpty()){finish(app,result);return;}
                lastMessage="即将锁屏并自动亮屏，请像平时一样解锁一次";
                changed(app);
                schedulePoll(app);
            });
        });
    }

    private static final Runnable[] pollTask={null};
    private static void schedulePoll(Main app){
        if(pollTask[0]!=null)app.timer.removeCallbacks(pollTask[0]);
        pollTask[0]=()->poll(app);
        app.timer.postDelayed(pollTask[0],POLL_MS);
    }

    /** Main.onResume 调用：解锁回到助手后立即取结果。 */
    static void resumed(Main app){if(active)poll(app);}

    private static void poll(Main app){
        if(!active)return;
        IScreen remote=app.service;
        if(remote==null){finish(app,"服务已断开，录制未完成");return;}
        calls.execute(()->{
            String state;byte[] bytes=null;
            try{
                state=remote.gestureRecordStatus();
                if(GestureUnlock.DONE.equals(state))bytes=remote.takeGestureRecord();
            }catch(Exception | LinkageError error){state="录制服务已断开，请重试";}
            String status=state;byte[] value=bytes;
            app.runOnUiThread(()->{
                if(!active){if(value!=null)Arrays.fill(value,(byte)0);return;}
                if(GestureUnlock.RECORDING.equals(status)){
                    if(SystemClock.elapsedRealtime()-startedAt>OVERALL_MS){
                        try{remote.cancelGestureRecord();}catch(Exception ignored){}
                        finish(app,"录制超时，请重试");
                    }else schedulePoll(app);
                    return;
                }
                if(GestureUnlock.DONE.equals(status)){
                    if(value==null || value.length==0){finish(app,"没有取到录制结果，请重试");return;}
                    save(app,value);
                    return;
                }
                if(GestureUnlock.IDLE.equals(status)){finish(app,"录制已结束，未得到结果，请重试");return;}
                finish(app,status);
            });
        });
    }

    private static void save(Main app,byte[] value){
        SharedPreferences prefs=app.getPreferences(0);
        try{
            WakeSecret.store(prefs,WakeSecret.GESTURE,value);
            finish(app,"已录制并加密保存，请点「测试唤醒解锁」确认");
        }catch(Exception error){
            Arrays.fill(value,(byte)0);
            finish(app,"本机无法加密保存，请重新录制");
        }
    }

    static void cancel(Main app){
        if(!active)return;
        IScreen remote=app.service;
        if(remote!=null)calls.execute(()->{try{remote.cancelGestureRecord();}catch(Exception ignored){}});
        finish(app,"录制已取消");
    }

    private static void finish(Main app,String message){
        active=false;
        if(pollTask[0]!=null){app.timer.removeCallbacks(pollTask[0]);pollTask[0]=null;}
        lastMessage=message;
        Toast.makeText(app,message,Toast.LENGTH_LONG).show();
        changed(app);
    }

    private static void changed(Main app){
        Runnable l=listener;
        if(l!=null)l.run();
        if(app.desk!=null && app.desk.home!=null)app.desk.home.refresh();
    }
}
