package local.delta.collector;
import java.util.*;
import java.util.regex.*;
import java.text.Normalizer;

final class GameChoice {
    static final String FOUND="choice.found:", GAME="三角洲行动";
    private static final Pattern FORMAT=Pattern.compile("\\|pick:(\\d{1,2}):(\\d{1,2}):([0-9a-f]{1,8})");
    final int count,selected;
    final String signature;
    GameChoice(int count,int selected,String signature){
        this.count=count;this.selected=selected;this.signature=signature;
    }
    static GameChoice parse(String entry){
        Matcher m=FORMAT.matcher(AppProfile.suffix(entry));
        if(m.matches()){
            int n=Integer.parseInt(m.group(1)),i=Integer.parseInt(m.group(2));
            if(n>=2 && n<=99 && i<=n)return new GameChoice(n,i,m.group(3));
        }
        return new GameChoice(1,1,"");
    }
    String suffix(int index){
        return count==1?"":"|pick:"+count+":"+index+":"+signature;
    }
    String label(int i){
        if(count==1)return GAME;
        String d="零一二三四五六七八九";
        String num=i<10?d.substring(i,i+1):(i>=20?d.substring(i/10,i/10+1):"")+"十"+(i%10==0?"":d.substring(i%10,i%10+1));
        return GAME+" · "+num;
    }
    static String match(CharSequence text){
        if(text==null || text.length()>48)return null;
        String s=Normalizer.normalize(text,Normalizer.Form.NFKC).replaceAll("[\\p{Z}\\s·•.\\-_:：()【】\\[\\]]","").replace("三角州行动",GAME);
        if(!s.contains(GAME))return null;
        String tag=s.replace(GAME,"");
        if(s.indexOf(GAME)!=s.lastIndexOf(GAME) || !tag.matches("(?:[0-9IVX一二三四五六七八九十号]|应用分身|分身|双开|多开|应用双开|原应用|主应用|原版|本体|副本|克隆)*"))return null;
        return s;
    }
    static GameChoice observed(List<String> labels){
        if(labels.size()<2 || labels.size()>99)return null;
        return new GameChoice(labels.size(),0,Integer.toHexString(labels.hashCode()));
    }
    boolean accepts(GameChoice seen){
        return seen!=null && count>1 && selected>0 && count==seen.count && selected<=count && signature.equals(seen.signature);
    }
    static String syncedEntry(String old,String picked,boolean entered){
        if(picked!=null)return AppProfile.base(old)+picked;
        return entered?AppProfile.base(old):null;
    }
}
