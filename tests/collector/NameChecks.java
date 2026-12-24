package local.delta.collector;

import static local.delta.collector.RecipeNames.Match.*;
import java.nio.file.*;
import java.util.*;

/** Every bundled recipe must survive quantity suffixes without matching any sibling SKU. */
public final class NameChecks {
    static int n,overlap;
    static void expect(boolean value,String name){
        if(!value)throw new AssertionError(name);
        n++;
    }
    public static void main(String[] args)throws Exception{
        Map<String,List<String>> groups=new LinkedHashMap<>();
        for(String row:Files.readAllLines(Paths.get(args[0]))){
            String[] parts=row.split("\t",2);
            groups.computeIfAbsent(parts[0],ignore->new ArrayList<>()).add(parts[1]);
        }
        expect(groups.size()==4,"station count");
        int recipes=0;
        for(List<String> catalog:groups.values()){
            RecipeNames names=new RecipeNames(catalog);
            recipes+=catalog.size();
            for(String item:catalog){
                String line="◆ "+item.replace('x','×').replace(" ","　")+" × 150 ≡";
                ExactRecipe target=new ExactRecipe(item);
                expect(target.row(item),item);
                expect(target.verify(item,item)==ExactRecipe.UNKNOWN,item);
                expect(target.verify(line,item+"*150")==150,line);
                expect(target.verify(line,item+"*15")==ExactRecipe.UNKNOWN,line);
                expect(!target.row(line),line);
                expect(names.row(line).equals(item),line);
                expect(names.match(item,item)==TARGET,item);
                expect(names.match(item,line)==TARGET,line);
                expect(names.match(item,"")==MISSING,item);
                for(String other:catalog){
                    if(other.equals(item))continue;
                    if(RecipeNames.key(other).contains(RecipeNames.key(item)))overlap++;
                    expect(!target.row(other) && target.verify(other+" ×150",item)<0,other+" vs "+item);
                    expect(names.match(item,"★"+other+" ×150")!=TARGET,other+" as "+item);
                }
            }
        }
        RecipeNames names=new RecipeNames(Arrays.asList("RAZ0R","M855","M855A1","M855A1 APC+","侧置微型红点瞄准镜","微型红点瞄准镜"));
        for(List<String> order:Arrays.asList(Arrays.asList("AB","CD","ABCD"),Arrays.asList("CD","ABCD","AB"))){
            RecipeNames ordered=new RecipeNames(order);
            expect(ordered.match("ABCD","★ ABCD ×150")==TARGET,"longest model");
            expect(ordered.match("CD","ABCD ×150")==OTHER,"suffix model");
            expect(ordered.match("AB","AB CDX")!=TARGET,"merged words");
        }
        expect(names.match("RAZ0R","★RAZOR×1")==TARGET,"unique zero");
        expect(names.match("M855","M855A1 (1)")==OTHER,"longer model");
        expect(names.match("M855A1","M855")==MISSING,"clipped model");
        expect(names.match("M855","M855A1 APC+")==OTHER,"three models");
        expect(names.match("微型红点瞄准镜","侧置微型红点瞄准镜")==OTHER,"prefix");
        expect(names.match("M855","RAZ0R M855")==OTHER,"unrelated");
        expect(names.match("M855","M85")==MISSING,"partial");
        expect(names.match("","123")==MISSING,"empty");
        expect(names.match("新增配方","◇新增配方 ×2")==TARGET,"unlisted");
        expect(names.match("4.6x30mm AP SX","◆ 4．6×30mm APSX ×150")==TARGET,"caliber");
        expect(names.match("4.6x30mm AP SX","4.6x30mm FMJ SX ×150")!=TARGET,"other ammo");
        expect(new RecipeNames(Arrays.asList("RAZ0R","RAZOR")).match("RAZ0R","RAZOR")==OTHER,"ambiguous zero");
        ExactRecipe direct=new ExactRecipe("AB7");
        for(String wrong:Arrays.asList("AB7X","ABB7","AB7X4","侧置AB7","AB7+","AB7*4个","AB7*4*4","AB7+*4",
                "AB7*","AB7*0","AB7×01","AB7*99999999","AB7\n*4","AB7×15O","其他 AB7","AB7...","AB7 AB7")){
            expect(direct.verify(wrong,"AB7")<0 && direct.verify("AB7",wrong)<0,wrong);
        }
        expect(direct.verify("◇AB7","ab7 ＊4")==0,"one quantity absent");
        expect(direct.verify("◇AB7＊4","ab7 ×4")==4,"fullwidth star");
        expect(direct.verify("AB7 * 99999","AB7 × 99999")==99999,"bounded quantity");
        expect(new ExactRecipe("AB7X").verify("AB7X","AB7")<0,"unknown future model");
        expect(!new ExactRecipe("RAZ0R").row("RAZOR"),"preserve digits");
        expect(!new ExactRecipe("侧置战斗红点瞄准镜").row("战斗红点瞄准镜"),"omitted prefix");
        expect(new ExactRecipe("4.6x30mm AP SX").verify("4．6×30mm APSX *150","4.6x30mm AP SX ×150")==150,"batch vs caliber");
        expect(new ExactRecipe("AB7X4").verify("AB7X4","AB7X4")==0,"number in model");
        expect(!direct.row("AB7    X") && direct.verify("AB7    X *4","AB7 *4")<0,"separated suffix");
        expect(new ExactRecipe("OLIGHT WARRIOR 3S战术手电").verify("OLIGHTWARRIOR3S战术手电","olight warrior 3s 战术手电")==0,"mixed script");
        expect(new ExactRecipe("未上市测试型号X").verify("未上市测试型号X*12","未上市测试型号X ×12")==12,"no catalog");
        ExactRecipe rk=new ExactRecipe("RK-0前握把");
        List<String> rkOnly=Arrays.asList("RK-0前握把","RK-1前握把");
        expect(rk.unique("RK-O前握把",rkOnly),"O read for zero");
        expect(rk.unique("RK-8前握把",rkOnly),"8 read for zero");
        expect(new ExactRecipe("A8").unique("A0",Arrays.asList("A8")),"zero read for 8");
        expect(new ExactRecipe("AO").unique("A0",Arrays.asList("AO")),"zero read for O");
        expect(!new ExactRecipe("AO").unique("A8",Arrays.asList("AO")),"no transitive correction");
        expect(!rk.unique("RK-O前握把",Arrays.asList("RK-0前握把","RK-O前握把")),"manual collision");
        expect(!new ExactRecipe("AO").unique("A0",Arrays.asList("AO","A8")),"ambiguous zero");
        expect(!rk.unique("RK-O前握把",Collections.emptyList()),"missing target");
        expect(!rk.row("RK-O前握把") && rk.title("RK-8前握把 *2")<0,"strict detail");
        System.out.println("PASS "+n+" name checks, "+recipes+" recipes, "+overlap+" overlapping pairs");
    }
}
