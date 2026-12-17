package local.delta.collector;

import java.util.*;
import java.util.regex.Pattern;

/** Compare complete product names in a single OCR line, independent of the list or detail layout. */
final class RecipeNames {
    enum Match { MISSING, TARGET, OTHER }
    private static final Pattern SPACE=Pattern.compile("[\\s\\p{Z}]+");
    private static final Pattern LETTER_ZERO=Pattern.compile("(?<=[a-z])0(?=[a-z])");
    private final Map<String,String> labels=new HashMap<>();
    private final List<String> longestFirst;

    static String key(String text){
        String value=SPACE.matcher(text).replaceAll("").toLowerCase(Locale.ROOT)
                .replace('．','.').replace('×','x');
        return value.startsWith(".45acp")?value.substring(1):value;
    }
    RecipeNames(Collection<String> catalog){
        // Aliases must never displace an actual model (e.g. RAZ0R vs RAZOR).
        for(String name:catalog){
            String k=key(name);
            if(!k.isEmpty())labels.put(k,name);
        }
        Map<String,String> aliases=new HashMap<>();
        for(Map.Entry<String,String> entry:labels.entrySet()){
            String alt=LETTER_ZERO.matcher(entry.getKey()).replaceAll("o");
            if(labels.containsKey(alt))continue;
            aliases.put(alt,aliases.containsKey(alt)?null:entry.getValue());
        }
        labels.putAll(aliases);
        longestFirst=new ArrayList<>(labels.keySet());
        longestFirst.sort((a,b)->Integer.compare(b.length(),a.length()));
    }

    // A longer known model wins over its substring. Two unrelated products are ambiguous.
    // Empty means no known name. A saved or newly added product may not yet be in the catalog.
    private String lookup(String line){
        String best="";
        for(String k:longestFirst){
            if(!line.contains(k))continue;
            if(best.isEmpty())best=k;
            else if(!best.contains(k))return null;
        }
        return best.isEmpty()?"":labels.get(best);
    }
    String row(String raw){
        String name=lookup(key(raw));
        return name==null?"":name.isEmpty()?raw:name;
    }
    Match match(String expected,String raw){
        String line=key(raw),target=key(expected);
        if(line.isEmpty() || target.isEmpty())return Match.MISSING;
        String found=lookup(line);
        if(found==null)return Match.OTHER;
        if(found.isEmpty())return line.contains(target)?Match.TARGET:Match.MISSING;
        String model=key(found);
        if(model.equals(target))return Match.TARGET;
        // A clipped prefix alone is insufficient. A tighter read may still give the full name.
        if(target.contains(model))return line.contains(target)?Match.TARGET:Match.MISSING;
        return Match.OTHER;
    }
}
