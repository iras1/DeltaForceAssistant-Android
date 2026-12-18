package local.delta.collector;

/** One budget spans both displays. Only a new, explicitly requested launch resets it. */
final class VirtualStart {
    static final int RETRIES=3;
    static final String SKIPPED="未确认虚拟屏中的目标游戏窗口，跳过重启，仅继续检测画面";
    static final long WAIT=15000;
    static final int WAITING=0,READY=1,RESTART=2,RECHECK=3,FAILED=4;
    private long deadline;
    private int retries;
    void opened(long now){deadline=now+WAIT;}
    int inspect(long now,boolean picture){
        if(picture)return READY;
        if(now<deadline)return WAITING;
        if(retries>=RETRIES)return FAILED;
        deadline=now+WAIT;
        return ++retries==1?RESTART:RECHECK;
    }
    int retries(){return retries;}
    static boolean content(int visible,int total){
        return total>0 && visible*100>=total;
    }
}
