package local.delta.collector;

import java.util.concurrent.CancellationException;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.function.LongSupplier;
import local.delta.collector.ResourceStore.State;

/** One owner in the app process. Readers never wait for HTTP, parsing, or file sync. */
final class RecognitionResources {
    enum Control { ENABLE, DISABLE, PREVIOUS, BUILTIN, RETIRE }
    private static final long INTERVAL=TimeUnit.HOURS.toMillis(12);
    private static final long MANUAL_INTERVAL=TimeUnit.MINUTES.toMillis(1);
    private final LongSupplier elapsed;
    private long nextManual=Long.MIN_VALUE;
    private final ResourceStore store;
    private final ResourceMirrors mirrors;
    private final Executor io;
    private final Object writer=new Object();
    private State state=State.initial(false);
    private int readers;
    private boolean checking,changing,publishingVersion;
    private long generation,nextCheck;
    private String message,reason="",detail="",retired="";

    private RecognitionResources(String offline){
        elapsed=()->0L;
        store=null;
        mirrors=null;
        io=null;
        message=offline;
    }

    static RecognitionResources offline(String message){return new RecognitionResources(message);}

    RecognitionResources(ResourceStore store,ResourceReleases releases,Executor io){
        this(store,new ResourceMirrors(releases,null),io);
    }

    RecognitionResources(ResourceStore store,ResourceMirrors mirrors,Executor io){
        this(store,mirrors,io,()->TimeUnit.NANOSECONDS.toMillis(System.nanoTime()));
    }

    RecognitionResources(ResourceStore store,ResourceMirrors mirrors,Executor io,LongSupplier elapsed){
        this.elapsed=elapsed;
        this.store=store;
        this.mirrors=mirrors;
        this.io=io;
        try{
            state=store.readIndex();
            if(store.recovered)reason="部分识别资源未通过校验，已使用可用版本";
        }catch(Exception invalid){
            reason="资源记录不可用，已恢复内置并关闭更新";
        }
        message=reason;
    }

    synchronized RoundResources acquireRound(String roundId){
        readers++;
        return new RoundResources(this,roundId,state.active);
    }

    synchronized void release(){
        if(--readers==0 && !changing && !publishingVersion)activate();
    }

    private void activate(){
        if(state.pending==null)return;
        if(state.manual)reason="手动回退至"+state.pending.label();
        state=state.idle();
        message=retired.isEmpty()?"已切换至"+state.active.label():retired+" 运行出错，已改用"+state.active.label();
        retired="";
    }

    static final class Status {
        final State state;
        final long cooldownSeconds;
        final String message,reason,policy,detail;
        final boolean configured,checking,changing,running;
        private Status(RecognitionResources host){
            state=host.state;
            long now=host.elapsed.getAsLong();
            cooldownSeconds=host.nextManual>now?(host.nextManual-now+999)/1000:0;
            configured=host.store!=null;
            checking=host.checking;
            changing=host.changing;
            running=host.readers>0;
            message=host.message;
            reason=host.reason;
            policy=configured?host.mirrors.policy(state):"仅使用内置资源";
            detail=host.detail;
        }
    }
    synchronized Status status(){return new Status(this);}

    boolean check(boolean manual){
        final long ticket,priorSchedule,priorManual;
        synchronized(this){
            long now=System.currentTimeMillis();
            if(store==null || !state.enabled || changing || checking || state.manual
                    || (!manual && nextCheck>now && nextCheck-now<=INTERVAL))return false;
            priorManual=nextManual;
            if(manual){
                long tick=elapsed.getAsLong();
                if(tick<nextManual)return false;
                nextManual=tick+MANUAL_INTERVAL;
            }
            priorSchedule=nextCheck;
            nextCheck=now+INTERVAL;
            checking=true;
            ticket=generation;
            message="正在检查识别资源…";
            detail="";
        }
        try{io.execute(()->fetch(ticket));}
        catch(RuntimeException unavailable){
            synchronized(this){
                checking=false;
                nextCheck=priorSchedule;
                nextManual=priorManual;
                if(ticket==generation)message="无法启动检查，继续使用当前资源";
            }
            return false;
        }
        return true;
    }

