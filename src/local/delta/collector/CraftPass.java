package local.delta.collector;

/** Adapter between the four-station loop and one station's local plan. No package or account lookup. */
final class CraftPass {
    // Market freshness matters only when ranking. Execute this station's ordered
    // candidates with their own caps and the actual in-game quotes.
    static final class Plan {
        final String[] candidates;
        final long[] caps;
        Plan(String[] candidates,long cap){
            if(candidates==null || cap<0)throw new IllegalArgumentException("station plan");
            this.candidates=candidates.clone();this.caps=new long[candidates.length];
            java.util.Arrays.fill(caps,cap);
        }
        Plan(String[] candidates,long[] limits){
            if(candidates==null || limits==null || candidates.length!=limits.length)
                throw new IllegalArgumentException("station limits");
            this.candidates=candidates.clone();this.caps=limits.clone();
            for(long limit:caps)if(limit<0)throw new IllegalArgumentException("negative limit");
        }
    }
    interface Host {
        Plan planFor(int station);
        void started(int station,int candidate,String name,int units);
        default PaymentCheck.Editor editor(){return null;}
        default void exclude(int station,String name){}
        default String idleState(){return "空闲";}
    }
    final Round round;
    private final Host host;
    private CraftFlow flow;
    private boolean booked;
    private int printed;
    CraftPass(Round round,Host host){this.round=round;this.host=host;}
    boolean active(){return flow!=null;}
    boolean take(long now){
        Round.Idle ticket=round.idleStation();
        if(flow!=null || ticket==null)return false;
        Plan p=host.planFor(ticket.index);
        if(p==null || p.candidates.length==0){
            round.resume(ticket,now,host.idleState(),0);
            return false;
        }
        flow=new CraftFlow(ticket,p,now,host.editor());
        flow.restricted=name->host.exclude(ticket.index,name);
        flow.missing=name->round.missingRecipe(ticket.index,name);
        booked=false;printed=0;
        return true;
    }
    CraftFlow current(){
        if(flow==null)throw new IllegalStateException("no idle station");
        return flow;
    }
    private void flush(){
        while(printed<flow.log.size())round.log.add(flow.log.get(printed++));
        if(!booked && flow.started()){
            booked=true;
            host.started(flow.station,flow.candidate(),flow.target(),flow.quantity);
            round.startedRecipes[flow.station]=flow.target();
        }
    }
    CraftFlow.Move step(long now,CraftView v){
        CraftFlow.Move move=current().step(now,v);
        flush();
        if(move==CraftFlow.Move.DONE || move==CraftFlow.Move.RESCAN || move==CraftFlow.Move.INTERRUPTED){
            if(move==CraftFlow.Move.INTERRUPTED && flow.stationOnly){
                round.skip(flow.idle,now,flow.outcome,flow.started());
            }else if(move==CraftFlow.Move.INTERRUPTED){
                round.retryableFailure|=flow.retryable;
                round.interrupt(flow.idle,now,flow.outcome,flow.started());
            }else round.resume(flow.idle,now,move==CraftFlow.Move.DONE?flow.outcome:null,flow.endAt);
            flow=null;
        }
        return move;
    }
    boolean relocate(long now,CraftView v){return current().relocate(now,v);}
    void ack(long now,Pending.Send result){
        current().ack(now,result);
        flush();
    }
    void cancel(long now){
        if(flow!=null){
            flush();
            round.interrupt(flow.idle,now,"测试中止",flow.started());
            flow=null;
        }else round.cancel(now);
    }
}
