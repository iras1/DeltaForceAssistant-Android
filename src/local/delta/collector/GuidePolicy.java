package local.delta.collector;

import java.util.*;

final class GuidePolicy {
    static final String COMPLETE="riskGuideCompletedV1";
    static final String GAME="com.tencent.tmgp.dfm";
    static final long REQUIRED=5000L;
    private long elapsed, since=-1;

    GuidePolicy(long restored){elapsed=Math.max(0,Math.min(REQUIRED,restored));}
    long elapsed(long now){
        return Math.min(REQUIRED,elapsed+(since<0?0:Math.max(0,now-since)));
    }
    void visible(long now,boolean visible){
        elapsed=elapsed(now);
        since=visible?now:-1;
    }
    int seconds(long now){return (int)((REQUIRED-elapsed(now)+999)/1000);}
    boolean allow(long now,boolean checked){return since>=0 && checked && seconds(now)==0;}

    // Labels may indicate ambiguity, but can never qualify an app for automatic selection.
    static final class Candidates {
        final Set<String> matches=new LinkedHashSet<>();
        String exact;
        void add(String pkg,String component,String label){
            if(GAME.equals(pkg)){
                exact=component;
                matches.add(component);
            }else if(label.contains("三角洲行动")){
                matches.add(component);
            }
        }
        String unique(){return matches.size()==1?exact:null;}
    }
}
