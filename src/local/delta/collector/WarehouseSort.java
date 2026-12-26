package local.delta.collector;

/** Single-tap to open the panel and confirm the game's existing selection. */
final class WarehouseSort {
    static final String KEY="sortWarehouseAtLogin";
    enum Action { OPEN, CONFIRM, BACK }
    Action action;
    private long first=-1,confirmed=-1,openingAt=-1,panelAt=-1;
    private boolean leaving;
    String result="";
    boolean finished(){return !result.isEmpty();}
    boolean failed(){return result.startsWith("整理失败");}

    // The two buttons live in different columns. Anchor to the edge inset of the
    // localized title arrow. The first crop ends well before the sell column.
    static int center(EntryMap.View v){
        return v.frame.width-v.x-(v.is("SortPanel")?88:286);
    }
    EntryMap.View locate(EntryMap.View v,EntryMap.Graph graph)throws Exception{
        if(!v.is("Warehouse") && !v.is("SortPanel"))return v;
        int width=v.frame.width;
        String evidence="";
        if(first>=0 && v.is("Warehouse") && confirmed<0){
            String msg=OverviewSync.text(graph,width/2-84,185,168,45,width);
            if(msg.replace(" ","").contains("整理成功"))evidence="整理成功";
        }
        if(evidence.isEmpty() && (v.is("Warehouse") && confirmed<0 || first>=0 && v.is("SortPanel"))){
            String label=OverviewSync.text(graph,center(v)-44,645,88,37,width);
            if("整理".equals(label.replace(" ","")))evidence="整理";
        }
        return new EntryMap.View(v.frame,v.page,v.x,v.y,evidence);
    }
    void resume(long gap){
        if(openingAt>=0)openingAt+=gap;
        if(panelAt>=0)panelAt+=gap;
        if(first>=0)first+=gap;
        if(confirmed>=0)confirmed+=gap;
    }
    void step(long now,EntryMap.View v,long elapsed){
        if(v.is("Warehouse")){
            if(leaving)result="整理失败，已退出整理面板";
            else if(confirmed>=0 || "整理成功".equals(v.heading))result="整理成功";
            else if(openingAt>=0 && now-openingAt>=10000)result="整理失败，打开整理面板超时";
            else if("整理".equals(v.heading)){
                if(openingAt<0)openingAt=now;
                if(first<0 || now-first>=2000)action=Action.OPEN;
            }else if(openingAt<0 && elapsed>=Waits.page)result="整理失败，未找到仓库整理按钮";
        }else if(v.is("SortPanel")){
            if(panelAt<0)panelAt=now;
            if(leaving || first<0 || now-panelAt>=10000)action=Action.BACK;
            else if((confirmed<0 || now-confirmed>=2000) && "整理".equals(v.heading))action=Action.CONFIRM;
        }
    }
    boolean opening(){return openingAt>=0 && panelAt<0 && !finished();}
    boolean ready(EntryMap.View v){
        return v.hasTarget() && (action==Action.BACK || "整理".equals(v.heading));
    }
    void ack(long now,Pending.Send sent){
        if(sent!=Pending.Send.NOT_SENT){
            if(action==Action.OPEN)first=now;
            else if(action==Action.CONFIRM)confirmed=now;
            else leaving=true;
        }
        action=null;
    }
}
