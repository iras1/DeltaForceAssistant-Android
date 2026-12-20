package local.delta.collector;

final class HaffChecks {
    static void check(boolean ok){if(!ok)throw new AssertionError("balance");}
    private static void gold(int[] pixels,int x,int y){
        for(int j=-10;j<10;j++)for(int i=-10;i<10;i++)
            pixels[(y+j)*HaffEvidence.W+x+i]=0xd3ac45;
    }
    static void silver(int[] pixels,int x,int y){
        int[] icon={44,54,100,81,46,40,58,177,198,152,101,54,
            100,194,166,137,96,70,79,146,113,113,114,81,
            51,88,91,95,118,72,45,52,69,85,73,44};
        for(int j=0;j<24;j++)for(int i=0;i<24;i++)
            pixels[(y-12+j)*HaffEvidence.W+x-12+i]=(icon[j/4*6+i/4]*3/4)*0x010101;
    }
    private static void header()throws Exception{
        HaffEvidence e=new HaffEvidence();
        HaffEvidence.Reader unexpected=(x,y,w,h)->{throw new AssertionError("ambiguous crop");};
        for(int sx:new int[]{24,370,570})for(int cy:new int[]{18,32,60}){
            int[] pixels=new int[HaffEvidence.W*HaffEvidence.H];
            gold(pixels,275,32);
            check(e.detect(pixels,unexpected)==null);
            silver(pixels,sx,cy);
            check("45,819K".equals(e.detect(pixels,(x,y,w,h)->{
                check(x==sx+12 && w==Math.min(210,HaffEvidence.W-x) && y==cy-12 && h==24);
                return "45,819K12K+";
            })));
            gold(pixels,sx+138,cy);
            check("45,819K".equals(e.detect(pixels,(x,y,w,h)->"45,819K 115")));
            check(e.detect(pixels,(x,y,w,h)->"115")==null);
        }
        for(String small:new String[]{"0","9","42","999"}){
            int[] pixels=new int[HaffEvidence.W*HaffEvidence.H];
            silver(pixels,100,32);
            int gap=45+14*small.length();
            gold(pixels,100+gap,32);
            check(small.equals(e.detect(pixels,(x,y,w,h)->x+w==100+gap-11?small:small+"2K")));
            check(e.detect(pixels,(x,y,w,h)->small.length()==1?"123":"1")==null);
        }
        check("156M".equals(HaffEvidence.firstAmount("156M839K")));
        check("1B".equals(HaffEvidence.firstAmount("1B12K+")));
        check("2K".equals(HaffEvidence.firstAmount("2K4B")));
        for(String s:new String[]{"115","115 2K","1,2K3K","0+2K","1.5M3K","K12K","49224K115K"})
            check(HaffEvidence.firstAmount(s)==null);
    }
    static void run()throws Exception{
        header();
        for(String s:new String[]{"1000","01","1.5M","4,92K","49224K","00M","4,300K+","49,224K 115"})
            check(!HaffEvidence.valid(s));
        HaffEvidence e=new HaffEvidence();
        check(!e.confirm(1,100,101,"156M"));
        check(!e.confirm(1,100,102,"156M"));
        check(!e.confirm(2,200,201,"156M"));
        check(!e.confirm(3,300,301,"49,224K"));
        check(e.confirm(4,400,401,"49,224K"));
        check(!e.confirm(5,450,4000,"49,224K"));
        check(!e.confirm(6,4100,4101,"156M"));
        check(e.confirm(7,4200,4201,"156M"));
        check(!e.confirm(8,4300,4301,"0"));
        check(e.confirm(9,4400,4401,"0"));
        check(!e.confirm(10,4500,4501,"1B"));
        check(e.confirm(11,4600,4601,"1B"));
        Main a=new Main("exact",0),b=new Main("exact",0);
        a.fields.put("haff.v1/game/Launcher/0/","1000/156M");
        check(HaffBalance.latest(a.prefs,a.activeEntry,1001).capturedAt==1000);
        check(HaffBalance.latest(b.prefs,a.activeEntry,1001)==null);
        check(HaffBalance.latest(a.prefs,a.activeEntry+"|2:3",1001)==null);
        check(HaffBalance.latest(a.prefs,a.activeEntry,999)==null);
        check("156M".equals(HaffBalance.latest(a.prefs,a.activeEntry,86401000).display));
        check(HaffBalance.label(a.prefs,a.activeEntry,301000).equals(HaffBalance.label(a.prefs,a.activeEntry,1001)));
        check(HaffBalance.latest(a.prefs,a.activeEntry,1000L+30*86400000L).capturedAt==1000);
        String slot="haff.v1/game/Launcher/0/";
        check(HaffBalance.latest(a.prefs,a.activeEntry,1001).change(a.prefs,a.activeEntry).isEmpty());
        a.fields.put(slot,"1000/45,819K");
        a.fields.put(slot+"/previous",44924000L);
        check("+89.5万".equals(HaffBalance.latest(a.prefs,a.activeEntry,1001).change(a.prefs,a.activeEntry)));
        a.fields.put(slot+"/previous",45819001L);
        check("−1".equals(HaffBalance.latest(a.prefs,a.activeEntry,1001).change(a.prefs,a.activeEntry)));
        a.fields.put(slot+"/previous",45819000L);
        check(HaffBalance.latest(a.prefs,a.activeEntry,1001).change(a.prefs,a.activeEntry).isEmpty());
        a.fields.put("pickerOrdinal",1);
        check(HaffBalance.latest(a.prefs,a.activeEntry,1001)==null);
        System.out.println("HaffChecks passed");
    }
}
