package local.delta.collector;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

interface IScreen {
    long displayUse(long epoch, boolean running, boolean preview) throws Exception;
}

public final class PreviewChecks {
    private static final class MockScreen implements IScreen {
        volatile long current=5;
        volatile boolean block,fail,replaced,lost;
        final AtomicInteger reads=new AtomicInteger(),writes=new AtomicInteger();
        final CountDownLatch entered=new CountDownLatch(1),release=new CountDownLatch(1),applied=new CountDownLatch(1);
        volatile boolean task,visible;
        public long displayUse(long epoch,boolean running,boolean preview)throws Exception{
            if(epoch==0){
                long before=current;
                int n=reads.incrementAndGet();
                entered.countDown();
                if(block && n==1 && !release.await(2,TimeUnit.SECONDS))throw new AssertionError();
                if(fail && n==1)throw new Exception("query unavailable");
                return before;
            }
            int n=writes.incrementAndGet();
            if(lost && n==1){current++;throw new Exception("lost write and replaced display");}
            if(replaced)current++;
            if(current==epoch){task=running;visible=preview;applied.countDown();}
            return current;
        }
    }
    public static void main(String[] args)throws Exception{
        Object frame=new Object();
        MockScreen old=new MockScreen(),next=new MockScreen();
        old.block=true;
        try(DisplayUse use=new DisplayUse()){
            use.update(old,frame,false,true);
            assert old.entered.await(2,TimeUnit.SECONDS);
            use.update(null,null,false,false);
            use.update(next,frame,true,false);
            use.update(next,frame,true,false);
            old.release.countDown();
            assert next.applied.await(2,TimeUnit.SECONDS);
            assert old.writes.get()==0 && next.writes.get()==1 && next.task && !next.visible;
        }
        MockScreen flaky=new MockScreen();
        flaky.fail=true;
        try(DisplayUse use=new DisplayUse()){
            use.update(flaky,frame,false,false);
            assert flaky.applied.await(2,TimeUnit.SECONDS);
            assert flaky.reads.get()==2 && flaky.writes.get()==1;
        }
        MockScreen swapped=new MockScreen();
        swapped.replaced=true;
        try(DisplayUse use=new DisplayUse()){
            use.update(swapped,frame,true,true);
            assert swapped.entered.await(2,TimeUnit.SECONDS);
            Thread.sleep(420);
            assert swapped.reads.get()==1 && swapped.writes.get()==1 && !swapped.task && !swapped.visible;
        }
        MockScreen lost=new MockScreen();
        lost.lost=true;
        try(DisplayUse use=new DisplayUse()){
            use.update(lost,frame,true,true);
            assert lost.entered.await(2,TimeUnit.SECONDS);
            long until=System.nanoTime()+TimeUnit.SECONDS.toNanos(2);
            while(lost.writes.get()<2 && System.nanoTime()<until)Thread.sleep(10);
            assert lost.reads.get()==1 && lost.writes.get()==2 && !lost.task && !lost.visible;
        }
        System.out.println("PASS stale callback, duplicate request, transient query, lost reply, no stale epoch retarget");
    }
}
