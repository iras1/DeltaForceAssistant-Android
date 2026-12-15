package local.delta.collector;

import java.io.*;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import static local.delta.collector.MarketGate.Trigger.*;

public class MarketChecks {
    static int count;
    static void check(boolean ok){if(!ok)throw new AssertionError("check "+(count+1));count++;}
    static class Fake {
        long now=1700000000000L;
        int calls;
        Exception error;
        final Path dir;
        MarketGate<String> gate;
        Fake()throws Exception{dir=Files.createTempDirectory("df-test-market-");restart();}
        void restart(){restart(Runnable::run);}
        void restart(Executor executor){
            MarketFiles<String> files=new MarketFiles<>(dir,s->s.getBytes(StandardCharsets.UTF_8),b->new String(b,StandardCharsets.UTF_8));
            gate=new MarketGate<>(files,()->now,()->{
                calls++;
                if(error!=null)throw error;
                return "v"+calls;
            },executor);
        }
        String get(MarketGate.Trigger t){
            try{
                MarketGate.Snapshot<String> s=gate.request(t).join();
                return s==null?"empty":s.value;
            }catch(CompletionException failed){return "blocked";}
        }
        void remove()throws IOException{
            try(DirectoryStream<Path> children=Files.newDirectoryStream(dir)){
                for(Path p:children)Files.delete(p);
            }
            Files.delete(dir);
        }
    }
    public static void main(String[] args)throws Exception{
        MarketGate.Launch launch=new MarketGate.Launch();
        check(launch.created(false,false)==CACHE);
        check(launch.created(true,false)==COLD);
        check(launch.foreground(false)==DEMAND);
        check(launch.created(true,false)==DEMAND);
        check(new MarketGate.Launch().created(true,true)==CACHE);
        Fake timer=new Fake();
        check(timer.get(COLD).equals("v1"));
        try{
            timer.gate.request(MANUAL).join();
            throw new AssertionError("cooldown not applied");
        }catch(CompletionException blocked){
            MarketGate.Cooldown cooldown=(MarketGate.Cooldown)blocked.getCause();
            for(int second=60;second>0;second--){
                check(timer.gate.countdown(cooldown).equals("行情刷新冷却中，"+second+" 秒后可重试"));
                timer.now+=1000;
            }
            timer.now--;
            check(timer.gate.countdown(cooldown).contains("，1 秒"));
            timer.now++;
            check(timer.gate.countdown(cooldown).isEmpty());
            timer.now+=10000;
            check(timer.gate.countdown(cooldown).isEmpty() && timer.calls==1);
        }
        timer.remove();
        Fake f=new Fake();
        check(f.get(CACHE).equals("empty") && f.calls==0);
        check(f.get(COLD).equals("v1"));
        f.now+=59999;f.restart();
        check(f.get(MANUAL).equals("blocked") && f.calls==1);
        check(f.get(COLD).equals("blocked") && f.calls==1);
        check(f.get(DEMAND).equals("v1"));
        f.now++;check(f.get(COLD).equals("v2"));
        f.now+=60000;check(f.get(MANUAL).equals("v3"));
        MarketGate.Snapshot<String> v3=f.gate.peek();
        f.now+=3599999;
        check(f.gate.usable(v3) && f.get(DEMAND).equals("v3"));
        f.now++;check(!f.gate.usable(v3));
        f.restart();
        check(f.get(CACHE).equals("v3") && !f.gate.usable(f.gate.peek()));
        check(f.get(DEMAND).equals("v4"));
        f.now+=3600000;
        f.error=new IOException("offline");
        for(int seconds:new int[]{60,300,900,900}){
            int calls=f.calls;
            check(f.get(DEMAND).equals("blocked") && f.calls==calls+1);
            f.now+=seconds*1000L-1;f.restart();
            check(f.get(COLD).equals("blocked") && f.calls==calls+1);
            check(!f.gate.usable(f.gate.peek()));
            f.now++;
        }
        f.error=null;check(f.get(DEMAND).equals("v9"));
        f.now+=60000;f.error=new IOException();
        check(f.get(MANUAL).equals("blocked") && f.calls==10);
        f.now+=60000;f.error=null;check(f.get(MANUAL).equals("v11"));
        f.now+=60000;
        f.error=new MarketGate.HttpFailure(429,"1800");
        check(f.get(MANUAL).equals("blocked"));
        f.restart();f.now+=1799999;
        check(f.get(COLD).equals("blocked") && f.calls==12);
        f.now++;f.error=null;
        check(f.get(MANUAL).equals("v13"));
        check(!f.gate.usable(v3));
        check(MarketGate.retryTime("Wed, 21 Oct 2015 07:28:00 GMT",0)==1445412480000L);
        check(MarketGate.retryTime("invalid",0)==0);
        f.now+=60000;
        f.error=new MarketGate.HttpFailure(403,null);
        check(f.get(MANUAL).equals("blocked") && !f.gate.usable(f.gate.peek()));
        f.restart();f.now+=86400000;
        check(f.get(COLD).equals("blocked") && f.calls==14);
        f.remove();

        Fake concurrent=new Fake();
        List<Runnable> queue=new ArrayList<>();
        concurrent.restart(queue::add);
        CompletableFuture<?> first=concurrent.gate.request(CACHE);
        List<CompletableFuture<MarketGate.Snapshot<String>>> waits=new ArrayList<>();
        for(int i=0;i<100;i++)waits.add(concurrent.gate.request(i%2==0?MANUAL:DEMAND));
        first.cancel(true);
        check(queue.size()==1);
        queue.remove(0).run();
        for(CompletableFuture<MarketGate.Snapshot<String>> wait:waits)check(wait.get().value.equals("v1"));
        check(concurrent.calls==1);
        concurrent.remove();
        Fake running=new Fake();
        CountDownLatch started=new CountDownLatch(1),release=new CountDownLatch(1);
        ExecutorService pool=Executors.newSingleThreadExecutor();
        try{
            MarketFiles<String> store=new MarketFiles<>(running.dir,String::getBytes,String::new);
            MarketGate<String> gate=new MarketGate<>(store,()->running.now,()->{
                running.calls++;
                started.countDown();
                if(!release.await(5,TimeUnit.SECONDS))throw new IOException("timeout");
                return "joined";
            },pool);
            CompletableFuture<?> cold=gate.request(COLD);
            check(started.await(5,TimeUnit.SECONDS));
            running.now+=70000;
            CompletableFuture<?> demand=gate.request(DEMAND);
            CompletableFuture<?> manual=gate.request(MANUAL);
            release.countDown();
            check(cold.get()==demand.get() && demand.get()==manual.get() && running.calls==1);
            check(gate.peek().fetched==running.now);
            running.now+=3599999;
            check(gate.usable(gate.peek()));
            running.now++;
            check(!gate.usable(gate.peek()));
        }finally{release.countDown();pool.shutdownNow();running.remove();}

        Fake storage=new Fake();
        Files.createDirectory(storage.dir.resolve("market-limit-v1.tmp"));
        check(storage.get(COLD).equals("blocked") && storage.calls==0);
        storage.remove();
        Fake denied=new Fake();
        denied.error=new MarketGate.HttpFailure(401,null);
        check(denied.get(COLD).equals("blocked"));
        denied.now+=86400000;
        denied.restart();
        check(denied.get(MANUAL).equals("blocked") && denied.calls==1);
        denied.remove();
        Fake crash=new Fake();
        MarketFiles<String> disk=new MarketFiles<>(crash.dir,String::getBytes,String::new);
        MarketGate<String> interrupted=new MarketGate<>(disk,()->crash.now,()->{
            crash.restart();
            check(crash.get(COLD).equals("blocked") && crash.calls==0);
            return "ok";
        },Runnable::run);
        check(interrupted.request(COLD).get().value.equals("ok"));
        crash.remove();
        System.out.println("PASS "+count+" offline market checks");
    }
}
