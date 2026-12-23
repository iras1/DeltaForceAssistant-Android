package android.os;
public final class Handler {
    public static Runnable expiry,screenExpiry,posted;
    public Handler(Looper looper){}
    public boolean postDelayed(Runnable task,long ms){
        if(ms==180000L)expiry=task;
        else if(ms>=120000L && ms<=3720000L)screenExpiry=task;
        else throw new AssertionError();
        return true;
    }
    public boolean post(Runnable task){
        if(posted!=null)throw new AssertionError("Duplicate pending checkpoint");
        posted=task;
        return true;
    }
    public void removeCallbacks(Runnable task){
        if(expiry==task)expiry=null;
        if(screenExpiry==task)screenExpiry=null;
        if(posted==task)posted=null;
    }
    public static void drain(){
        Runnable current=posted;
        posted=null;
        if(current!=null)current.run();
    }
}
