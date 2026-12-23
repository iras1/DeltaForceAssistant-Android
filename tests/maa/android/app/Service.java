package android.app;
public class Service extends android.content.Context {
    public static final int START_NOT_STICKY=2,STOP_FOREGROUND_REMOVE=1;
    public boolean foreground,refuse,test;
    public int stops,promotions;
    public int lastStartId;
    public void onCreate(){}
    public void onDestroy(){}
    public void startForeground(int id,Notification n){
        if(refuse)throw new SecurityException("foreground denied");
        if(id<=0 || n==null)throw new AssertionError();
        foreground=true;
        test=n.test;
        promotions++;
    }
    public void stopForeground(int flags){
        if(flags!=STOP_FOREGROUND_REMOVE)throw new AssertionError();
        foreground=false;
    }
    public boolean stopSelfResult(int startId){
        if(startId<=0)throw new AssertionError();
        if(startId!=lastStartId)return false;
        stops++;
        return true;
    }
    public void stopSelf(){stops++;}
}
