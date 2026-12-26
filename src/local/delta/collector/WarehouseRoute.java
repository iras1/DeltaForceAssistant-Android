package local.delta.collector;

/** Shared menu and network recovery. Sorting is opt-in only on the initial visit. */
final class WarehouseRoute {
    enum Step { WAIT, TAP, END }
    private final LinkGate net=new LinkGate();
    final WarehouseSort sort;
    boolean sorting(){return sort!=null && !sort.finished();}
    private long since,paused=-1,lastId=-1,lastCapture=-1,lastTap=-1;
    private int repeats;
    private String previous="",proposed="",sent="";
    private boolean visited,exit;
    int x,y,radius;
    String result="";
    WarehouseRoute(long now){this(now,false);}
    WarehouseRoute(long now,boolean tidy){since=now;sort=tidy?new WarehouseSort():null;}
    boolean inReadingWindow(long now){
        return !sorting() && !exit && !net.active() && (!visited || now-since<Waits.balance);
    }
    long deadline(long now){
        if(net.active())return now+1000;
        long limit=visited && !exit && !sorting()?Waits.balance:Waits.page;
        return Math.max(now+1,Math.min(now+1200,since+limit));
    }
    static EntryMap.View locate(EntryMap.View v,EntryMap.Graph g)throws Exception{
        Round.Frame f=v.frame;
        if(v.is("Overview")){
            EntryMap.Hit back=g.run("NavFront","{\"NavFront\":{\"next\":[\"NavBack\",\"Unknown\"]},"+
                "\"NavBack\":{\"roi\":[0,0,"+(380+(f.width-1280)/2)+",95]}}");
            if(back.is("NavBack"))return new EntryMap.View(f,"Overview",back.x+18,back.y+17);
        }
        if(v.is("Lobby")){
            // Locate the whole bar by the service label, then verify the warehouse label itself.
            int center=v.x-500;
            String label=OverviewSync.text(g,center-38,v.y-19,76,38,f.width);
            return new EntryMap.View(f,"Lobby","仓库".equals(label.replace(" ",""))?center:-1,v.y);
        }
        if(v.is("Warehouse") || v.is("Confirm") || v.is("Exception") || v.is("Wait") || v.is("Observation") || v.is("ResourceNotice"))return v;
        return new EntryMap.View(f,"Unknown",-1,-1);
    }
    private Step finish(String text){result=text;return Step.END;}
    private Step offer(EntryMap.View v){
        proposed=v.page;x=v.x;y=v.y;
        radius=v.is("Confirm")?net.confirmRadius():RetryAim.button(v.page,sent.equals(v.page)?repeats:0);
        aimSort(v);
        return Step.TAP;
    }
    private void aimSort(EntryMap.View v){
        if(!sorting() || sort.action==null || sort.action==WarehouseSort.Action.BACK)return;
        x=WarehouseSort.center(v);y=664;radius=0;
    }
    Step step(long now,EntryMap.View v,boolean saved){
        if(!result.isEmpty())return Step.END;
        if(!proposed.isEmpty())throw new IllegalStateException("balance action not acknowledged");
        boolean valid=v!=null && v.frame.id>lastId && v.frame.captured>lastCapture &&
            v.frame.captured>lastTap && v.frame.captured<=now;
        String page=valid?v.page:"Stale";
        if(valid){lastId=v.frame.id;lastCapture=v.frame.captured;}
        boolean normal="Overview".equals(page)||"Lobby".equals(page)||"Warehouse".equals(page)||"Observation".equals(page)||"ResourceNotice".equals(page)
            || sorting() && "SortPanel".equals(page);
        LinkGate.Decision network=net.step(now,page,normal);
        if(network==LinkGate.Decision.RESUME){
            if(sorting())sort.resume(now-paused);
            since+=now-paused;paused=-1;
        }else if(network!=LinkGate.Decision.PASS){
            if(paused<0)paused=now;
            if(network==LinkGate.Decision.EXPIRED)return finish("连接超时");
            if(network==LinkGate.Decision.OK || network==LinkGate.Decision.CONFIRM)return offer(v);
            return Step.WAIT;
        }
        if(normal && !previous.equals(page)){
            previous=page;since=now;
        }
        if("Observation".equals(page) || "ResourceNotice".equals(page)){
            if(now-since>=Waits.page)return finish("通知未关闭");
            return !v.hasTarget() || sent.equals(page) && now-lastTap<800?Step.WAIT:offer(v);
        }
        if("Lobby".equals(page) && visited)return finish(saved?"已刷新哈夫币余额":"哈夫币识别失败，保留原记录");
        if("Warehouse".equals(page) || "SortPanel".equals(page))visited=true;
        if(sorting() && visited){
            boolean searching=!sort.opening();
            if(normal)sort.step(now,v,now-since);
            if(searching && sort.opening())since=now;
            if(sort.action!=null){
                if(now-since>=Waits.page+2000){sort.action=null;return finish("整理失败，返回仓库超时");}
                if(sort.action==WarehouseSort.Action.BACK && sent.equals(page) && now-lastTap<2000){
                    sort.action=null;return Step.WAIT;
                }
                if(!sort.ready(v)){sort.action=null;return Step.WAIT;}
                return offer(v);
            }
            if(sorting())return now-since>=Waits.page?finish("整理失败，未确认仓库画面"):Step.WAIT;
            since=now;
        }
        // A covered or dropped frame must not extend the OCR window. Still re-locate
        // the back arrow on a fresh warehouse frame before issuing any return gesture.
        if(visited && !exit && (saved || now-since>=Waits.balance)){exit=true;since=now;}
        if(visited && !exit)return Step.WAIT;
        if(now-since>=Waits.page)return finish(saved?"余额已刷新，返回大厅超时":"读取余额路径超时，保留原记录");
        if(!normal || !v.hasTarget() || visited && !v.is("Warehouse"))return Step.WAIT;
        if(sent.equals(page) && now-lastTap<2000)return Step.WAIT;
        return offer(v);
    }
    boolean relocate(long now,EntryMap.View v){
        if(v==null || proposed.isEmpty() || !v.is(proposed) || !v.hasTarget() ||
                v.frame.id<=lastId || v.frame.captured<=lastCapture || v.frame.captured>now)return false;
        boolean tidy=sorting() && sort.action!=null;
        if(net.active()?!net.inWindow(now):now-since>=Waits.page+(tidy?2000:0))return false;
        if(tidy && !sort.ready(v))return false;
        lastId=v.frame.id;lastCapture=v.frame.captured;x=v.x;y=v.y;
        aimSort(v);
        return true;
    }
    void ack(long now,Pending.Send result){
        if(proposed.isEmpty())throw new IllegalStateException("unexpected warehouse reply");
        if(sorting() && sort.action!=null){
            if(sort.action==WarehouseSort.Action.BACK && result!=Pending.Send.NOT_SENT){
                repeats=sent.equals(proposed)?repeats+1:1;
                sent=proposed;
            }
            sort.ack(now,result);
            if(result!=Pending.Send.NOT_SENT)lastTap=now;
        }else if(result==Pending.Send.NOT_SENT){
            if("Confirm".equals(proposed))net.notSent(LinkGate.Decision.CONFIRM);
            if("Exception".equals(proposed))net.notSent(LinkGate.Decision.OK);
        }else{
            repeats=sent.equals(proposed)?repeats+1:1;
            sent=proposed;lastTap=now;
        }
        proposed="";
    }
}
