package local.delta.collector;

import android.graphics.Bitmap;

/**
 * One foreground task or isolated device replay. The caller owns the profile, screenshots,
 * lifecycle and persistence. Maa can only choose a point on the current frame.
 */
final class MaaCycle {
    static final class Screen {
        final Bitmap image;
        final long id,at;
        Screen(Bitmap b,long id,long when){image=b;this.id=id;at=when;}
    }
    interface Port {
        long now();
        default long launchedAt(){return now();}
        void check()throws Exception;
        void rest(int ms)throws Exception;
        Screen capture(boolean protect,long deadline)throws Exception;
        String input(int x,int y,int endY,int duration)throws Exception;
        void progress(String text);
        default void observed(OverviewSync cards)throws Exception{}
        default void checkpoint(OverviewSync cards,Round round)throws Exception{}
        default void balance(String value,long captured)throws Exception{}
        default void skipped(String phase,long frame,String reason){}
        default void action(String phase,long id,int x,int y,Pending.Send result){}
    }
    private final Port port;
    private final MaaReader engine;
    private final Round.Mode mode;
    private final Round.Retry retry;
    final OverviewSync cards;
    final BalanceReader funds=new BalanceReader();
    private long last=-1,at=-1;
    private Screen screen;
    private boolean carried,clicked;
    String end="",stage="",balanceResult="";
    String sortWarning="";
    boolean retryable;
    Round round;
    MaaCycle(Port p,MaaReader reader,int[] levels,Round.Mode mode,Round.Retry retry){
        port=p;engine=reader;cards=new OverviewSync(levels);this.mode=mode;this.retry=retry;
    }
    private void stage(String label){
        if(!label.equals(stage)){stage=label;port.progress(stage);}
    }
    private boolean acquire(boolean protect,long deadline)throws Exception{
        port.check();
        if(carried){
            carried=false;
            if(screen!=null && port.now()-screen.at<4500)return true;
        }
        screen=port.capture(protect,deadline);
        port.check();
        long now=port.now();
        if(screen==null || screen.id<=last || screen.at<=at || screen.at>now || now-screen.at>=4500){
            screen=null;return false;
        }
        last=screen.id;at=screen.at;return true;
    }
    private void waitMore()throws Exception{
        int slow=round==null?0:round.restMs;
        if(!carried)port.rest(slow>0?slow:clicked?80:160);
        clicked=false;
    }
    private Round.Frame read(boolean during)throws Exception{
        return during?engine.readDuringRound(screen.image,last,at):engine.read(screen.image,last,at);
    }
    private Pending.Send skipped(String phase,String reason){
        port.skipped(phase,last,reason);
        return Pending.Send.NOT_SENT;
    }
    private Pending.Send reconsider(String phase){
        // A recheck can itself be the first useful result, e.g. reward or verification.
        carried=screen!=null;
        return skipped(phase,screen==null?"no fresh frame":"target changed on recheck");
    }
    private Pending.Send deliver(String phase,int x,int y,int radius,int swipe)throws Exception{
        port.check();
        if(screen==null || port.now()-at>=4500)return skipped(phase,"frame expired before location");
        // A Maa callback runs on its own thread. Only return coordinates from that thread.
        // Send on the owning task thread to preserve its cancellation, profile and service lease.
        int[] point={-1,-1,-1,0};
        String selected=swipe==0?
            engine.click(last,x,y,radius,(u,v)->{point[0]=u;point[1]=point[2]=v;return "";}) :
            engine.scroll(last,x,swipe<0,(u,v,endY,ms)->{
                point[0]=u;point[1]=v;point[2]=endY;point[3]=ms;return "";
            });
        if(!"".equals(selected) || point[0]<0 || point[1]<0){
            if("entry_frame_changed_no_input changed Maa frame".equals(selected) ||
               "entry_frame_changed_no_input changed recipe frame".equals(selected))return skipped(phase,"Maa frame changed");
            port.action(phase,last,x,y,Pending.Send.NOT_SENT);return Pending.Send.NOT_SENT;
        }
        port.check();
        if(port.now()-at>=4500)return skipped(phase,"frame expired after location");
        Pending.Send sent;
        try{
            String reply=port.input(point[0],point[1],point[2],point[3]);
            sent=InputResult.classify(reply);
            if(sent==Pending.Send.NOT_SENT && reply.startsWith("entry_frame_changed_no_input "))
                return skipped(phase,"frame changed at input");
        }catch(InterruptedException | java.util.concurrent.CancellationException cancel){
            throw cancel;
        }catch(Exception lost){
            if(!phase.startsWith("整理 · "))throw lost;
            port.check();
            sent=Pending.Send.UNKNOWN;
        }
        clicked=swipe==0 && sent==Pending.Send.SENT;
        port.action(phase,last,point[0],point[1],sent);
        return sent;
    }
    private EntryMap.View entry(long until)throws Exception{
        return acquire(false,until)?engine.arrival(read(false),false):null;
    }
    private boolean enter(boolean beforeSort,long start)throws Exception{
        EntryFlow nav=new EntryFlow(start,mode,retry);
        nav.data=engine.data;
        int log=0;
        while(nav.end.isEmpty()){
            EntryMap.View v=entry(0);
            EntryFlow.Move move=nav.step(port.now(),v,beforeSort);
            while(log<nav.log.size())stage(nav.log.get(log++));
            if(move==EntryFlow.Move.READY)return true;
            if(move==EntryFlow.Move.TAP){
                String phase="进入 · "+v.page;
                boolean network=v.is("Confirm") || v.is("Exception");
                boolean ready=true;
                if(network){
                    EntryMap.View check=entry(0);
                    ready=nav.relocate(port.now(),check);
                }
                Pending.Send result=ready?deliver(phase,nav.x,nav.y,nav.radius,0):reconsider(phase);
                nav.ack(port.now(),result);
            }
            if(nav.end.isEmpty()){
                if(!carried && !clicked && engine.data.poll!=160)port.rest(engine.data.poll);
                else waitMore();
            }
        }
        end=nav.notice.isEmpty()?nav.end:nav.notice;
        retryable=nav.retryableFailure;
        return false;
    }
    private void overview(boolean readOnly)throws Exception{
        stage("读取四站等级、产物和倒计时");
        // enter() just confirmed this exact frame. No station or reward action is scheduled here.
        long until=port.now()+(readOnly?30000:5000);
        while(true){
            if(screen!=null){
                Round.Frame f=read(true);
                if(engine.sync(f,cards,cards.missing()) && cards.finished())break;
                if(!"Overview".equals(f.page)){
                    carried=true;break;
                }
                // The round already has a per-station timeout. Do not delay other stations
                // while waiting on an unrelated occluded card. Only recheck changed levels.
                if(!readOnly && !cards.confirmingLevel())break;
            }
            if(port.now()>=until)break;
            waitMore();
            acquire(false,until);
        }
        port.check();
        port.observed(cards);
        if(readOnly && !cards.finished())port.progress("部分站点未读清，保留未确认站点原记录");
    }
    private EntryMap.View warehouse(WarehouseRoute route)throws Exception{
        return acquire(false,route.deadline(port.now()))?engine.warehouse(read(false),route):null;
    }
    private boolean sample(Round.Frame f)throws Exception{
        boolean seen;
        try{seen=engine.balance(screen.image,f,port.now(),funds);}
        catch(InterruptedException | java.util.concurrent.CancellationException cancelled){throw cancelled;}
        catch(Exception optional){port.check();return false;}
        if(seen){
            port.check();port.balance(funds.value,funds.captured);return true;
        }
        return false;
    }
    private void visitWarehouse(boolean sort)throws Exception{
        stage(sort?"前往仓库整理物品":"前往仓库读取哈夫币余额");
        funds.invalidate();
        WarehouseRoute route=new WarehouseRoute(port.now(),sort);
        boolean saved=false;
        try{
            for(;;){
                EntryMap.View v=warehouse(route);
                if(v!=null && v.is("Warehouse") && !saved && route.inReadingWindow(port.now()))
                    saved=sample(v.frame);
                boolean sorting=route.sorting();
                WarehouseRoute.Step move=route.step(port.now(),v,saved);
                if(sorting && !route.sorting()){
                    port.progress(route.sort.result);
                    if(route.sort.failed())sortWarning=route.sort.result;
                    stage("读取整理后的哈夫币余额");
                }
                if(move==WarehouseRoute.Step.END)break;
                if(move==WarehouseRoute.Step.TAP){
                    EntryMap.View check=warehouse(route);
                    WarehouseSort.Action action=route.sorting()?route.sort.action:null;
                    String phase=action==null?"查余额 · "+v.page:action==WarehouseSort.Action.OPEN?
                        "整理 · 打开整理面板":action==WarehouseSort.Action.CONFIRM?"整理 · 确认整理":"整理 · 退出整理面板";
                    Pending.Send ack=route.relocate(port.now(),check)?
                        deliver(phase,route.x,route.y,route.radius,0):reconsider(phase);
                    route.ack(port.now(),ack);
                    if(action!=null && ack!=Pending.Send.NOT_SENT){clicked=false;continue;}
                }
                waitMore();
            }
            balanceResult=route.result;
        }catch(InterruptedException | java.util.concurrent.CancellationException cancelled){
            throw cancelled;
        }catch(Exception optional){
            port.check();
            balanceResult=saved?"余额已刷新，未确认返回大厅":"哈夫币识别失败，保留原记录";
        }
        if(route.sorting()){
            sortWarning="整理失败，未确认完成";
            port.progress(sortWarning);
        }
        port.progress(balanceResult);
    }
    boolean inspect(boolean flowTest)throws Exception{
        if(!enter(false,port.launchedAt()))return false;
        if(!flowTest)overview(true);
        visitWarehouse(false);
        if(!flowTest && cards.missing()==OverviewSync.ALL){
            end="未读清四站，已保留上次记录";return false;
        }
        end=flowTest?"流程测试成功 · 已确认特勤处制造总览":
            cards.finished()?"已同步四站":"已同步可识别的制造站，其余保留上次记录";
        return true;
    }
    private CraftView detail(CraftFlow flow)throws Exception{
        boolean protect=flow.verificationLength()>=0;
        if(!acquire(protect,0))return null;
        CraftView v=engine.craft(screen.image,last,at,flow);
        if(!protect && "Station".equals(v.page) && v.station==flow.station)sample(v.frame);
        return v;
    }
    private void manufacture(CraftPass pass)throws Exception{
        CraftFlow flow=pass.current();
        CraftView v=detail(flow);
        CraftFlow.Move move=pass.step(port.now(),v);
        if(!pass.active() || move==CraftFlow.Move.WAIT)return;
        boolean ready;
        if(flow.usesDecisionFrame())ready=flow.useDecision(v);
        else{
            CraftView check=detail(flow);
            ready=pass.relocate(port.now(),check);
        }
        int swipe=move==CraftFlow.Move.TO_TOP?-1:move==CraftFlow.Move.NEXT_PAGE?1:0;
        String phase="制造 · "+move;
        Pending.Send result=ready?deliver(phase,flow.x,flow.y,flow.radius,swipe):reconsider(phase);
        pass.ack(port.now(),result);
        if(result!=Pending.Send.NOT_SENT && move==CraftFlow.Move.SUBMIT)funds.invalidate();
    }
    boolean collect(CraftPass.Host plans,boolean sort)throws Exception{
        if(!enter(sort,port.launchedAt()))return false;
        if(sort){
            visitWarehouse(true);
            if("连接超时".equals(balanceResult)){end=balanceResult;retryable=true;return false;}
            if(!enter(false,port.now()))return false;
        }
        overview(false);
        round=new Round(mode,15,retry,plans==null?0:15,engine.data);
        CraftPass pass=plans==null?null:new CraftPass(round,plans);
        int printed=0;
        while(round.end.isEmpty()){
            port.check();
            if(pass!=null && pass.active())manufacture(pass);
            else{
                Round.Frame f=acquire(false,0)?read(true):null;
                if(f!=null && cards.missing()!=0)engine.sync(f,cards,cards.missing());
                Round.Action action=round.step(port.now(),f);
                if(pass!=null && round.idleStation()!=null){
                    port.checkpoint(cards,round);
                    if(pass.take(port.now()))stage(Summary.NAMES[round.station]+" · 核对制造计划");
                }else if(action!=Round.Action.WAIT && action!=Round.Action.DONE){
                    boolean ready=action==Round.Action.CLAIM || action==Round.Action.CLOSE;
                    if(!ready){
                        Round.Frame check=acquire(false,0)?read(true):null;
                        ready=round.relocate(port.now(),check);
                    }
                    String phase="领取 · "+action;
                    Pending.Send result=ready?deliver(phase,round.x,round.y,round.radius,0):reconsider(phase);
                    round.ack(port.now(),result);
                }
            }
            port.checkpoint(cards,round);
            while(printed<round.log.size())stage(round.log.get(printed++));
            if(round.end.isEmpty())waitMore();
        }
        end=round.end;
        retryable=round.retryableFailure;
        if(!"完成".equals(end))return false;
        visitWarehouse(false);
        if("连接超时".equals(balanceResult)){end=balanceResult;retryable=true;return false;}
        return true;
    }
}
