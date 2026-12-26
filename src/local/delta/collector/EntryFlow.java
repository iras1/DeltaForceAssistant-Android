package local.delta.collector;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;

/** Navigation never manufactures, claims or changes a channel. A ready result unlocks a separate round. */
final class EntryFlow {
    enum Move { WAIT, TAP, READY, END }
    private final LinkGate link=new LinkGate();
    private final Round.Mode mode;
    private final Round.Retry retry;
    private final HashMap<String,Long> taps=new HashMap<>();
    private String current="Boot", lastTap="", pending="";
    private long since, boot, loading=-1, paused=-1, sent=-1;
    private long lastId=-1, captured=-1, nowAt=-1;
    private boolean uncertain, issued, loginLast, modeSelected;
    private int moves,sameButton;
    int x,y,offsetX,radius;
    long retryAt;
    boolean retryableFailure;
    String end="",notice="";
    final List<String> log=new ArrayList<>();
    EntryFlow(long start,Round.Mode mode,Round.Retry retry) {
        since=boot=start;this.mode=mode;this.retry=retry;
    }
    // Mid-round the game is already running. Do not grant a cold start again.
    void midRound(){current="Unknown";}
    static String label(String page){
        switch(page){
            case "Boot":return "启动游戏";
            case "Loading":return "进入烽火地带后加载";
            case "Login":return "游戏登录选择页";
            case "Play":case "OtherMode":case "Select":return "模式选择";
            case "Enter":return "进入游戏确认";
            case "News":return "重返行动";
            case "Duty":return "执勤报道";
            case "ResourceNotice":return "活动通知";
            case "Notice":return "活动弹窗";
            case "Observation":return "设备安全风险 · 已进入观察期";
            case "Lobby":return "大厅特勤处入口";
            case "Upgrade":return "切回升级制造";
            case "FishPrompt":return "取消钓鱼资源下载";
            case "Station":return "制造站详情";
            case "Warehouse":return "仓库返回大厅";
            case "Sheet":return "一键补齐清单";
            case "Reward":return "启动前已有的奖励";
            case "Overview":return "制造总览";
            case "Wait":return "正在重新连接";
            case "Confirm":return "确认重连";
            case "Exception":return "网络异常";
            case "Full":return "仓库提示";
            case "Error":return "错误提示";
            case "Stale":return "未取得新画面";
            default:return "未识别画面";
        }
    }
    private static String identity(String page){
        return ("Play".equals(page) || "Select".equals(page) || "OtherMode".equals(page))?"Play":page;
    }
    static boolean visible(String page){
        switch(page) {
            case "Stale":case "Unknown":case "Wait":case "Confirm":case "Exception":
            case "Full":case "Error":return false;
            default:return true;
        }
    }
    private Move finish(String message, long now, boolean retryable) {
        retryableFailure=retryable;
        if(retryable && mode==Round.Mode.AUTO && retry!=null)retryAt=retry.plan(now,new long[4]);
        end=message;
        notice="连接超时".equals(message)?Summary.build(true,new String[4],retryAt):message;
        log.add(end);
        return Move.END;
    }
    void cancel(long now) {
        if(end.isEmpty())finish("导航已取消",now,false);
    }
    private long deadline(String page) {
        // The loading window starts with the first acknowledged transition attempt.
        // Repeated taps can never extend it. A still-visible mode button keeps the page budget.
        if(!visible(page) && loading>=0)return loading+Waits.load;
        if(!visible(page) && current.equals("Login") && !loginLast)return boot+Waits.boot;
        return since+("Boot".equals(current)?Waits.boot:Waits.page);
    }
    private Move timeout(String page,long now) {
        if(current.equals("Login") && loginLast)
            return finish("登录选择页超时"+(page.equals("Stale")?"，未取得新画面":"")+"，请手动登录，已跳过本轮",now,false);
        String stage=loading>=0 && !visible(page)?"Loading":
                current.equals("Login") && !visible(page)?"Boot":current;
        String reason=page.equals("Stale")?"读取不到新画面":uncertain?"手势结果未确认":
                !visible(page)?"未识别到下一页":moves>0?"手势已发出，页面未变化":
                "目标未识别或手势未发出";
        return finish(label(stage)+"超时 · "+reason,now,true);
    }
    void pauseClock(long now){if(paused<0)paused=now;}
    void resume(long now){
        if(paused<0)return;
        long gap=now-paused;
        since+=gap; boot+=gap;
        if(loading>=0)loading+=gap;
        paused=-1;
        log.add("已恢复连接，继续页面剩余时间");
    }
    private void target(EntryMap.View v) {
        radius=v.is("Confirm")?link.confirmRadius():
            RetryAim.button(pending,pending.equals(lastTap)?sameButton:0);
        x=v.x;y=v.y;offsetX=0;
    }
    GameData data=GameData.BUILTIN;
    private int repeatMs(String page) {
        switch(page) {
            case "Lobby":case "Select":case "Reward":return 1000;
            case "Play":case "Enter":return data.modeRepeat;
            default:return data.repeat;
        }
    }
    private Move propose(EntryMap.View v) {
        pending=v.page;issued=true;target(v);
        return Move.TAP;
    }
    Move step(long now,EntryMap.View v) {
        return step(now,v,false);
    }
    Move step(long now,EntryMap.View v,boolean beforeSort) {
        if(!end.isEmpty())return "已进入制造总览".equals(end)?Move.READY:Move.END;
        if(issued || now<nowAt)throw new IllegalStateException("navigation order");
        nowAt=now;
        boolean fresh=v!=null && v.frame.id>lastId && v.frame.captured>captured &&
                v.frame.captured>sent && v.frame.captured<=now;
        String page=fresh?v.page:"Stale";
        if(fresh){lastId=v.frame.id;captured=v.frame.captured;}
        LinkGate.Decision gate=link.step(now,page,visible(page));
        if(gate!=LinkGate.Decision.PASS) {
            pauseClock(now);
            if(gate==LinkGate.Decision.EXPIRED)return finish("连接超时",now,true);
            if(gate==LinkGate.Decision.CONFIRM || gate==LinkGate.Decision.OK)return propose(v);
            if(gate!=LinkGate.Decision.RESUME)return Move.WAIT;
            resume(now);
        }
        if(beforeSort && ("Overview".equals(page) || "Lobby".equals(page) || "Warehouse".equals(page))){
            log.add("已识别"+label(page));
            return Move.READY;
        }
        if("Overview".equals(page)) {
            log.add(end="已进入制造总览");
            return Move.READY;
        }
        if(fresh)loginLast=page.equals("Login");
        if(visible(page) && !current.equals(identity(page))){
            current=identity(page);since=now;loading=-1;moves=0;
            modeSelected="Play".equals(page);
            lastTap="";uncertain=false;log.add("已识别"+label(page));
        }else if("Play".equals(page) && !modeSelected){
            // Credit a mode change once, never a tap or flickering title.
            modeSelected=true;since=now;moves=0;uncertain=false;
        }
        if(now>=deadline(page))return timeout(page,now);
        if(!fresh || !v.hasTarget() || !visible(page))return Move.WAIT;
        Long prior=taps.get(page);
        if(prior!=null && now-prior<repeatMs(page))return Move.WAIT;
        // A picture taken right after the tap still shows the popup. By the time it is read, the lobby is behind the cross.
        if(prior!=null && "Notice".equals(page) && v.frame.captured-prior<2000)return Move.WAIT;
        return propose(v);
    }
    boolean relocate(long now,EntryMap.View v) {
        if(!issued || v==null || !pending.equals(v.page) || !v.hasTarget() ||
                v.frame.id<=lastId || v.frame.captured<=captured || v.frame.captured>now)return false;
        if(link.active()?!link.inWindow(now):now>=deadline(pending))return false;
        lastId=v.frame.id;captured=v.frame.captured;
        target(v);
        return true;
    }
    void ack(long now,Pending.Send result) {
        if(!issued || now<nowAt)throw new IllegalStateException("no pending navigation action");
        issued=false;
        boolean network=pending.equals("Confirm") || pending.equals("Exception");
        if(result==Pending.Send.NOT_SENT) {
            if(network)link.notSent(pending.equals("Confirm")?LinkGate.Decision.CONFIRM:LinkGate.Decision.OK);
        }else{
            sent=now;
            if(!network) {
                sameButton=pending.equals(lastTap)?sameButton+1:1;
                lastTap=pending;
                taps.put(pending,now);
                uncertain=result==Pending.Send.UNKNOWN;
                moves++;
                if((pending.equals("Play") || pending.equals("Enter")) && loading<0)loading=now;
            }
        }
        String reason=result==Pending.Send.SENT?"已发送":result==Pending.Send.NOT_SENT?"未发送":"发送结果未知";
        log.add(label(pending)+" · "+reason);
    }
}
