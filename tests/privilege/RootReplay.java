package com.aliothmoon.maafw.privileged;

import java.nio.charset.StandardCharsets;
import java.util.*;
import static com.aliothmoon.maafw.privileged.Main.*;
import static com.aliothmoon.maafw.privileged.RemoteServiceManager.Stage.*;

public final class RootReplay {
    public static void main(String[] args){
        Main a=new Main(true);
        check(Shell.requests==1 && a.channel.stage()==ROOT_WORKER && a.channel.ui.wait==8000);
        a.fail();a.fail();a.ready();
        check(RootService.binds==1 && Shell.grant.closes==1 && Shell.grant.tasks==1 && Shell.requests==1);
        check(a.success==0 && a.channel.stage()==ROOT_SERVICE && a.channel.ui.wait==15000);
        a.timeout();RootService.legacy.onServiceConnected(null,new IBinder());
        check(a.lost==1 && a.binding==null && a.opens==0);
        Main b=new Main(true);
        b.ready();b.fail();b.ready();b.fail();
        check(RootService.binds==0 && b.success==1 && Shell.grant.closes==1 && b.lost==1);
        Main c=new Main(true);
        c.cancel();c.ready();c.fail();
        check(RootService.binds==0 && c.success==0 && Shell.grant.closes==1);
        Main d=new Main(true);Shell.grant.root=false;d.fail();
        check(RootService.binds==0 && d.lost==1 && Shell.grant.closes==1);
        Main e=new Main(true);Shell.grant.alive=false;e.fail();
        check(RootService.binds==0 && e.lost==1 && Shell.grant.closes==1);
        Main f=new Main(true);f.channel.ui.accept=false;f.fail();
        check(RootService.binds==0 && f.lost==1 && Shell.grant.closes==1);
        Main g=new Main(true);g.timeout();RootService.legacy.onServiceConnected(null,new IBinder());
        g.fail();g.ready();RootService.legacy.onServiceDisconnected(null);
        check(Shell.requests==1 && RootService.binds==1 && g.opens==1 && g.lost==1 && Shell.grant.closes==1);

        for(int i=0;i<5;i++){
            List<Runnable> grants=new ArrayList<>();
            Main late=new Main(true,grants::add);
            check(late.channel.stage()==ROOT_REQUEST && late.channel.ui.wait==32000);
            if(i==0)late.cancel();
            if(i==1)late.timeout();
            if(i==2)Shell.grant.root=false;
            if(i==3)Shell.duringRequest=late::cancel;
            if(i==4)Shell.duringRequest=late::timeout;
            Shell.EXECUTOR=Runnable::run;
            grants.get(0).run();
            check(late.opens==0 && Shell.grant.closes==(i<2?0:1) && late.lost==(i==0||i==3?0:1));
            check(Shell.requests==(i<2?0:1));
            check(RootService.binds==0 && Shizuku.attempts==0);
        }

        for(boolean root:new boolean[]{true,false}){
            for(int i=0;i<11;i++){
                Main x=new Main(root);x.ready();
                x.waitingPass=new Fake();x.sleeping=true;
                switch(i){
                    case 1:x.waitingPass.due=true;break;
                    case 2:x.busy=true;break;
                    case 3:x.live=true;break;
                    case 4:x.unlockInFlight=true;break;
                    case 5:x.closingGame=true;break;
                    case 6:x.pendingGameClose=new Object();break;
                    case 7:x.closingService=true;break;
                    case 8:x.sleeping=false;break;
                    case 9:x.waitingPass.test=true;break;
                    case 10:x.waitingPass=null;break;
                }
                x.fail();x.fail();
                check(RootService.binds==0 && x.success==1 && Shell.grant.closes==(root?1:0));
                check(x.rearm==(i<=1?1:0) && x.lost==(i<=1?0:1));
                check(x.remote==(!root&&i==0?1:0));
            }
        }
        check(RootBootstrap.workerUid(0,true)==2000);
        check(RootBootstrap.workerUid(0,false)==0);
        check(RootBootstrap.workerUid(2000,true)==2000);
        check(RootBootstrap.workerUid(1234,true)==1234);
        String path=RootBootstrap.launcher("/data/a'b","/data/test $(value).apk","test.Screen",true);
        check(path.equals("'/data/a'\\''b/libdelta_worker.so' '/data/test $(value).apk' 'test.Screen' detach"));
        check(RootBootstrap.launcher("/lib","/a","x",false).endsWith(" direct"));
        String nonce="0123456789abcdef0123456789abcdef";
        String script=new String(RootBootstrap.job(path,nonce),StandardCharsets.UTF_8);
        check(!script.split("\n")[0].contains(nonce) && script.endsWith("\n"+nonce+"\nDELTA_END\n"));
        try{RootBootstrap.job(path,nonce+"\n");throw new AssertionError();}
        catch(IllegalArgumentException expected){check(true);}
        System.out.println("PASS Root Main + Maa + SDK adapter: single transfer, late grant, timeout, legacy, 22 idle wait cases ("+Main.checks+")");
    }
}