    private synchronized boolean cancelled(long ticket){return ticket!=generation;}

    private void fetch(long ticket){
        try{
            State before;
            synchronized(this){
                if(ticket!=generation)return;
                before=state;
            }
            ResourceMirrors.Verified verified=mirrors.check(before,store.verifier,()->cancelled(ticket));
            if(cancelled(ticket))return;
            long now=System.currentTimeMillis();
            // Only one check is in flight. A control changes the ticket, releasing a round
            // may promote a pending version but can never lower or change the accepted floor.
            if(verified.manifest.version==before.highest){
                change(ticket,s->s.confirmed(verified.origin,now),"已核验现有版本");
            }else{
                change(ticket,s->s.stage(store.stage(s.freeSlot(),verified.raw,verified.signature,verified.data,
                        verified.manifest.fingerprint,verified.origin),now),"新资源将在本轮结束后启用");
            }
            synchronized(this){if(ticket==generation)detail=verified.detail;}
        }catch(ResourceMirrors.Failure invalid){
            failure(ticket,invalid.getMessage());
        }catch(CancellationException cancelled){
            failure(ticket,"已停止资源检查");
        }catch(Exception invalid){
            failure(ticket,"资源保存失败");
        }finally{
            synchronized(this){checking=false;}
        }
    }

    private synchronized void failure(long ticket,String text){
        if(ticket==generation)message=text+"，继续使用当前资源";
    }

    boolean control(Control control){
        final long ticket;
        synchronized(this){
            if(store==null || changing || (control==Control.PREVIOUS && state.previous==null))return false;
            changing=true;
            ticket=++generation; // A late HTTP response cannot undo this choice.
            detail="";
            if(checking)mirrors.cancel();
        }
        try{io.execute(()->configure(ticket,control));}
        catch(RuntimeException rejected){
            synchronized(this){
                changing=false;
                failure(ticket,"无法保存设置");
                if(readers==0 && !publishingVersion)activate();
            }
            return false;
        }
        return true;
    }

    private void configure(long ticket,Control control){
        try{
            switch(control){
                case ENABLE:
                    change(ticket,before->before.automatic(true),"已开启资源更新");
                    break;
                case DISABLE:
                    change(ticket,before->before.automatic(false),"已关闭更新，保留当前资源");
                    break;
                case PREVIOUS:
                    change(ticket,before->before.restore(store.recheck(before.previous)),"本轮结束后切回上一版");
                    break;
                case BUILTIN:
                    change(ticket,before->before.restore(ResourcePack.BUILTIN),"已选择应用内置资源");
                    break;
                case RETIRE:
                    synchronized(this){retired=state.active.label();}
                    change(ticket,State::retire,"脚本运行出错，本轮结束后停用此版本");
                    break;
            }
        }catch(Exception invalid){
            failure(ticket,control==Control.PREVIOUS?"上一版不可用":"无法保存资源设置");
        }finally{
            synchronized(this){
                changing=false;
                if(readers==0 && !publishingVersion)activate();
            }
        }
    }

    private interface Change {State apply(State before)throws Exception;}

    private void change(long ticket,Change command,String success)throws Exception{
        synchronized(writer){
            for(;;){
                State before;
                synchronized(this){
                    if(ticket!=generation)return;
                    before=state;
                }
                State next=command.apply(before);
                store.prepare(next);
                synchronized(this){
                    if(ticket!=generation)return;
                    if(state!=before)continue; // The last reader released a different staged version.
                    // A verification timestamp alone must never delay an already staged version.
                    publishingVersion=next.pending!=before.pending;
                }
                // The writer orders a rename already in flight before a later control. A disable
                // removes that pending version before activation and keeps the accepted floor.
                boolean saved=false;
                try{
                    store.commit();
                    saved=true;
                }finally{
                    synchronized(this){
                        publishingVersion=false;
                        if(saved){
                            // The last reader may have promoted the same pending pack while a
                            // metadata-only write was blocked. Preserve that round boundary.
                            state=state==before?next:next.idle();
                            if(ticket==generation){
                                message=success;
                                reason="";
                            }
                        }
                        if(readers==0 && !changing)activate();
                    }
                }
                return;
            }
        }
    }
}
