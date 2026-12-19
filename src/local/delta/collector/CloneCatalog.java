package local.delta.collector;

import android.content.*;
import android.os.IBinder;
import android.os.SystemClock;
import rikka.shizuku.Shizuku;
import java.util.*;
import java.util.concurrent.ThreadLocalRandom;

/** UI-thread lifetime. Never requests permission or enables the normal controller. */
final class CloneCatalog {
    private final Main app;
    private Query current;
    private long lastScan;
    private String[] entries;
    private int revision;
    private final Shizuku.OnBinderReceivedListener ready=()->refresh(false);

    CloneCatalog(Main app){this.app=app;}
    void start(){Shizuku.addBinderReceivedListenerSticky(ready);}
    void close(){
        Shizuku.removeBinderReceivedListener(ready);
        if(current!=null)current.finish(null);
    }
    int revision(){return revision;}
    boolean missing(String value){
        return entries!=null&&!Pinky.user(value).isEmpty()&&!Arrays.asList(entries).contains(value);
    }
    boolean known(){return entries!=null;}
    boolean scanning(){return current!=null;}
    void update(String[] result){
        if(result!=null){
            entries=result;
            revision++;
            lastScan=SystemClock.elapsedRealtime();
        }
    }

    void refresh(boolean force){
        if(!app.catalogVisible()||app.live||app.busy||app.taskActive()||app.serviceTransitioning())return;
        if(current!=null||(!force&&lastScan!=0&&SystemClock.elapsedRealtime()-lastScan<3000))return;
        if(app.service==null&&(app.usingRoot()||!app.shizukuGranted()))return;
        android.util.Log.i("DeltaControl","catalog scan");
        current=new Query();
        current.begin(app.service);
    }

    // Only the selected package is shown. Keep the actual component@user as the key.
    List<String> rows(String primary){
        TreeMap<Integer,String> sorted=new TreeMap<>();
        if(primary==null||primary.indexOf('/')<=0)return Collections.emptyList();
        String prefix=primary.substring(0,primary.indexOf('/')+1);
        sorted.put(0,primary);
        if(entries!=null)for(String e:entries){
            if(e==null||!e.startsWith(prefix))continue;
            try{
                int user=Integer.parseInt(Pinky.user(e));
                if(user>0)sorted.putIfAbsent(user,e);
            }catch(NumberFormatException ignored){}
        }
        return new ArrayList<>(sorted.values());
    }

    private final class Query implements ServiceConnection {
        private Shizuku.UserServiceArgs args;
        private final Runnable timeout=()->finish(null);
        void begin(IScreen connected){
            app.timer.postDelayed(timeout,10000);
            if(connected!=null){read(connected);return;}
            try{
                args=new Shizuku.UserServiceArgs(new ComponentName(app,ScreenService.class))
                        .daemon(false).processNameSuffix("catalog")
                        .version(ThreadLocalRandom.current().nextInt(1,Integer.MAX_VALUE))
                        .tag("catalog-"+UUID.randomUUID());
                Shizuku.bindUserService(args,this);
            }catch(RuntimeException unavailable){finish(null);}
        }
        @Override public void onServiceConnected(ComponentName name,IBinder binder){
            app.runOnUiThread(()->{if(current==this)read(IScreen.Stub.asInterface(binder));});
        }
        @Override public void onServiceDisconnected(ComponentName name){
            app.runOnUiThread(()->finish(null));
        }
        void read(IScreen remote){
            app.worker.execute(()->{
                String[] result=null;
                try{result=remote.cloneLaunchers();}catch(Exception ignored){}
                String[] rows=result;
                app.runOnUiThread(()->finish(rows));
            });
        }
        void finish(String[] result){
            if(current!=this)return;
            current=null;
            app.timer.removeCallbacks(timeout);
            if(args!=null){
                try{Shizuku.unbindUserService(args,this,true);}catch(RuntimeException ignored){}
                try{Shizuku.unbindUserService(args,this,false);}catch(RuntimeException ignored){}
            }
            update(result);
            if(app.catalogVisible())app.desk.home.refresh();
        }
    }
}
