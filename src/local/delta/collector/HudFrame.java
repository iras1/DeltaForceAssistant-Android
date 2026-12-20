package local.delta.collector;

import android.graphics.Bitmap;

/** Read a label once per frame. A location from one pane never authorizes a different control. */
final class HudFrame {
    interface Reader {
        String read(String region,int left,int top,int width,int height,int shift) throws Exception;
    }
    interface Center { int x(String word); }
    enum Command { NONE, RUNNING, LOCKED, RESTRICTED, REFILL, START }

    private final Bitmap image;
    private final Reader reader;
    private final Center center;
    private static final int UNCHECKED=-2;
    private int back=UNCHECKED,shift=UNCHECKED,grid=UNCHECKED,right=UNCHECKED;
    private int lobby=UNCHECKED,mode=UNCHECKED;
    final ImageSearch.Hit close;
    private String heading,action,timer;
    private Boolean overview,reward,sheetVisible;
    private Command command;

    HudFrame(Bitmap image,Reader reader,Center center,ImageSearch.Hit close){
        this.close=close;
        this.image=image;this.reader=reader;this.center=center;
    }
    String describe(){
        return "left="+back+" textDx="+shift+" cards="+grid+" right="+right+" close="+close.x+","+close.y
                +" score="+close.score+" sheet="+sheetVisible+" lobbyX="+lobby+" modeX="+mode+" command="+command;
    }
    private final int[] gridY={0},buttonY={0};
    int cardOffset(){return grid()<0?0:gridY[0];}
    int actionOffset(){return right()<0?0:buttonY[0];}
    int left(){if(back==UNCHECKED)back=HudGeometry.back(image);return back;}
    int right(){if(right==UNCHECKED)right=HudGeometry.action(image,buttonY);return right;}
    int grid(){if(grid==UNCHECKED)grid=HudGeometry.cards(image,gridY);return grid;}
    private String at(String key,int x,int y,int width,int height,int delta)throws Exception{
        int extra=image.getWidth()-1280;
        if(key.equals("station.action") || key.equals("station.timer")){x+=extra;y+=actionOffset();}
        if(key.equals("sheet.title") || key.equals("reward.title"))x+=(extra+1)/2;
        long start=(long)x+delta;
        if(start<0 || y<0 || width<=0 || height<=0 || start+width>image.getWidth()
                || (long)y+height>image.getHeight())return "";
        return reader.read(key,(int)start,y,width,height,delta);
    }

    // The title band contains the page name, not product names or the four overview cards.
    // Prefer one horizontal read. The arrow can refine a text estimate or suggest a tighter retry.
    String heading()throws Exception{
        if(heading!=null)return heading;
        String line=at("station.heading",42,12,412,44,0);
        String title=FlowRecovery.title(line);
        if(title==null){shift=-1;return heading="";}
        int arrow=left();
        if(title.isEmpty() && arrow>=0){
            title=FlowRecovery.title(at("station.heading",49,12,155,44,arrow));
        }
        shift=-1;
        if(title==null || title.isEmpty())return heading="";
        int x=center.x(title);
        // Glyphs start at x=61 and advance by about 28 px at the reference size.
        int estimate=x-(61+14*title.length());
        if(x<0)shift=arrow;
        else if(estimate>=-10 && estimate<=240){
            shift=Math.max(0,estimate);
            if(arrow>=0)shift=Math.abs(arrow-shift)<=12?arrow:-1;
        }
        return heading=title;
    }
    int listInset()throws Exception{heading();return shift;}
    String list(String key,int x,int y,int width,int height)throws Exception{
        int inset=listInset();
        return inset<0?"":at(key,x,y,width,height,inset);
    }
    String card(String key,int x,int y,int width,int height)throws Exception{
        return grid()<0?"":at(key,x,y+cardOffset(),width,height,grid());
    }
    boolean overview()throws Exception{
        if(overview!=null)return overview;
        int rails=grid();
        boolean named=heading().equals("特勤处");
        if(!heading.isEmpty() && !named)return overview=false;
        if(rails>=0 && (left()>=0 && Math.abs(left()-rails)>3 || shift>=0 && Math.abs(shift-rails)>10))
            return overview=false;
        if(rails<0){
            if(!named || shift<0)return overview=false;
            grid=shift;
        }
        boolean tech=card("overview.tech",205,133,120,35).contains("技术中心");
        boolean work=card("overview.work",463,133,120,35).contains("工作台");
        return overview=tech && work || rails>=0 && (tech || work) && named;
    }

