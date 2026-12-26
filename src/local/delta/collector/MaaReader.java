package local.delta.collector;

import android.graphics.Bitmap;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.Arrays;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.json.JSONArray;
import org.json.JSONObject;

/** Single owner. Every query about a frame reads the same pixels. */
final class MaaReader implements AutoCloseable {
    private final NativeVision engine;
    private int width;
    private EntryMap.Hit find(String entry,String changes)throws Exception{
        return engine.query(entry,changes,pixels,width,pixels.length/width);
    }
    // The next frame reuses the pixels, so a cancelled task also waits for the search to end.
    private static EntryMap.Hit finish(Future<EntryMap.Hit> search)throws Exception{
        boolean cancelled=false;
        try{
            while(true)try{return search.get();}
            catch(InterruptedException stop){cancelled=true;}
            catch(ExecutionException failed){
                Throwable cause=failed.getCause();
                if(cause instanceof Exception)throw (Exception)cause;
                throw (Error)cause;
            }
        }finally{if(cancelled)Thread.currentThread().interrupt();}
    }
    private int dispatch(Actuator handler,int x,int y,int endY,int duration,int span){
        boolean lifecycle=(x==-1 && y==-1)||(x==-2 && y==-2);
        if(!lifecycle && (pixels==null || x<0 || y<0 || y>=720 || x+span>width))return 0;
        if(span<1 || span>8 || ((lifecycle || duration!=0) && span!=1))return 0;
        if(duration!=0 && !((y==165 && endY==640 && duration==150) ||
                (y==590 && endY==330 && duration==750)))return 0;
        int offset=span==1?0:java.util.concurrent.ThreadLocalRandom.current().nextInt(span);
        return handler.apply(x+offset,y)?1:0;
    }
    private LegacyVision vision;
    private LegacyVision active;
    private int networkX=-1,networkY=-1;
    private static void reportLegacy(Throwable failure){
        System.err.println("Legacy vision unavailable: "+failure.getClass().getSimpleName());
    }
    boolean legacyReady(){return vision!=null;}
    private final JSONObject graph;
    private final LocateOverrides locations;
    void recipeDirectory(CraftReader.Directory directory){craftReader.directory=directory;}
    GameData data=GameData.BUILTIN;
    void gameData(GameData game){data=game;craftReader.season=game.season;}
    private final CraftReader craftReader=new CraftReader();
    final RoundTerms resources;
    // Looks for the page while the first reader takes the text of the same frame.
    private final ExecutorService helper=Executors.newSingleThreadExecutor();
    private int[] pixels;
    private boolean closed;
    private boolean started, finished, switching, switchFailed;
    private long currentId=-1;
    interface Host { String perform(int x, int y) throws Exception; }
    private static final class Actuator {
        private final Host host;
        volatile String reply;
        volatile boolean called;
        Actuator(Host host){this.host=host;}
        // Dispatch acknowledgement only means we have taken ownership. The journal uses reply.
        public synchronized boolean apply(int x,int y) {
            if(called)return false;
            called=true;
            try{reply=host.perform(x,y);}
            catch(Exception e){reply="result unknown "+e.getClass().getSimpleName();}
            return true;
        }
    }
    private String submit(int x,int y,Host host) {
        return submit(x,y,1,host);
    }
    private String submit(int x,int y,int span,Host host) {
        Actuator action=new Actuator(host);
        int done=dispatch(action,x,y,y,0,span);
        if(!action.called && done==0)return "entry_frame_changed_no_input callback not invoked";
        return action.reply==null?"result unknown after dispatch":action.reply;
    }
    String stopForSwitch(int from,int to,Host host){
        if(closed || started || switching)throw new IllegalStateException("pre-launch switch only");
        if(from<0 || to<0 || from==to)return null;
        switching=true;
        switchFailed=true;
        String result=submit(-2,-2,host);
        switchFailed=!"".equals(result);
        return result;
    }
    String launch(Host host){
        if(closed || started || switchFailed)throw new IllegalStateException("one selected launch per session");
        started=true;
        return submit(-1,-1,host);
    }
    String stopSelected(Host host){
        if(closed || !started || finished)throw new IllegalStateException("no selected session to close");
        finished=true;
        return submit(-2,-2,host);
    }
    String click(long freshId,int x,int y,Host host){
        return click(freshId,x,y,0,host);
    }
    String click(long freshId,int x,int y,int radius,Host host){
        if(closed || finished || freshId < 0 || freshId!=currentId || x<0 || y<0 || y>=720 ||
                pixels==null || x>=width)
            return "entry_frame_changed_no_input changed frame";
        currentId=-1;
        if(networkX>=0 && y==495 && (x==width/2+160 || x==width/2+10)){
            x=networkX;y=networkY;
        }
        RetryAim.Band band=RetryAim.band(x,radius,width);
        return submit(band.left,y,band.width,host);
    }
    interface Swipe {String perform(int x,int fromY,int toY,int ms)throws Exception;}
    String scroll(long freshId,int x,boolean top,Swipe host){
        if(closed || finished || freshId<0 || freshId!=currentId || x<0)
            return "entry_frame_changed_no_input changed recipe frame";
        currentId=-1;
        int y=top?165:590, endY=top?640:330, ms=top?150:750;
        Actuator action=new Actuator((u,v)->host.perform(u,v,endY,ms));
        int done=dispatch(action,x,y,endY,ms,1);
        if(!action.called && done==0)return "entry_frame_changed_no_input swipe callback not invoked";
        return action.reply==null?"result unknown after swipe":action.reply;
    }
    final String version;
    JSONObject describeResources(JSONObject event)throws Exception{
        return event.put("resourceVersion",resources.version).put("resourceApi",RoundTerms.API)
                .put("warehouseTermsCount",resources.warehouseFullTerms.size()).put("resourceFallback",resources.fallback);
    }
    private static final Pattern CLOCK = Pattern.compile("(?<!\\d)(\\d{1,3})[:：]([0-5]\\d)[:：]([0-5]\\d)(?!\\d)");
    interface Files {InputStream open(String name)throws java.io.IOException;}
    MaaReader(RoundTerms round,Files assets) throws Exception {
        resources=round==null?RoundTerms.builtIn():round;
        try(InputStream in=assets.open("maa_claims.json")){
            ByteArrayOutputStream text=new ByteArrayOutputStream();
            byte[] block=new byte[8192];
            for(int n;(n=in.read(block))!=-1;)text.write(block,0,n);
            graph=new JSONObject(text.toString("UTF-8"));
        }
        locations=new LocateOverrides(graph,resources);
        vision=new LegacyVision(assets);
        engine=new NativeVision(graph,assets,vision.text);
        version="native-vision-140";
    }
    String line(Bitmap b,int x,int y,int width,int height)throws Exception{
        if(!closed && vision!=null){
            currentId=-1;
            String label=vision.label(b,x,y,width,height);
            if(Pinky.gameLabel(label)!=null)return label;
        }
        // A profile-chooser crop is never a game frame. OCR grants no input token.
        currentId=-1;
        if(closed || x<0 || y<0 || width<=0 || height<=0 ||
                x+width>b.getWidth() || y+height>b.getHeight())return "";
        this.width=width;
        pixels=new int[width*height];
        b.getPixels(pixels,0,width,x,y,width,height);
        return vision.text.line(pixels,width,0,0,width,height).text;
    }
    private void moveAll(JSONObject out,JSONArray nodes,int dx,int dy)throws Exception {
        for(int i=0;i<nodes.length();i++)locations.move(out,nodes.getString(i),dx,dy);
    }
    private EntryMap.Hit inspect(int dx,int dy)throws Exception {
        JSONObject override=new JSONObject();
        moveAll(override,graph.getJSONObject("Inspect").getJSONArray("next"),dx,dy);
        moveAll(override,graph.getJSONObject("Rails").getJSONArray("all_of"),dx,dy);
        return find("Inspect",override.toString());
    }
    private EntryMap.Hit textFirst(String key,String changes)throws Exception{
        if(active!=null && key.equals("CraftRead")){
            JSONArray box=new JSONObject(changes).getJSONObject("CraftText").getJSONArray("roi");
            String value=active.read(box.getInt(0),box.getInt(1),box.getInt(2),box.getInt(3)).trim();
            if(!value.isEmpty())return new EntryMap.Hit("CraftText",box.getInt(0),box.getInt(1),value);
        }
        return find(key,changes);
    }
    EntryMap.View entry(Round.Frame f)throws Exception {
        if(f.id!=currentId)throw new IllegalStateException("entry frame changed");
        return navigation(f,false);
    }
    EntryMap.View arrival(Round.Frame f,boolean sort)throws Exception{
        if(f.id!=currentId)throw new IllegalStateException("entry frame changed");
        if("Unknown".equals(f.page) || "Error".equals(f.page)){
            EntryMap.View notice=EntryMap.observation(f,pixels,this::find);
            if(notice!=null)return notice;
            notice=EntryMap.resourceNotice(f,pixels,this::find,data);
            if(notice!=null)return notice;
        }
        return navigation(f,sort);
    }
    private EntryMap.View navigation(Round.Frame f,boolean sort)throws Exception{
        if(active!=null){
            if(networkX>=0)return new EntryMap.View(f,f.page,networkX,networkY);
            if("Unknown".equals(f.page) || "Overview".equals(f.page) && !active.overview()){
                EntryMap.View old=active.navigation(f);
                if(old!=null)return old;
            }
        }
        return EntryMap.read(f,this::visual,sort);
    }
    private EntryMap.Hit visual(String key,String changes)throws Exception{
        if(!data.navigation.isEmpty() && ("NavFront".equals(key) || "NavModeTitle".equals(key)))
            changes=EntryMap.adjust(changes,width,data);
        if(active!=null && key.equals("NavOverlay") && active.hud.close.found()){
            ImageSearch.Hit c=active.hud.close;
            return new EntryMap.Hit("NavClose",c.x-15,c.y-14);
        }
        return find(key,changes);
    }
    boolean sync(Round.Frame frame,OverviewSync snapshot,int mask)throws Exception{
        if(closed || frame==null || currentId!=frame.id)return false;
        return snapshot.accept(frame,mask,this::textFirst);
    }
    EntryMap.View warehouse(Round.Frame frame)throws Exception{
        return WarehouseRoute.locate(entry(frame),this::find);
    }
    EntryMap.View warehouse(Round.Frame frame,WarehouseRoute route)throws Exception{
        if(!route.sorting())return warehouse(frame);
        if(frame.id!=currentId)throw new IllegalStateException("warehouse frame changed");
        EntryMap.View page=arrival(frame,true);
        if(page.is("Warehouse") || page.is("SortPanel"))return route.sort.locate(page,this::find);
        return WarehouseRoute.locate(page,this::find);
    }
    boolean balance(Bitmap b,Round.Frame f,long now,BalanceReader reading)throws Exception{
        return !closed && currentId==f.id && reading.sample(b,f,now,this::textFirst);
    }
    CraftView craft(Bitmap image,long id,long captured,CraftFlow flow)throws Exception {
        EntryMap.View page=entry(read(image,id,captured));
        craftReader.legacy=active==null?null:active.hud;
        craftReader.fallback=active==null?null:this::find;
        return craftReader.observe(image,page,this::textFirst,flow.station,flow.target(),flow.inspectRows(),flow.verificationLength());
    }
    CraftView payment(Bitmap image,long id,long captured,int expected)throws Exception {
        EntryMap.View page=entry(read(image,id,captured));
        craftReader.legacy=active==null?null:active.hud;
        craftReader.fallback=active==null?null:this::find;
        return craftReader.observe(image,page,this::textFirst,-1,"",false,expected);
    }
    Round.Frame readDuringRound(Bitmap b,long id,long capture)throws Exception{
        Round.Frame f=read(b,id,capture);
        if("Overview".equals(f.page) || "Unknown".equals(f.page)){
            EntryMap.View v=entry(f);
            if(EntryMap.recovery(v.page))return new Round.Frame(f,v.page,v.x,v.y);
            if("Overview".equals(f.page) && !v.is("Overview"))
                return new Round.Frame(id,capture,"Unknown","----",new long[]{-1,-1,-1,-1},f.width,0,0);
        }
        return f;
    }
    Round.Frame read(Bitmap b,long id,long capture)throws Exception {
        return read(b,id,capture,true);
    }
    // Idle monitoring never reads station cards or requests a business action.
    EntryMap.View preview(Bitmap b,long id,long capture,boolean recovering)throws Exception{
        Round.Frame f=read(b,id,capture,false);
        if(recovering || "Confirm".equals(f.page) || "Exception".equals(f.page) ||
                "Wait".equals(f.page) || "WaitFull".equals(f.page))return entry(f);
        return new EntryMap.View(f,"Unknown",-1,-1);
    }
    private Round.Frame read(Bitmap b,long id,long capture,boolean cardsNeeded)throws Exception {
        if(closed)throw new IllegalStateException("reader already closed");
        int w=b.getWidth();
        long[] ms={-1,-1,-1,-1};
        if(b.getHeight()!=720 || w<1280 || w>1920)throw new IllegalArgumentException("unsupported canvas");
        if(pixels==null || pixels.length!=w*720)pixels=new int[w*720];
        b.getPixels(pixels,0,w,0,0,w,720);
        width=w;
        currentId=id;
        active=null;craftReader.legacy=null;craftReader.fallback=null;networkX=networkY=-1;
        if(vision!=null){
            try{vision.begin(b);active=vision;}
            catch(Exception|LinkageError failure){vision.clear();reportLegacy(failure);}
        }
        if(active!=null && (active.confirm.found() || active.acceptX>=0)){
            boolean confirm=active.confirm.found();
            networkX=confirm?active.confirm.x:active.acceptX;
            networkY=confirm?active.confirm.y:495;
            return new Round.Frame(id,capture,confirm?"Confirm":"Exception","----",ms,w,0,0);
        }
        boolean legacy=cardsNeeded && active!=null;
        boolean reward=false,overview=false;
        Round.Frame pending=null;
        char[] known=null;

        int dx=0,dy=0;
        String where=locations.forWidth(w,legacy);
        Future<EntryMap.Hit> search=helper.submit(()->find("Locate",where));
        try{
            if(legacy){
                reward=active.reward();
                overview=!reward && active.overview();
                if(overview){
                    dx=active.hud.grid();dy=active.hud.cardOffset();
                    known=new char[4];
                    for(int i=0;i<4;i++)known[i]=active.card(i,dx,dy,ms);
                }else if(!reward){
                    // HudFrame remembers the readings, never an action or a prior frame.
                    pending=new Round.Frame(id,capture,"Unknown","----",ms,w,0,0);
                    active.navigation(pending);
                }
            }
        }catch(Exception|LinkageError failure){
            // A failed speculative read cannot hide an alert or authorize input.
            active=null;reward=overview=false;known=null;pending=null;
            Arrays.fill(ms,-1);
            reportLegacy(failure);
        }
        EntryMap.Hit loc=finish(search);
        if(legacy && loc.is("Unknown") && !reward && !overview)loc=find("Locate",locations.fallback(w));
        String page=loc.name.startsWith("Wait") && !loc.is("WaitFull")?"Wait":loc.name;
        if("Unknown".equals(page) && reward)page="Reward";
        else if("Unknown".equals(page) && overview)page="Overview";
        else if("Overview".equals(page)){
            dx=loc.x-153;dy=loc.y-134;
        }
        if(!cardsNeeded || !page.equals("Overview")){
            if(pending!=null && "Unknown".equals(page))return pending;
            if(known!=null)Arrays.fill(ms,-1);
            return new Round.Frame(id,capture,page,"----",ms,w,0,0);
        }
        StringBuilder cards=new StringBuilder();
        for(int i=0;i<4;i++){
            if(active!=null){
                char state=known!=null?known[i]:active.card(i,dx,dy,ms);
                if(state!='?'){cards.append(state);continue;}
            }
            EntryMap.Hit result=inspect(dx+258*(i%2),dy+270*(i/2));
            char state;
            switch(result.name){
                case "Timer":
                    Matcher m=CLOCK.matcher(result.text);
                    if(m.find()){
                        ms[i]=(Integer.parseInt(m.group(1))*3600L+Integer.parseInt(m.group(2))*60L
                                +Integer.parseInt(m.group(3)))*1000;
                        state='T';
                    }else state='C';
                    break;
                case "Locked":case "LockTitle":state='L';break;
                case "Idle":case "IdleMark":state='I';break;
                case "ClockMark":case "Partial":state='C';break;
                case "Rails":case "Product":case "Badge":state='R';break;
                default:state='?';
            }
            if(active!=null && state=='?' && active.completed(dx+258*(i%2),dy+270*(i/2)))state='R';
            cards.append(state);
        }
        return new Round.Frame(id,capture,page,cards.toString(),ms,w,dx,dy);
    }
    @Override public void close(){
        if(closed)return;
        closed=true;helper.shutdown();
        if(vision!=null)try{vision.close();}catch(Exception failure){reportLegacy(failure);}
        active=vision=null;craftReader.legacy=null;
        pixels=null;
    }
}
