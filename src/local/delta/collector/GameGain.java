package local.delta.collector;

import java.util.*;

/** One round, one Android uid. No state is shared between different game instances. */
final class GameGain {
    static final int UNSUPPORTED=-1, WAIT=0, MUTED=1, ALREADY=2;
    interface Track {
        int uid();
        int id();
        boolean started();
        boolean silent() throws Exception;
        void gain(float value) throws Exception;
    }
    private final int uid;
    private final Map<Integer,Track> owned=new HashMap<>();
    private final Set<Integer> confirmed=new HashSet<>(), untouched=new HashSet<>();
    private final Map<Integer,Integer> pending=new HashMap<>();
    private boolean manual;

    GameGain(int uid){this.uid=uid;}

    int poll(List<Track> tracks) throws Exception {
        boolean muted=false,already=false;
        Set<Integer> present=new HashSet<>();
        for(Track t:tracks){
            if(t.uid()!=uid)continue;
            int id=t.id();
            present.add(id);
            if(!t.started() || untouched.contains(id))continue;
            boolean silent=t.silent();
            if(owned.containsKey(id)){
                if(silent){
                    confirmed.add(id);pending.remove(id);muted=true;
                }else if(confirmed.contains(id)){
                    // Someone changed this player's gain. Never write over it again.
                    owned.remove(id);untouched.add(id);manual=true;
                }else if(pending.merge(id,1,Integer::sum)>=3){
                    return UNSUPPORTED;
                }
            }else if(silent){
                untouched.add(id);already=true;
            }else if(!manual){
                t.gain(0f);
                owned.put(id,t);
            }
        }
        // A released player cannot be restored; do not retain its Binder indefinitely.
        owned.keySet().retainAll(present);
        confirmed.retainAll(present);
        pending.keySet().retainAll(present);
        untouched.retainAll(present);
        return muted?MUTED:already?ALREADY:WAIT;
    }

    boolean manual(){return manual;}

    int restore(List<Track> current){
        int restored=0;
        boolean failed=false;
        for(Track t:current){
            if(t.uid()!=uid || !owned.containsKey(t.id()))continue;
            try{
                // setVolume is a multiplier, not the user's system stream volume.
                if(t.silent()){t.gain(1f);restored++;}
            }catch(Exception | LinkageError ignored){failed=true;}
        }
        owned.clear();confirmed.clear();pending.clear();untouched.clear();
        return failed?-1:restored;
    }
}
