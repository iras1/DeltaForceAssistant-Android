package local.delta.collector;

import java.util.*;

final class ProfileQueue {
    static String file(String base,String id){
        return "legacy".equals(id)?base:base+"_"+id;
    }
    static String choose(List<String> ids,Map<String,Long> due,String previous,long now){
        int i=ids.indexOf(previous);
        String best=null;
        for(int j=0;j<ids.size();j++){
            i=(i+1)%ids.size();
            String id=ids.get(i);
            Long t=due.get(id);
            if(t==null || t<=0 || t==Long.MAX_VALUE)continue;
            if(t<=now)return id;
            if(best==null || t<due.get(best))best=id;
        }
        return best;
    }
}
