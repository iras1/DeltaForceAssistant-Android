package local.delta.collector;

import local.delta.bridge.ScriptHost;

/** Records of one round. Persist only evidence from this round. Never infer a receipt from a deadline. */
final class SnapshotCommit {
    private final ScriptHost app;
    private final String[] previous=new String[4],started=new String[4];
    private final int[] receiptAtStart=new int[4];
    SnapshotCommit(ScriptHost app){this.app=app;}
    int[] levels(){
        int[] values=new int[4];
        for(int i=0;i<4;i++)values[i]=app.level(i);
        return values;
    }
    void started(int i,String name,int receipts){
        started[i]=name;receiptAtStart[i]=receipts;
    }
    void save(OverviewSync cards,Round round){
        for(int i=0;i<4;i++){
            OverviewSync.Slot s=cards.slots[i];
            if(s.change!=0 && s.change!=app.level(i))app.level(i,s.change);
            String state=s.status(),name=s.item;
            long end=s.end;
            boolean updated=round!=null && round.states[i]!=null;
            boolean made=round!=null && started[i]!=null && receiptAtStart[i]==round.receipts[i];
            if(updated || made){
                String note=round.states[i];
                end=round.ends[i];
                if(made){
                    name=started[i];state=end>0?"制造中":"已开始制造，时间待复查";
                }else if(end>0){
                    state="制造中";
                    if(name.isEmpty() || round.receipts[i]>0)name=OverviewSync.UNREAD;
                }else if(note.endsWith(Summary.RESTRICTED)){
                    // Derive the warning from RecipeAccess so manual reset takes effect immediately.
                    state=round.receipts[i]>0?"已领取":"空闲";name="";
                }else if(note.endsWith(Summary.NOT_FOUND)){
                    state=note;name="";
                }else if(note.endsWith(Summary.REFILL_FULL)){
                    state=note;name="";
                }else if(note.endsWith(StationLevel.LOCKED)){
                    state=StationLevel.LOCKED;name=app.recipe(i);
                }else if(note.contains(Summary.FULL) || note.contains("仍待领取") || note.contains("未能发出领取")){
                    state=note;
                }else if(note.contains(Summary.UNKNOWN) || note.contains("结果待") ||
                        note.contains("未识别") || note.contains("时间未读清") || note.contains("中断")){
                    state=note.contains("待复查")?note:note+"，待复查";
                    if(round.receipts[i]>0)name="";
                }else{
                    state=note;
                    if("空闲".equals(note) || "未解锁".equals(note) || round.receipts[i]>0)name="";
                }
            }else if(s.captured<0)continue;
            String stamp=state+'\n'+name+'\n'+end;
            if(stamp.equals(previous[i]))continue;
            app.record(i,state,name,end,made);
            previous[i]=stamp;
        }
    }
}
