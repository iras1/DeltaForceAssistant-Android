package local.delta.collector;

/** One instance per task. All durations use elapsed time, independent of clock changes. */
final class IncidentPolicy {
    /** One invitation per app process, never one per activity or per frame. */
    static final class Invitations {
        private int count;
        private String lastTask;
        boolean failed(String task){
            if(count>=2)return false;
            if(!"-".equals(task)){
                if(task.equals(lastTask))return false;
                lastTask=task;
            }
            return ++count==2;
        }
    }
    enum Kind {
        STOP("手动停止"), STUCK("画面卡住"), ERROR("任务异常");
        final String label;
        Kind(String text){label=text;}
    }
    static final long STALL_MS=8_000, STARTUP_MS=45_000, RECOVERY_MS=30_000;
    private long since=-1,recovered=-1;
    private int count,epoch=-1;
    private boolean latched,finished;
    synchronized boolean sample(int recording,boolean unknown,long now){
        return sample(recording,unknown,now,false);
    }
    synchronized boolean sample(int recording,boolean unknown,long now,boolean launching){
        if(finished)return false;
        if(recording!=epoch){
            epoch=recording;
            since=-1;
        }
        if(!unknown){
            since=-1;
            if(latched)recovered=now;
            latched=false;
            return false;
        }
        if(recording<0 || latched || count>=2)return false;
        if(since<0)since=now;
        if(now-since<(launching?STARTUP_MS:STALL_MS) || (recovered>=0 && now-recovered<RECOVERY_MS))return false;
        latched=true;
        count++;
        return true;
    }
    synchronized boolean finish(int recording){
        if(finished)return false;
        finished=true;
        return recording>=0;
    }
}
