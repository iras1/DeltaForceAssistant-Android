package local.delta.collector;

import java.util.*;

/** One round, one Android uid. Only undo changes made by this session. */
final class GameGain {
    static final int UNSUPPORTED=-1, WAIT=0, MUTED=1, ALREADY=2, PENDING=3;
    interface Track {
        int uid();
        int id();
        boolean started();
        boolean silent();
        boolean shaped();
        boolean shape() throws Exception;
        void removeShape() throws Exception;
        void gain(float value) throws Exception;
    }

    private static final class Control {
        boolean installed, gain, confirmed, retried, checkGain, checkShape;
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
        // Tolerate short empty snapshots without dropping the undo information.
        owned.entrySet().removeIf(e->{
            Control c=e.getValue();
            if(present.contains(e.getKey()))c.absent=0;
            else c.absent++;
            return c.absent>=4;
        });
        // Never announce success while another active player is still unverified.
        return pending?PENDING:muted?MUTED:already?ALREADY:WAIT;
    }

    interface Reader {List<Track> read()throws Exception;}

    int restore(Reader reader){
        if(owned.isEmpty())return 0;
        Set<Integer> changed=new HashSet<>();
        // The mixer is asynchronous. Recheck active players once after releasing.
        // Stopped players can keep stale flags until playback resumes.
        for(int pass=0;pass<2;pass++){
            boolean failed=false;
            if(pass==1){
                try{Thread.sleep(90);}
                catch(InterruptedException e){Thread.currentThread().interrupt();return -1;}
            }
            List<Track> current;
            try{current=reader.read();}
            catch(Exception | LinkageError unavailable){if(pass==0)continue;return -1;}
            for(Track t:current){
                if(t.uid()!=uid)continue;
                Control c=owned.get(t.id());
                if(c==null)continue;
                if(c.installed){
                    try{
                        t.removeShape();
                        c.installed=false;
                        c.checkShape=t.shaped();
                        if(t.shaped())changed.add(t.id());
                    }catch(Exception | LinkageError ignored){failed=true;}
                }else if(c.checkShape && t.started() && t.shaped()){
                    failed=true;
                }
                if(c.gain && t.silent()){
                    try{
                        t.gain(1f);
                        c.gain=false;
                        c.checkGain=true;
                        changed.add(t.id());
                    }catch(Exception | LinkageError ignored){failed=true;}
                }else if(c.checkGain && t.started() && t.silent()){
                    failed=true;
                }
            }
            if(pass==1)return failed?-1:changed.size();
        }
        return -1;
    }
}
