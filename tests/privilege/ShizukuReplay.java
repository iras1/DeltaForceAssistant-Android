package com.aliothmoon.maafw.privileged;

import java.util.*;
import static com.aliothmoon.maafw.privileged.Main.*;
import static com.aliothmoon.maafw.privileged.RemoteServiceManager.Stage.*;

public final class ShizukuReplay {
    static Main standard(){
        Main app=new Main(false);
        check(app.channel.stage()==INDEPENDENT && app.channel.ui.wait==8000);
        app.fail();
        check(app.channel.stage()==STANDARD && app.channel.ui.wait==15000 && Shizuku.attempts==1);
        return app;
    }
    static void event(Main app,int type){
        switch(type){
            case 0: app.timeout();break;
            case 1: Shizuku.standard.onServiceDisconnected(null);break;
            case 2: Shizuku.standard.onServiceConnected(null,null);break;
            case 3: Shizuku.standard.onServiceConnected(null,new IBinder());break;
            case 4: IBinder b=new IBinder();b.alive=false;Shizuku.standard.onServiceConnected(null,b);break;
            default: throw new AssertionError();
        }
    }
    static void pairs(){
        for(int first=0;first<5;first++)for(int second=0;second<5;second++){
            Main app=standard();
            Runnable stale=app.channel.ui.timeout;
            ServiceConnection original=Shizuku.standard;
            event(app,first);
            if(first==3){check(Shizuku.attempts==1 && app.opens==1 && ShizukuManager.checks==1);continue;}
            check(Shizuku.attempts==2 && app.channel.stage()==RETRY && app.opens==0);
            stale.run();original.onServiceConnected(null,new IBinder());original.onServiceDisconnected(null);
            check(app.opens==0 && app.lost==0 && app.channel.stage()==RETRY);
            ServiceConnection retry=Shizuku.standard;
            event(app,second);
            if(first==0 && second==0){
                check(app.channel.stage()==RISH && app.opens==0 && app.lost==0);
                retry.onServiceConnected(null,new IBinder());retry.onServiceDisconnected(null);
                check(app.opens==0);
                app.ready();app.ready();
                check(app.opens==1 && app.success==1 && app.lost==0);
                app.fail();app.ready();
                check(app.opens==1 && app.lost==1 && app.channel.retired==2);
            }else{
                check(!app.channel.stages.contains(RISH) && Shizuku.attempts==2);
                check(app.opens==(second==3?1:0) && app.lost==(second==3?0:1));
            }
        }
    }
    static void permission(){
        Main app=new Main(false);
        app.permissionAction=ServiceAction.OPEN;
        app.permission.completed(11,0);
        check(app.permissionAction==ServiceAction.OPEN && app.prompts==0);
        app.permission.completed(12,0);app.permission.completed(12,0);
        check(app.permissionAction==null && app.prompts==1);
        app.permissionAction=ServiceAction.AUTHORIZE;app.permissionRequest=13;
        app.permission.completed(12,0);app.permission.completed(13,0);
        check(app.explicit==1 && app.prompts==1);
        app.permissionAction=ServiceAction.OPEN;app.permissionRequest=14;
        ShizukuManager.allowed=false;app.permission.completed(14,0);
        check(app.lost==1 && app.prompts==1 && app.permissionAction==null);
        app.permissionAction=ServiceAction.OPEN;app.permissionRequest=15;
        app.destroying=true;app.permission.completed(15,0);
        check(app.prompts==1);
    }

    static void slowCheck(){
        for(boolean cancel:new boolean[]{true,false}){
            Main app=new Main(false);
            Main.Thread.paused="maa-verify-fallback";
            app.fail();
            check(app.channel.stage()==CHECK_STANDARD && app.channel.ui.wait==3500);
            if(cancel)app.cancel();else app.timeout();
            Main.Thread.pending.run();
            check(app.lost==(cancel?0:1) && app.opens==0 && Shizuku.attempts==0);
        }
        Main app=new Main(false);
        Main.Thread.paused="maa-bind-standard";
        app.fail();
        check(app.channel.stage()==STANDARD);
        app.cancel();Main.Thread.pending.run();
        check(Shizuku.attempts==0 && app.opens==0 && app.lost==0);
    }

    static void shortLived(){
        Main main=new Main(false);
        final boolean[] valid={true};
        final int[] calls={0,0};
        CompatLink.Listener listener=new CompatLink.Listener(){
            public void ready(IBinder b){calls[0]++;}
            public void lost(String r){calls[1]++;}
            public void status(String m){}
        };
        CompatLink scan=new CompatLink(main,"catalog",false,false,()->valid[0],listener);
        scan.start();scan.worker.error("direct unsupported");scan.ui.timeout.run();
        check(calls[0]==0 && calls[1]==1 && Shizuku.attempts==1 && !scan.stages.contains(RETRY));
        CompatLink wake=new CompatLink(main,"patrol",false,false,()->valid[0],listener);
        wake.start();valid[0]=false;wake.worker.connected(new IBinder());
        check(calls[0]==0 && calls[1]==2 && Shizuku.attempts==1);
        main.ready();check(main.opens==1 && main.lost==0);
        scan.close();wake.close();
        check(main.connection!=null && main.opens==1);
    }

    public static void main(String[] args){
        permission();slowCheck();shortLived();
        Main app=new Main(false);
        Runnable stale=app.channel.ui.timeout;
        app.ready();app.ready();stale.run();
        check(app.opens==1 && app.success==1 && app.lost==0 && Shizuku.attempts==0);
        app.fail();app.fail();app.ready();
        check(app.lost==1 && app.opens==1 && Shizuku.attempts==0 && app.channel.retired==1);

        app=new Main(false);app.cancel();app.ready();app.fail();
        check(app.opens==0 && app.lost==0 && Shizuku.attempts==0);
        app=new Main(false);ShizukuManager.allowed=false;app.fail();
        check(app.opens==0 && app.lost==1 && Shizuku.attempts==0);
        app=new Main(false);Shizuku.failBind=true;app.fail();
        check(app.lost==1 && Shizuku.attempts==1 && Shizuku.removed==1 && Shizuku.cleared==1);
        app=standard();ShizukuManager.allowed=false;app.timeout();
        check(app.lost==1 && Shizuku.attempts==1 && app.opens==0);
        app=standard();app.timeout();Shizuku.server=new IBinder();app.timeout();
        check(app.lost==1 && app.opens==0 && !app.channel.stages.contains(RISH));
        app=standard();Shizuku.server=new IBinder();app.timeout();app.timeout();
        check(app.lost==1 && app.opens==0 && !app.channel.stages.contains(RISH));
        app=standard();app.timeout();app.timeout();app.timeout();app.ready();
        check(app.lost==1 && app.opens==0 && app.channel.retired==2);
        app=standard();app.timeout();app.timeout();app.cancel();app.ready();
        check(app.lost==0 && app.opens==0 && app.channel.retired==2);

        app=standard();IBinder peer=new IBinder();
        Shizuku.standard.onServiceConnected(null,peer);
        IBinder.DeathRecipient death=peer.listener;
        death.binderDied();death.binderDied();Shizuku.standard.onServiceDisconnected(null);
        check(peer.listener==null && Shizuku.attempts==1 && app.lost==1 && app.opens==1);
        check(Shizuku.removed==1 && Shizuku.cleared==1);
        pairs();
        System.out.println("PASS Main + Maa + SDK adapter: direct, 25 retry pairs, two-timeout rish, stale/death, no replay ("+Main.checks+")");
    }
}
