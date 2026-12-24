package local.delta.collector;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

/** The v2 package retains the literal-only v1 warehouse interface. */
final class WarehouseTerms {
    static final int API=1, MAX_BYTES=131072;
    static final String FILE="game-data.json";
    static final List<String> BUILTIN=Collections.unmodifiableList(
            Arrays.asList("空间不足","仓库已满","容量不足","空间不够"));

    static List<String> parse(byte[] data)throws IOException{
        return GameData.parse(data).terms;
    }

    static List<String> read(Map<String,Object> root)throws IOException{
        Object values=root.get("additionalTerms");
        if(!(values instanceof List) || ((List<?>)values).size()>8)throw new IOException("Invalid warehouse data");
        LinkedHashSet<String> merged=new LinkedHashSet<>(BUILTIN);
        for(Object entry:(List<?>)values){
            String term=(String)entry;
            int count=term.codePointCount(0,term.length());
            if(count<4 || count>12)throw new IOException("Invalid term length");
            for(int i=0;i<term.length();){
                int cp=term.codePointAt(i);
                if(!Character.isIdeographic(cp) || Character.UnicodeScript.of(cp)!=Character.UnicodeScript.HAN)
                    throw new IOException("Expected a literal Han term");
                i+=Character.charCount(cp);
            }
            merged.add(term);
        }
        return Collections.unmodifiableList(new ArrayList<>(merged));
    }

    static boolean full(String notice,List<String> terms){
        for(String term:terms)if(notice.contains(term))return true;
        return false;
    }
}
