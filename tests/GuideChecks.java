package local.delta.collector;

public final class GuideChecks {
    private static int checks;
    private static void check(boolean condition){
        if(!condition)throw new AssertionError("guide check "+(checks+1));
        checks++;
    }
    public static void main(String[] args){
        GuidePolicy timer=new GuidePolicy(0);
        check(timer.seconds(100000)==5 && !timer.allow(100000,true));
        timer.visible(100000,true);
        for(int i=0;i<5;i++)check(timer.seconds(100000+i*1000)==5-i);
        check(!timer.allow(104999,true));
        check(!timer.allow(105000,false));
        check(timer.allow(105000,true));
        timer.visible(105100,false);
        check(!timer.allow(130000,true));
        timer=new GuidePolicy(0);
        timer.visible(0,true);
        timer.visible(900,true);
        timer.visible(1850,false);
        check(timer.elapsed(90000)==1850);
        GuidePolicy rotated=new GuidePolicy(timer.elapsed(90000));
        rotated.visible(100000,true);
        check(!rotated.allow(103149,true));
        check(rotated.allow(103150,true));
        check(new GuidePolicy(-1).seconds(0)==5);
        GuidePolicy.Candidates games=new GuidePolicy.Candidates();
        check(games.unique()==null);
        games.add("other","other/Home","助手");
        check(games.unique()==null);
        games.add(GuidePolicy.GAME,"game/Main","三角洲行动");
        check("game/Main".equals(games.unique()));
        games.add(GuidePolicy.GAME,"game/Main","三角洲行动");
        check("game/Main".equals(games.unique()));
        games.add(GuidePolicy.GAME,"game/Alt","三角洲行动");
        check(games.unique()==null);
        games=new GuidePolicy.Candidates();
        games.add(GuidePolicy.GAME+".fake","fake/Main","三角洲行动");
        check(games.unique()==null);
        games.add(GuidePolicy.GAME,"game/Main","三角洲行动");
        check(games.unique()==null);
        System.out.println("PASS "+checks+" guide checks");
    }
}
