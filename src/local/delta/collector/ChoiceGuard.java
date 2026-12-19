package local.delta.collector;

import java.util.*;

final class ChoiceGuard {
    static int hash(List<String> labels){
        if(labels.size()<2 || labels.size()>99 || new HashSet<>(labels).size()!=labels.size())return 0;
        return labels.hashCode(); // same normalized ordered labels as GameChoice
    }
    static int retain(int count,String signature,int previous,String saved,int index){
        return count>=2 && count<=99 && count==previous && index>=1 && index<=count
                && !signature.isEmpty() && !signature.equals("0") && signature.equals(saved)?index:0;
    }
}
