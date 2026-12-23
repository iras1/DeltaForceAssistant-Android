package local.delta.collector;

/** One retry budget per launch, including a gap after the splash. Only a new, explicitly requested launch resets it. */
final class VirtualStart {
    static final int RETRIES=3;
    static final String OCCUPIED="检测到《三角洲行动》还在运行当中，请在界面底部‘更多选项’中选择‘关闭虚拟屏并停止游戏’后重新启动任务。";
    static final String BLACK="检测到《三角洲行动》游戏黑屏，请在界面底部‘更多选项’中选择‘关闭虚拟屏并停止游戏’后重新启动任务。";
    static final long WAIT=15000;
    static final int WAITING=0,READY=1,WARN=2,RECHECK=3,FAILED=4;
    private long deadline,limit=-1;
    private int retries;
    void opened(long now){
        if(limit<0)limit=now+120000;
        deadline=Math.min(now+WAIT,limit);
    }
    int inspect(long now,boolean picture){
        if(picture)return READY;
        if(now>=limit)return FAILED;
        if(now<deadline || retries>=RETRIES)return WAITING;
        deadline=now+WAIT;
        return ++retries==1?WARN:RECHECK;
    }
    int retries(){return retries;}
    static boolean content(int visible,int total){
        return total>0 && visible*100>=total;
    }
}
