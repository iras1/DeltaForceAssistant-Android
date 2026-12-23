package local.delta.collector;

/** One round's overview. Reading the cards never authorizes a game action. */
final class OverviewSync {
    static final int ALL=15;
    static final String UNREAD="待识别";
    static final class Slot {
        char state='?';
        long captured=-1, end=-1;
        int level, change;
        String item="";
        private int candidate;
        Slot(int level){this.level=level;}
        String status(){
            switch(state){
                case 'L':return "未解锁";
                case 'T':return "制造中";
                case 'I':return "空闲";
                case 'R':return "待领取";
                default:return "待复查";
            }
        }
        long wallEnd(long now,long wall){
            return end>0?wall+end-now:0;
        }
    }
    final Slot[] slots=new Slot[4];
    private long id=-1,capture=-1;
    private int done;
    OverviewSync(int[] levels){
        for(int i=0;i<4;i++)slots[i]=new Slot(levels[i]);
    }
    int missing(){return ALL & ~done;}
    boolean finished(){return done==ALL;}
    boolean confirmingLevel(){
        for(Slot slot:slots)if(slot.candidate!=0)return true;
        return false;
    }
    // Matches the existing 720-high map. Preserve the detected grid offsets on both screens.
    static String text(EntryMap.Graph graph,int x,int y,int width,int height,int canvas)throws Exception{
        if(x<0 || y<0 || width<1 || height<1 || x+width>canvas || y+height>720)return "";
        String change="{\"CraftText\":{\"roi\":["+x+","+y+","+width+","+height+"]}}";
        return graph.run("CraftRead",change).text.trim();
    }
    static int level(String label){
        if(label==null || label.contains("解锁") || label.contains(":") || label.contains("："))return 0;
        String digits=label.replaceAll("[^0-9]","");
        return digits.matches("[1-3]")?digits.charAt(0)-'0':0;
    }
    boolean accept(Round.Frame f,int mask,EntryMap.Graph graph)throws Exception{
        if(f==null || !"Overview".equals(f.page) || f.id<=id || f.captured<=capture)return false;
        id=f.id;capture=f.captured;
        for(int i=0;i<4;i++){
            int bit=1<<i;
            if((mask&bit)==0)continue;
            char state=f.cards.charAt(i);
            if("TILR".indexOf(state)<0 || state=='T' && f.left[i]<0)continue;
            Slot s=slots[i];
            int x=f.dx+258*(i%2),y=f.dy+270*(i/2);
            boolean product=state=='T'||state=='R';
            String name=product?text(graph,x+160,y+205,state=='R'?207:228,24,f.width):"";
            int read=state=='L'?0:level(text(graph,x+204,y+161,74,33,f.width));
            s.item=product && name.isEmpty()?UNREAD:name;
            s.state=state;s.captured=f.captured;
            s.end=state=='T'?f.captured+f.left[i]:0;
            if(s.candidate!=0){
                if(read==s.candidate){s.change=read;s.level=read;}
                s.candidate=0;
            }else if(read!=0 && read!=s.level){
                s.candidate=read;
                done&=~bit;
                continue;
            }
            done|=bit;
        }
        return true;
    }
}
