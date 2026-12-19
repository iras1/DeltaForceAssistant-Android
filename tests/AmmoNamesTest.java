package local.delta.collector;

public final class AmmoNamesTest {
    static int n;
    static void check(boolean value){if(!value)throw new AssertionError(n);n++;}
    public static void main(String[] args){
        String[] names={".300 BLK V-Max",".300 BLK FMJ",".300 BLK TAC-TX",".300 BLK TIV",".300 BLK TTV"};
        for(int i=0;i<3;i++){
            String old="蓝紫金".charAt(i)+".300BLK";
            check(AmmoNames.game(old,"37280"+(i+3)+"00001").equals(names[i]));
            check(AmmoNames.game(old,"37280400003").equals(old));
            check(AmmoNames.saved(old+"\nX\n").equals(names[i]+"\nX\n"));
            ExactRecipe r=new ExactRecipe(names[i]);
            check(r.row(names[i].replace(" ","")));
            check(r.verify(names[i]+"×180",names[i]+"×180")==180);
            for(String other:names)if(!other.equals(names[i]))check(!r.row(other));
        }
        for(String name:names)check(AmmoNames.saved(name).equals(name));
        check(AmmoNames.saved(".300 BLK").equals(".300 BLK"));
        System.out.println(n+" checks passed");
    }
}
