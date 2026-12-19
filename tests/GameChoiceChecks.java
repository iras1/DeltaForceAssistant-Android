package local.delta.collector;
import java.util.*;
final class GameChoiceChecks {
    static int count;
    static void check(boolean ok){if(!ok)throw new AssertionError("choice "+count);count++;}
    public static void main(String[] args){
        String base="com.tencent.tmgp.dfm/com.epicgames.ue4.SplashActivity";
        GameChoice one=GameChoice.parse(base);
        check(one.selected==1 && one.count==1);
        check(GameChoice.observed(Collections.singletonList(GameChoice.GAME))==null);
        for(String label:new String[]{"三角洲行动","Ⅱ · 三角洲行动","三角洲行动（分身）","双开·三角洲行动","三角州行动","三角洲行动 3"})
            check(GameChoice.match(label)!=null);
        for(String noise:new String[]{"选择要使用的应用","三角洲行动攻略","三角洲行动助手","三角洲行动三角洲行动","打开三角洲行动","三角行动"})
            check(GameChoice.match(noise)==null);
        GameChoice seen=GameChoice.observed(Arrays.asList("三角洲行动","II三角洲行动"));
        check(seen.selected==0 && !seen.accepts(seen));
        GameChoice legacy=GameChoice.parse(base+seen.suffix(0));
        check(legacy.selected==0 && !legacy.accepts(seen));
        check(GameChoice.parse(base+seen.suffix(1)).selected==1);
        GameChoice saved=GameChoice.parse(base+seen.suffix(2));
        check(saved.accepts(seen)&&saved.selected==2&&saved.label(2).equals("三角洲行动 · 二"));
        check(!saved.accepts(GameChoice.observed(Arrays.asList("II三角洲行动","三角洲行动"))));
        check(!saved.accepts(GameChoice.observed(Arrays.asList("三角洲行动","II三角洲行动","三角洲行动3"))));
        String old=base+seen.suffix(2);
        GameChoice three=GameChoice.observed(Arrays.asList("三角洲行动","三角洲行动2","三角洲行动3"));
        check(!GameChoice.parse(base+three.suffix(3)).accepts(seen));
        check(GameChoice.syncedEntry(old,null,false)==null);
        check(base.equals(GameChoice.syncedEntry(old,null,true)));
        check(old.equals(GameChoice.syncedEntry(old,seen.suffix(2),true)));
        check((base+three.suffix(2)).equals(GameChoice.syncedEntry(old,three.suffix(2),false)));
        for(int n=2;n<=10;n++){
            GameChoice g=GameChoice.observed(Collections.nCopies(n,GameChoice.GAME));
            for(int i=1;i<=n;i++){
                GameChoice selected=GameChoice.parse(base+g.suffix(i));
                check(selected.count==n && selected.selected==i && selected.accepts(g));
            }
        }
        System.out.println(count+" chooser checks passed");
    }
}
