package local.delta.collector;

import android.app.Activity;
import android.content.Intent;
import android.os.*;
import android.view.*;
import android.widget.*;

/** Foreground handoff. Only the original UI process can request its own exit. */
public final class DebugRestart extends Activity implements IBinder.DeathRecipient {
    private static final int EXIT=110;
    private final Handler main=new Handler(Looper.getMainLooper());
    private Messenger sender;
    private boolean resumed,sent,dead,started,linked;
    private TextView status;

    static void open(Main owner,int background,int text){
        Messenger handoff=new Messenger(new Handler(Looper.getMainLooper(),message->{
            if(message.what==EXIT && message.sendingUid==android.os.Process.myUid() && Diagnostics.armed()){
                owner.finishForDebugRestart();
                new Handler(Looper.getMainLooper()).postDelayed(()->{
                    if(Diagnostics.armed())android.os.Process.killProcess(android.os.Process.myPid());
                },240);
            }
            return true;
        }));
        owner.startActivity(new Intent(owner,DebugRestart.class)
                .putExtra("owner",handoff).putExtra("bg",background).putExtra("ink",text)
                .addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION));
    }
    @Override protected void onCreate(Bundle state){
        super.onCreate(state);
        sender=getIntent().getParcelableExtra("owner");
        if(sender==null){finish();return;}
        int bg=getIntent().getIntExtra("bg",0xff10131b);
        getWindow().setStatusBarColor(bg);getWindow().setNavigationBarColor(bg);
        status=new TextView(this);
        status.setText("正在重启特勤处助手…");
        status.setTextSize(16);
        status.setGravity(Gravity.CENTER);
        status.setBackgroundColor(bg);
        status.setTextColor(getIntent().getIntExtra("ink",0xffffffff));
        setContentView(status);
        try{sender.getBinder().linkToDeath(this,0);linked=true;}
        catch(RemoteException gone){dead=true;}
        main.postDelayed(()->{
            if(isFinishing() || isDestroyed())return;
            if(!sender.getBinder().isBinderAlive())dead=true;
            if(!started){
                status.setText("点击重新打开特勤处助手");
                status.setOnClickListener(v->{if(!dead)sent=false;proceed();});
                if(dead)proceed();
            }
        },4500);
    }
    @Override public void binderDied(){main.post(()->{dead=true;proceed();});}
    @Override protected void onResume(){super.onResume();resumed=true;proceed();}
    @Override protected void onPause(){resumed=false;super.onPause();}
    @Override public void onWindowFocusChanged(boolean focus){super.onWindowFocusChanged(focus);if(focus)proceed();}
    private void proceed(){
        if(!resumed || !hasWindowFocus() || isFinishing() || isDestroyed() || started || sender==null)return;
        if(dead){
            started=true;
            try{
                startActivity(new Intent(this,Main.class).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP |
                        Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_NO_ANIMATION));
                finish();
            }catch(RuntimeException denied){
                started=false;status.setText("请从桌面重新打开特勤处助手");
            }
        }else if(!sent){
            sent=true;
            try{sender.send(Message.obtain(null,EXIT));}
            catch(RemoteException gone){if(!sender.getBinder().isBinderAlive()){dead=true;proceed();}}
        }
    }
    @Override protected void onDestroy(){
        main.removeCallbacksAndMessages(null);
        if(linked && !dead)try{sender.getBinder().unlinkToDeath(this,0);}catch(RuntimeException ignored){}
        super.onDestroy();
    }
}
