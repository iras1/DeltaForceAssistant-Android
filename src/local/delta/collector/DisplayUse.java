package local.delta.collector;

import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.Executors;

/** Main-thread notifications only. No AIDL calls on the UI thread and no dispatch of game actions. */
final class DisplayUse implements AutoCloseable {
    private final ScheduledExecutorService serial=Executors.newSingleThreadScheduledExecutor(r->new Thread(r,"maa-preview-power"));
    private final AtomicReference<Request> latest=new AtomicReference<>();
    private volatile boolean closed;

    private static final class Request {
        final IScreen remote;
        final Object frames;
        final boolean running,preview;
        Request(IScreen remote,Object frames,boolean running,boolean preview){
            this.remote=remote;this.frames=frames;this.running=running;this.preview=preview;
        }
    }
    void update(IScreen remote,Object frames,boolean running,boolean preview){
        if(closed)return;
        if(frames==null || remote==null){latest.set(null);return;}
        Request last=latest.get();
        if(last!=null && last.remote==remote && last.frames==frames
                && last.running==running && last.preview==preview)return;
        Request request=new Request(remote,frames,running,preview);
        latest.set(request);
        serial.execute(()->sync(request,true,0L));
    }
    private void sync(Request request,boolean retry,long expected){
        if(closed || latest.get()!=request)return;
        long epoch=expected;
        try{
            if(epoch==0L)epoch=request.remote.displayUse(0,false,false);
            if(closed || latest.get()!=request)return;
            if(epoch>0){
                long applied=request.remote.displayUse(epoch,request.running,request.preview);
                if(applied==epoch)return;
                // A mismatch belongs to a different display. Never retarget this request.
                latest.compareAndSet(request,null);
                return;
            }
        }catch(Exception | LinkageError failure){
            // Retry only idempotent power state, never a game command.
            android.util.Log.w("MaaPower","state update unavailable: "+failure.getClass().getSimpleName());
        }
        if(retry && !closed && latest.get()==request){
            final long display=epoch; // Preserve the original target after a lost write reply.
            try{serial.schedule(()->sync(request,false,display),260L,TimeUnit.MILLISECONDS);}
            catch(RejectedExecutionException ignored){} // Shutting down.
        }else latest.compareAndSet(request,null);
    }
    @Override public void close(){
        closed=true;
        latest.set(null);
        serial.shutdownNow();
    }
}
