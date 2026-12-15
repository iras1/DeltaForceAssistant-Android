package local.delta.collector;

import java.io.*;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.concurrent.*;
import java.util.function.LongSupplier;

/** One process-wide request, with durable start reservations independent of the snapshot. */
final class MarketGate<T> {
    static final long MINUTE=60000L, TTL=60*MINUTE;
    enum Trigger { CACHE, DEMAND, COLD, MANUAL }
    static final class Launch {
        private boolean opened;
        Trigger created(boolean launcher,boolean recreated){
            if(recreated){opened=true;return Trigger.CACHE;}
            if(!launcher)return Trigger.CACHE;
            return foreground(true);
        }
        Trigger foreground(boolean launcher){
            if(launcher && !opened){opened=true;return Trigger.COLD;}
            return Trigger.DEMAND;
        }
    }
    static final class Cooldown extends IOException {
        final long until;
        Cooldown(long until,long now){
            super(message(until,now));
            this.until=until;
        }
        static String message(long until,long now){
            if(now>=until)return "";
            return "行情刷新冷却中，"+((until-now-1)/1000+1)+" 秒后可重试";
        }
    }
    String countdown(Cooldown cooldown){
        return Cooldown.message(cooldown.until,clock.getAsLong());
    }
    static final class HttpFailure extends IOException {
        final int status;
        final String retry;
        HttpFailure(int status,String retry){
            super("HTTP "+status);
            this.status=status;
            this.retry=retry;
        }
    }
    static final class Snapshot<V> {
        final V value;
        final long fetched;
        Snapshot(V value,long fetched){this.value=value;this.fetched=fetched;}
        boolean fresh(long now){return now>=fetched && now-fetched<TTL;}
    }
    static final class Limit {
        final long until;
        final int failures;
        final boolean paused;
        Limit(long until,int failures,boolean paused){
            this.until=until;this.failures=failures;this.paused=paused;
        }
    }
    interface Store<V> {
        Limit readLimit()throws IOException;
        void saveLimit(Limit limit)throws IOException;
        Snapshot<V> readSnapshot()throws Exception;
        void saveSnapshot(Snapshot<V> data)throws IOException;
    }
    private final Store<T> store;
    private final LongSupplier clock;
    private final Callable<T> download;
    private final Executor executor;
    private volatile Snapshot<T> snapshot;
    private volatile Limit limit;
    private boolean loaded;
    private CompletableFuture<Snapshot<T>> flight;
    private Trigger pending;

    MarketGate(Store<T> store,LongSupplier clock,Callable<T> download,Executor executor){
        this.store=store;this.clock=clock;this.download=download;this.executor=executor;
    }
    Snapshot<T> peek(){return snapshot;}
    boolean usable(Snapshot<T> data){
        return data!=null && data==snapshot && data.fresh(clock.getAsLong()) && limit!=null && !limit.paused;
    }
    synchronized CompletableFuture<Snapshot<T>> request(Trigger trigger){
        if(flight==null || flight.isDone()){
            pending=trigger;
            flight=CompletableFuture.supplyAsync(()->{
                try{return resolve();}
                catch(Exception e){throw new CompletionException(e);}
            },executor);
        }else if(pending!=null && trigger.ordinal()>pending.ordinal())pending=trigger;
        return flight.thenApply(data->data);
    }
    private Snapshot<T> resolve()throws Exception{
        if(limit==null)limit=store.readLimit();
        if(!loaded){
            try{snapshot=store.readSnapshot();}catch(Exception corrupt){snapshot=null;}
            loaded=true;
        }
        synchronized(this){
            if(pending==Trigger.CACHE || (pending==Trigger.DEMAND && usable(snapshot))){
                flight=null;
                return snapshot;
            }
            pending=null;
        }
        long now=clock.getAsLong();
        if(limit.paused)throw new IOException("站点拒绝访问，已暂停行情请求");
        if(now<limit.until)throw new Cooldown(limit.until,now);

        // Fail closed if the reservation cannot be written before network I/O.
        Limit reserved=new Limit(now+MINUTE,limit.failures,false);
        store.saveLimit(reserved);
        limit=reserved;
        Snapshot<T> result;
        try{
            T value=download.call();
            if(value==null)throw new IOException("行情为空");
            result=new Snapshot<>(value,clock.getAsLong());
            store.saveSnapshot(result);
        }catch(Exception failure){
            int n=Math.min(3,reserved.failures+1);
            long end=clock.getAsLong();
            long until=Math.max(reserved.until,end+(n==1?1:n==2?5:15)*MINUTE);
            boolean paused=false;
            if(failure instanceof HttpFailure){
                HttpFailure http=(HttpFailure)failure;
                paused=http.status==401 || http.status==403;
                until=Math.max(until,retryTime(http.retry,end));
            }
            limit=new Limit(until,n,paused);
            store.saveLimit(limit);
            throw new IOException(paused?"站点拒绝访问，已暂停行情请求":"行情获取失败，稍后可重试",failure);
        }
        limit=new Limit(reserved.until,0,false);
        store.saveLimit(limit);
        snapshot=result;
        return result;
    }
    static long retryTime(String header,long now){
        if(header==null)return 0;
        String value=header.trim();
        if(value.matches("[0-9]+")){
            try{return Math.addExact(now,Math.multiplyExact(1000L,Long.parseLong(value)));}
            catch(ArithmeticException | NumberFormatException overflow){return Long.MAX_VALUE;}
        }
        try{return ZonedDateTime.parse(value,DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli();}
        catch(DateTimeException invalid){return 0;}
    }
}
