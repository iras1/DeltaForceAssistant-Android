package local.delta.collector;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Compare a known output directly. Neither a catalog prefix nor a fuzzy alias proves identity. */
final class ExactRecipe {
    static final int MISMATCH=-1, UNKNOWN=0;
    private static final Pattern SPACES=Pattern.compile("[\\t\\p{Zs}]+");
    private static final Pattern ICON=Pattern.compile("^[◆◇★☆]+|[≡]+$");
    private static final Pattern QUANTITY=Pattern.compile("[*＊×✕]([1-9][0-9]{0,4})\\z");
    private final String expected;

    ExactRecipe(String item){expected=key(item);}

    private static String compact(String s){
        if(s==null || s.indexOf('\n')>=0 || s.indexOf('\r')>=0)return "";
        return SPACES.matcher(s).replaceAll("").toLowerCase(Locale.ROOT)
                .replace('．','.').replace('＋','+').replace('“','"').replace('”','"');
    }
    private static String key(String s){
        String v=compact(s).replace('×','x');
        // The game and the price feed use both spellings of this caliber.
        return v.startsWith(".45acp")?v.substring(1):v;
    }
    private static String label(String raw){
        return ICON.matcher(compact(raw)).replaceAll("");
    }
    boolean row(String raw){
        return !expected.isEmpty() && expected.equals(key(label(raw)));
    }
    // Only direct OCR substitutions. In particular O and 8 never match each other.
    private static boolean similar(String a,String b){
        if(a.length()!=b.length())return false;
        for(int i=0;i<a.length();i++){
            char x=a.charAt(i),y=b.charAt(i);
            if(x==y)continue;
            if(x=='0' && (y=='o' || y=='8'))continue;
            if(y=='0' && (x=='o' || x=='8'))continue;
            return false;
        }
        return true;
    }
    boolean possible(String raw){
        return !expected.isEmpty() && similar(expected,key(label(raw)));
    }
    boolean unique(String raw,Iterable<String> catalog){
        String seen=key(label(raw));
        if(expected.isEmpty() || !similar(expected,seen))return false;
        boolean found=false;
        for(String item:catalog){
            String candidate=key(item);
            if(expected.equals(candidate))found=true;
            else if(similar(candidate,seen))return false;
        }
        return found;
    }
    // Parse only the suffix of a complete title. ASCII X may be a model designation.
    int title(String raw){
        String line=label(raw);
        if(expected.isEmpty() || line.isEmpty())return MISMATCH;
        if(expected.equals(key(line)))return UNKNOWN;
        Matcher suffix=QUANTITY.matcher(line);
        if(!suffix.find() || !expected.equals(key(line.substring(0,suffix.start()))))return MISMATCH;
        return Integer.parseInt(suffix.group(1));
    }
    int verify(String first,String second){
        int a=title(first),b=title(second);
        if(a==MISMATCH || b==MISMATCH)return MISMATCH;
        return a==b?a:UNKNOWN;
    }
}