    // No outline is required to *read* the controls, especially a running timer or a restriction.
    // For a positive command without an outline, require two text reads at the same button position.
    private int actionCenter(String word){return center.x(word)-(image.getWidth()-1280);}
    String action()throws Exception{
        if(action!=null)return action;
        int edge=right();
        String text=edge>=0?at("station.action",1056,637,134,47,-edge):at("station.action",822,637,448,47,0);
        Command type=classify(text);
        if(type==Command.START || type==Command.REFILL){
            if(edge>=0)return action=text;
            String word=actionWord(text);
            int x=actionCenter(word);
            if(x>=880 && x<=1150){
                String focused=at("station.action",1048,637,134,47,x-1115);
                if(confirms(focused,type,word,x)){
                    right=Math.max(0,1115-x);
                    return action=focused;
                }
            }
            return action="";
        }
        // An indistinct label can guide a second look, never a tap. Do not crop a negative
        // label, a conflicting command, or a running/restricted state into a positive one.
        if(type!=Command.NONE || text.isEmpty() || NOT_BUTTON.matcher(text).find()
                || text.contains("补齐") || text.contains("生产") || text.contains("制造"))return action=text;
        int cx=edge>=0?1115-edge:actionCenter(text);
        if(cx<880 || cx>1150)return action=text;
        String retry=at("station.action",1051,634,128,50,cx-1115);
        type=classify(retry);
        if(type!=Command.START && type!=Command.REFILL)return action=retry;
        String word=actionWord(retry);
        int x=actionCenter(word);
        if(x<0 || Math.abs(x-cx)>40)return action="";
        String focused=at("station.action",1056,636,118,46,cx-1115);
        if(!confirms(focused,type,word,x))return action="";
        if(edge<0)right=Math.max(0,1115-cx);
        return action=focused;
    }
    private boolean confirms(String text,Command type,String word,int x){
        return classify(text)==type && text.contains(word) && Math.abs(actionCenter(word)-x)<=10;
    }
    String timer()throws Exception{
        if(timer==null)timer=right()>=0?at("station.timer",1003,571,242,45,-right())
                :at("station.timer",784,571,476,45,0);
        return timer;
    }
    private static boolean unique(String line,String word){
        int first=line.indexOf(word);
        return first>=0 && first==line.lastIndexOf(word);
    }
    // Extra glyphs are common. Only one positive command may identify a tap target.
    private static String actionWord(String label){
        boolean refill=label.contains("补齐"),produce=label.contains("生产"),make=label.contains("制造");
        if((refill?1:0)+(produce?1:0)+(make?1:0)!=1)return "";
        String word=refill?"补齐":produce?"生产":"制造";
        return unique(label,word)?word:"";
    }
    private static final java.util.regex.Pattern NOT_BUTTON=java.util.regex.Pattern.compile(
            "不[能可允准要必得支]|[不未](补齐|生产|制造)|勿|禁止|无法|暂不|无需|未能|失败|未开放|未达到"
            +"|请放入|图纸|耗时|时间|清单|冷却|[中终停]址");
    private static Command classify(String label){
        if(FlowRecovery.stopAction(label))return Command.RUNNING;
        if(StationLevel.lockedAction(label))return Command.LOCKED;
        if(RecipeAccess.restricted(label))return Command.RESTRICTED;
        String word=actionWord(label);
        if(word.isEmpty() || NOT_BUTTON.matcher(label).find())return Command.NONE;
        return word.equals("补齐")?Command.REFILL:Command.START;
    }
    Command command()throws Exception{
        if(command!=null)return command;
        Command type=classify(action());
        if(type==Command.RUNNING || timer().contains("剩余"))return command=Command.RUNNING;
        return command=type;
    }
    String detail(int base,int y,int w,int h,int shift)throws Exception{
        return at("station.detail",base,y,w,h,shift);
    }
    boolean reward()throws Exception{
        if(reward==null)reward=at("reward.title",555,104,177,60,0).contains("获得奖励");
        return reward;
    }
    boolean sheetVisible()throws Exception{
        if(sheetVisible!=null)return sheetVisible;
        // The title establishes the overlay, even while its close button is still animating.
        String text=at("sheet.title",60,54,460,51,0);
        if(!sheetTitle(text) && close.found()){
            int dx=1216+(image.getWidth()-1279)/2-close.x;
            if(dx>=0 && dx<=240)text=at("sheet.title",76,54,260,51,dx);
        }
        return sheetVisible=sheetTitle(text);
    }
    private static boolean sheetTitle(String text){
        return text.contains("补齐") && (text.contains("清单") || text.contains("材料"));
    }
    enum EntryModal { OTHER, UNCERTAIN, WARFARE }
    private EntryModal entry;
    int entryX(){return close.x-437;}
    int entryY(){return close.y+405;}
    EntryModal entryModal()throws Exception{
        if(entry!=null)return entry;
        if(!close.found() || Math.abs(entryX()-image.getWidth()/2)>32 || Math.abs(close.y-98)>24)
            return entry=EntryModal.OTHER;
        int x=entryX(),y=entryY();
        boolean outline=HudGeometry.modeOutline(image,x,y);
        String title=at("mode.confirm.title",close.x-906,close.y-26,196,52,0);
        String label=at("mode.confirm.button",x-120,y-25,240,48,0);
        if(!outline && !title.contains("烽火地带") && !label.contains("进入游戏"))
            return entry=EntryModal.OTHER;
        if(!outline || !title.equals("烽火地带") || !label.equals("进入游戏")
                || Math.abs(center.x("进入游戏")-x)>16)return entry=EntryModal.UNCERTAIN;
        String focused=at("mode.confirm.button",x-65,y-18,130,35,0);
        return entry=focused.equals("进入游戏") && Math.abs(center.x("进入游戏")-x)<=12
                ?EntryModal.WARFARE:EntryModal.UNCERTAIN;
    }
    int departmentEntry()throws Exception{
        int base=lobby();
        if(base<0)return -1;
        // Three menu positions left of 特勤处. Locate the actual label on this frame.
        int x=base-374;
        String label=at("lobby.department",x-60,646,120,42,0);
        if(!unique(label,"部门"))return -1;
        int hit=center.x("部门");
        return Math.abs(hit-x)<=48?hit:x;
    }
    boolean departmentPage()throws Exception{
        return left()>=0 && unique(at("department.title",52,13,78,39,left()),"部门");
    }
    int lobby()throws Exception{
        if(lobby!=UNCHECKED)return lobby;
        String band=at("lobby.entry",414,646,445,42,0);
        if(band.contains("特勤处")){
            int x=center.x("特勤处");
            if(band.indexOf("特勤处")!=band.lastIndexOf("特勤处"))return lobby=-1;
            if(x>=454 && x<=802 && unique(at("lobby.entry",533,646,84,42,x-575),"特勤处"))
                return lobby=x;
        }
        int match=-1;
        for(int x:HudGeometry.lobbyLabels(image)){
            if(Math.abs(x-575)>HudGeometry.MAX+3)continue;
            String text=at("lobby.entry",533,646,84,42,x-575);
            if(!unique(text,"特勤处"))continue;
            if(match!=-1)return lobby=-1;
            match=x;
        }
        return lobby=match;
    }
    private static final int[] SEARCH={0,56,96,144,192,HudGeometry.MAX};
    int mode()throws Exception{
        if(mode!=UNCHECKED)return mode;
        int button=-1;
        for(int dx:SEARCH){
            String start=at("mode.start",27,612,270,75,dx);
            if(!start.contains("前往游玩"))continue;
            if(start.indexOf("前往游玩")!=start.lastIndexOf("前往游玩"))return mode=-1;
            // Use the actual CTC token center, not the center of a partly overlapping search window.
            int x=center.x("前往游玩");
            if(x<27+dx+28 || x>297+dx-28)continue;
            if(button>=0 && Math.abs(button-x)>18)return mode=-1;
            if(button<0)button=x;
        }
        if(button<0)return mode=-1;
        for(int dx:SEARCH){
            String title=at("mode.title",14,127,330,102,dx);
            if(title.contains("烽火地带"))return mode=button;
        }
        // A full-width title can straddle two windows. Do not accept a partial word.
        String title=at("mode.title",14,127,330+HudGeometry.MAX,102,0);
        return mode=title.contains("烽火地带")?button:-1;
    }
}
