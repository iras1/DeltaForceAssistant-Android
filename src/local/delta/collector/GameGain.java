package local.delta.collector;

import java.util.*;

/** One round, one Android uid. Track only playback changes for the live session. */
final class GameGain {
    static final int UNSUPPORTED=-1, WAIT=0, MUTED=1, ALREADY=2, PENDING=3;
    interface Track {
        int uid();
        int id();
        boolean started();
        boolean silent();
        boolean shaped();
        boolean shape() throws Exception;
        void gain(float value) throws Exception;
    }

    private static final class Control {
        boolean installed, gain, confirmed, retried;
        int misses, absent;
    }
    private final int uid;
    private final Map<Integer,Control> owned=new HashMap<>();
    GameGain(int uid){this.uid=uid;}

    int poll(List<Track> tracks)throws Exception{
        boolean muted=false,already=false,pending=false;
        Set<Integer> present=new HashSet<>();
        for(Track t:tracks){
            if(t.uid()!=uid)continue;
            int id=t.id();
            present.add(id);
            if(!t.started())continue;
            Control c=owned.get(id);
            if(c==null){
                if(t.silent() || t.shaped()){already=true;continue;}
                c=new Control();
                owned.put(id,c);
                c.installed=t.shape();
                if(c.installed){pending=true;continue;}
            }
            if(t.shaped() || t.silent()){
                if(c.gain && t.silent())c.confirmed=true;
                c.misses=0;
                muted=true;
                continue;
            }
            // A method returning successfully does not prove the player is muted.
            // A missing/lost curve falls back on this player only.
            if(!c.gain){
                t.gain(0f);
                c.gain=true;
            }else if(c.confirmed){
                if(c.retried)return UNSUPPORTED;
                c.retried=true;
                c.confirmed=false;
                t.gain(0f);
            }else if(++c.misses>=3){
                return UNSUPPORTED;
            }
            pending=true;
        }
        // Tolerate short empty snapshots without losing the current state.
        owned.entrySet().removeIf(e->{
            Control c=e.getValue();
            if(present.contains(e.getKey()))c.absent=0;
            else c.absent++;
            return c.absent>=4;
        });
        // Never announce success while another active player is still unverified.
        return pending?PENDING:muted?MUTED:already?ALREADY:WAIT;
    }
}
