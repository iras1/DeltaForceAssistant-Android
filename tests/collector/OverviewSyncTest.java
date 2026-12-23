package local.delta.collector;

public final class OverviewSyncTest {
    private static int checked;
    private static void check(boolean v){if(!v)throw new AssertionError("overview "+checked);checked++;}
    private static Round.Frame image(long id,long stamp,String page,String cards,int width){
        return new Round.Frame(id,stamp,page,cards,new long[]{46000,79000,112000,130000},width,
                width==1280?0:width==1565?58:141,0);
    }
    public static void main(String[] args)throws Exception{
        for(int width:new int[]{1280,1565,1920})for(int i=0;i<4;i++){
            int b=1<<i;
            String[] label={"Lv.2",""};
            int[] calls={0};
            EntryMap.Graph g=(entry,patch)->{
                check("CraftRead".equals(entry));
                check(patch.contains("CraftText"));calls[0]++;
                boolean lv=patch.contains(",74,33]");
                return new EntryMap.Hit("CraftText",0,0,label[lv?0:1]);
            };
            OverviewSync s=new OverviewSync(new int[]{3,3,3,3});
            check(!s.accept(image(4,50,"Wait","TTTT",width),15,g) && calls[0]==0);
            check(s.accept(image(5,100,"Overview","TTTT",width),b,g));
            OverviewSync.Slot item=s.slots[i];
            check("待识别".equals(item.item) && item.level==3 && item.change==0);
            check(item.wallEnd(5100,1000000)==995000+new long[]{46000,79000,112000,130000}[i]);
            check(!s.accept(image(5,101,"Overview","IIII",width),b,g));
            check(!s.accept(image(6,100,"Overview","IIII",width),b,g));
            check(calls[0]==2 && s.missing()==15);
            label[1]="配方";
            check(s.accept(image(7,200,"Overview","RRRR",width),b,g));
            check(item.level==2 && item.change==2 && item.end==0 && "配方".equals(item.item));
            check("待领取".equals(item.status()) && s.missing()==(15^b));
            check(s.accept(image(8,300,"Overview","LLLL",width),15^b,g));
            check(s.finished() && calls[0]==4);
            check(s.accept(image(9,400,"Overview","IIII",width),b,g));
            check("空闲".equals(item.status()) && item.item.isEmpty() && calls[0]==5);
            s=new OverviewSync(new int[]{1,1,1,1});
            s.accept(image(1,1,"Overview","TC?L",width),15,g);
            label[0]="Lv.3";
            s.accept(image(2,2,"Overview","T??L",width),s.missing(),g);
            check(s.slots[0].level==1 && s.slots[0].change==0 && s.missing()==6);
            label[0]="未解锁";
            s.accept(image(3,3,"Overview","?IT?",width),s.missing(),g);
            check(s.finished() && s.slots[0].captured==2 && s.slots[2].captured==3);
            check(s.slots[2].level==1 && "制造中".equals(s.slots[2].status()));
            check(OverviewSync.level("00:00:01")==0 && OverviewSync.level("等级2")==2);
        }
        System.out.println("PASS "+checked+" overview, independent slots, name, level and clock assertions");
    }
}
