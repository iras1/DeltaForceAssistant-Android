package local.delta.collector;

import java.util.ArrayList;
import java.util.List;

/** Shared station decisions. The controller picks a horizontal retry point after re-location. */
final class Round {
    enum Mode { ONCE, TIMED, AUTO }
    enum Action { WAIT, CLAIM, CLOSE, UPGRADE, CANCEL_FISH, CONFIRM, OK, DONE }
    interface Retry {
        // Host supplies the existing delay, lead/lag and exclusion rules. Returns wall time.
        long plan(long now, long[] ends);
    }
    static final class Frame {
        final long id, captured;
        final int width, dx, dy, tabX, tabY;
        final String page, cards;
        final long[] left;
        Frame(long id, long captured, String page, String cards, long[] left, int width, int dx, int dy) {
            this.id = id; this.captured = captured; this.page = page;
            this.cards = cards; this.left = left; this.width = width; this.dx = dx; this.dy = dy;
            tabX=tabY=-1;
        }
        Frame(Frame source, String recoveryPage, int x, int y) {
            if(!EntryMap.recovery(recoveryPage))throw new IllegalArgumentException("unexpected recovery page");
            this.id=source.id; this.captured=source.captured; this.width=source.width;
            page=recoveryPage; cards="----"; left=new long[]{-1,-1,-1,-1}; dx=dy=0;
            tabX=x;tabY=y;
        }
        EntryMap.View tabView(){return new EntryMap.View(this,page,tabX,tabY);}
    }
    final String[] states = new String[4];
    final String[] startedRecipes = new String[4];
    private final java.util.Map<Integer,java.util.Set<String>> missingRecipes = new java.util.LinkedHashMap<>();
    void missingRecipe(int slot,String recipe){
        missingRecipes.computeIfAbsent(slot,k->new java.util.LinkedHashSet<>()).add(recipe);
    }
    boolean hasMissingRecipes(){return !missingRecipes.isEmpty();}
    // Keep temporary misses out of saved restrictions and the manufacturing timer.
    String[] reportStates(){
        String[] displayed=states.clone();
        for(java.util.Map.Entry<Integer,java.util.Set<String>> row:missingRecipes.entrySet()){
            int slot=row.getKey();
            String current=displayed[slot]==null?"":displayed[slot];
            if(current.endsWith(Summary.NOT_FOUND))current=current.substring(0,current.length()-Summary.NOT_FOUND.length());
            if(startedRecipes[slot]!=null && current.contains("已开始制造"))
                current=current.replace("已开始制造","已开始制造「"+startedRecipes[slot]+"」");
            String note="未找到配方「"+String.join("」、「",row.getValue())+"」";
            displayed[slot]=current+(current.isEmpty() || current.endsWith("，")?"":"，")+note;
        }
        return displayed;
    }
    final int[] receipts = new int[4];
    final List<String> log = new ArrayList<>(), notices = new ArrayList<>();
    final long[] ends = new long[4];
    private final boolean[] revisit = new boolean[4], failed = new boolean[4];
    private final boolean[] manufactured = new boolean[4];
    private final Mode mode;
    private final Retry retry;
    private final int enabled;
    private final int craftMask;
    // Only a host that opts in can take an idle station. A handoff is never a click.
    static final class Idle {
        final int index;
        final Frame frame;
        private Idle(int index, Frame frame) { this.index=index; this.frame=frame; }
    }
    private Idle idle;
    private final LinkGate link = new LinkGate();
    private final FinishWait finish = new FinishWait();
    private Pending pending = new Pending();
    private EntryFlow back;
    private int next, confirmed;
    private final String stationOrder;
    private int stationAtIndex(int index){return stationOrder.charAt(index)-'0';}
    int station = -1, examined = -1, x, y;
    long retryAt;
    boolean retryableFailure;
    String end = "";
    private long lastId = -1, lastCapture = -1, previousNow = -1;
    private long blocked = -1, stationAt = -1, lastClose = -1, afterSend = -1;
    int restMs;
    private int lastOwner = -1;
    int offsetX,radius;
    private int closeTaps;
    private boolean rewardOpen, issued;
    private Action proposal = Action.WAIT;

    Round(Mode mode, int enabled, Retry retry) {
        this(mode,enabled,retry,0);
    }
    Round(Mode mode, int enabled, Retry retry, int craftMask) {
        this(mode,enabled,retry,craftMask,GameData.BUILTIN);
    }
    Round(Mode mode, int enabled, Retry retry, int craftMask, GameData data) {
        stationOrder=data.order;
        this.mode = mode; this.enabled = enabled; this.retry = retry;
        this.craftMask=craftMask & enabled & 15;
    }
    private boolean planned() {
        return station>=0 && (craftMask & (1<<station))!=0;
    }
    Idle idleStation() { return idle; }
    void interrupt(Idle owned,long now,String failure,boolean started) {
        if(owned==null || owned!=idle || !end.isEmpty() || now<previousNow)
            throw new IllegalStateException("invalid interrupted handoff");
        status(started?"已开始制造，时间待复查":"制造中断，"+failure);
        log.add(name()+" · "+states[station]);
        end(failure,now);
    }
    // One station failed, not the round. Look at its card once more, then leave it for the next round.
    private final boolean[] interrupted=new boolean[4];
    private boolean leftStation,astray;
    private int detours;
    void skip(Idle owned,long now,String failure,boolean started) {
        if(owned==null || owned!=idle || !end.isEmpty() || now<previousNow)
            throw new IllegalStateException("invalid interrupted handoff");
        idle=null;leftStation=true;
        previousNow=afterSend=now;
        // Another look cannot free storage. Report it with the other full stations and continue.
        if(Summary.REFILL_FULL.equals(failure)){
            status(failure);
            manufactured[station]=true;
            advance(now);
            return;
        }
        log.add(name()+" · 制造中断，"+failure);
        if(!interrupted[station]){
            interrupted[station]=true;stationAt=now;
            return;
        }
        status(started?"已开始制造，时间待复查":"制造中断，"+failure);
        manufactured[station]=failed[station]=true;
        advance(now);
    }
    // The host navigates back to the overview. Every later decision uses a new frame.
    boolean lost(long now) {
        if(!end.isEmpty() || idle!=null || issued)return false;
        if(!leftStation && !(astray && blocked>=0 && now-blocked>=Waits.astray && detours<3))return false;
        if(!leftStation)detours++;
        leftStation=astray=false;
        pending.pause(now);
        return true;
    }
    void returned(long now) {
        previousNow=stationAt=now;
        blocked=-1;back=null;
        pending.resume(now);
        log.add("已回到制造总览，继续其余制造站");
    }
    void abandon(long now,String why,boolean retryable) {
        previousNow=now;
        retryableFailure|=retryable;
        end(why,now);
    }
    // The caller supplies a result, not a gesture. An interrupted opening can return
    // to this station for a fresh read (e.g. a late reward on the second image).
    void resume(Idle owned, long now, String outcome, long endAt) {
        if (owned==null || owned!=idle || !end.isEmpty() || now<previousNow || endAt<0)
            throw new IllegalStateException("invalid station handoff");
        idle=null;
        previousNow=afterSend=now;
        if(outcome==null)return;
        status(outcome);
        ends[station]=endAt;
        manufactured[station]=true;
        revisit[station]=endAt>0;
        log.add(name()+" · "+outcome);
        advance(now);
    }
    private String name() { return Summary.NAMES[station]; }
    private String received() {
        return receipts[station] > 1 ? "已领取 " + receipts[station] + " 次" : "已领取";
    }
    private void status(String value) {
        states[station] = receipts[station] == 0 ? value :
                value.equals("空闲") ? received() : received() + "，" + value;
    }
    private void count(String reason) {
        receipts[station]++; confirmed++;
        lastOwner = station;
        states[station] = received();
        log.add(name() + " · " + received() + " · " + reason);
        if (receipts[station] > 1) log.add(name() + " · 同一制造站多次领取奖励，待核实");
        pending = new Pending();
        ends[station] = 0;
    }
    private void select(int i, long now) {
        station = i;
        stationAt = now;
        pending = new Pending();
        if (i >= 0) revisit[i] = false;
    }
    private void advance(long now) { select(-1, now); }
    private Action pageTimeout(String why,long now){
        retryableFailure=true;
        return end(why,now);
    }
    private Action end(String why, long now) {
        idle=null;
        end = why;
        boolean timeout = "连接超时".equals(why);
        retryableFailure|=timeout;
        if (timeout && mode == Mode.AUTO && retry != null) retryAt = retry.plan(now, ends.clone());
        String notice = Summary.build(timeout, timeout?reportStates():states, retryAt);
        if (!notice.isEmpty()) notices.add(notice);
        if (!timeout) {
            for (int i=0;i<4;i++) if (failed[i]) notices.add(Summary.NAMES[i] + " · " + states[i]);
            if (!"完成".equals(why)) notices.add(why);
        }
        log.add(why);
        return Action.DONE;
    }
    private Action propose(Action action, int u, int v) {
        issued = true;
        switch(action) {
            case CLAIM: radius=pending.active()?8:0;break;
            case CLOSE: radius=closeTaps>0?8:0;break;
            case CONFIRM: radius=link.confirmRadius();break;
            case UPGRADE: case CANCEL_FISH: radius=back.radius;break;
            default: radius=0;
        }
        x = u; y = v;offsetX=0;
        return proposal = action;
    }
    // Only transitions requiring revalidation call relocate. Claims and reward closes use propose coordinates.
    // An observation that changed the target is returned to step(), never discarded.
    boolean relocate(long now, Frame check) {
        if (!issued || check==null || check.id<=lastId || check.captured<=lastCapture || check.captured>now)
            return false;
        switch(proposal) {
            case CLAIM:
                if (!"Overview".equals(check.page) || check.cards.charAt(station)!='R' ||
                        !pending.inWindow(now)) return false;
                x=269+check.dx+258*(station%2); y=260+check.dy+270*(station/2);
                break;
            case CLOSE:
                if (!"Reward".equals(check.page) || !rewardOpen) return false;
                x=check.width/2; y=676; break;
            case UPGRADE: case CANCEL_FISH:
                if (back==null || !back.relocate(now,check.tabView())) return false;
                x=back.x; y=back.y; radius=back.radius; break;
            case CONFIRM:
                if (!"Confirm".equals(check.page) || !link.inWindow(now)) return false;
                x=check.width/2+160; y=495; break;
            case OK:
                if (!"Exception".equals(check.page) || !link.inWindow(now)) return false;
                x=check.width/2+10; y=495; break;
            default:return false;
        }
        return true;
    }
    void ack(long now, Pending.Send result) {
        if (!issued || now < previousNow) throw new IllegalStateException("unexpected acknowledgement");
        issued = false;
        if (proposal == Action.CLAIM) {
            pending.sent(now, result);
            if (result != Pending.Send.NOT_SENT) {
                lastOwner=-1;
                status(Summary.UNKNOWN);
            }
        }
        if (proposal == Action.CLOSE) {
            if(result==Pending.Send.SENT)closeTaps++;
        }
        if (proposal == Action.UPGRADE || proposal == Action.CANCEL_FISH) back.ack(now,result);
        if (result == Pending.Send.NOT_SENT) {
            if (proposal == Action.CONFIRM) link.notSent(LinkGate.Decision.CONFIRM);
            if (proposal == Action.OK) link.notSent(LinkGate.Decision.OK);
        } else afterSend = now;
        log.add((examined < 0 ? "" : Summary.NAMES[examined] + " · ") + proposal + " " + result);
    }
    private Action unmatched(long now, String cause) {
        pending.interrupt();
        if (blocked < 0) blocked = now;
        return now - blocked >= Waits.page ? pageTimeout(cause, now) : Action.WAIT;
    }
    Action cancel(long now) {
        if (!end.isEmpty()) return Action.DONE;
        return end("测试中止", now);
    }
    // The finished station was confirmed on this overview. Its other cards are just as new.
    void sameFrame(Frame f) { afterSend=f.captured-1; }
    private Action inspect(long now, Frame f) {
        if (station < 0) {
            while (next < 4 && (enabled & (1 << stationAtIndex(next))) == 0) next++;
            if (next < 4) select(stationAtIndex(next++), now);
            else {
                long[] left = {-1,-1,-1,-1};
                for (int i = 0; i < 4; i++) if (revisit[i]) {
                    char current = f.cards.charAt(i);
                    // A deadline alone can never make an item claimable.
                    if (current == 'R') left[i] = 0;
                    else if (current == 'T' && f.left[i] >= 0) {
                        ends[i] = f.captured + f.left[i];
                        left[i] = Math.max(1, ends[i] - now);
                        if (receipts[i] == 0 && !manufactured[i]) states[i] = "制造中，剩余 " + f.left[i]/1000 + " 秒";
                    } else if (current == 'I' || current == 'L') {
                        ends[i] = 0;
                        if (receipts[i] == 0 && !manufactured[i]) states[i] = current == 'I' ? "空闲" : "未解锁";
                        revisit[i] = false;
                    } else if (ends[i] > 0) left[i] = Math.max(1, ends[i] - now);
                }
                int pick = finish.choose(now, left, confirmed);
                if (pick == FinishWait.DONE) return end("完成", now);
                if (pick == FinishWait.WAIT) {
                    restMs=finish.restMs;
                    return Action.WAIT;
                }
                select(pick, now);
            }
        }
        examined = station;
        char state = f.cards.charAt(station);
        Pending.Outcome result = pending.observe(now, f.captured, state=='T' && f.left[station]<0 ? 'C' : state);
        if (result == Pending.Outcome.IDLE) {
            count("待领取转为空闲");
            revisit[station] = true;
            if (!planned()) advance(now);
        } else if (result == Pending.Outcome.TIMER && f.left[station]>=0) {
            ends[station]=f.captured+f.left[station];
            status(Summary.UNKNOWN+"，制造中，剩余 "+f.left[station]/1000+" 秒");
            log.add(name()+" · "+states[station]);
            advance(now);
        } else if (result == Pending.Outcome.FAIL || result == Pending.Outcome.UNCONFIRMED) {
            status(result == Pending.Outcome.FAIL ? "重试后仍待领取" : Summary.UNKNOWN);
            failed[station] = true;
            log.add(name() + " · " + states[station]);
            advance(now);
        } else if (!pending.active() && state == 'R' && !pending.inWindow(now)) {
            status("未能发出领取");
            failed[station] = true;
            log.add(name() + " · 未能发出领取");
            advance(now);
        } else if (result == Pending.Outcome.SEND) {
            return propose(Action.CLAIM, 269 + f.dx + 258 * (station%2), 260 + f.dy + 270 * (station/2));
        } else if (!pending.active()) {
            if (state == 'R') {
                if (receipts[station] == 0) status("待领取");
            } else if (state == '?' && now - stationAt < 30000) return Action.WAIT;
            else {
                if (state == 'T' && f.left[station] >= 0) {
                    ends[station] = f.captured + f.left[station];
                    status("制造中，剩余 " + f.left[station]/1000 + " 秒");
                    revisit[station] = true;
                } else {
                    status(state == 'I' ? "空闲" : state == 'L' ? "未解锁" :
                            state == 'C' ? "制造中，时间未读清" : "状态未识别");
                    revisit[station] = state == 'C' || state == 'I' && receipts[station] > 0;
                    if (state=='I' && planned()) {
                        idle=new Idle(station,f);
                        return Action.WAIT;
                    }
                }
                // One overview shows all four cards. Continue with the next station on it.
                advance(now);
                return inspect(now, f);
            }
        }
        return Action.WAIT;
    }
    Action step(long now, Frame f) {
        if (!end.isEmpty()) return Action.DONE;
        if (issued || now < previousNow) throw new IllegalStateException("invalid step order");
        if (idle!=null) return Action.WAIT;
        previousNow = now;
        restMs=0;
        examined = station;
        boolean fresh = f != null && f.id > lastId && f.captured > lastCapture
                && f.captured > afterSend && f.captured <= now;
        String page = fresh ? f.page : "Stale";
        if (fresh) { lastId = f.id; lastCapture = f.captured; }
        if (("Full".equals(page) || "WaitFull".equals(page)) && pending.active()) {
            status(Summary.FULL);
            log.add(name() + " · " + Summary.FULL);
            advance(now);
        }
        LinkGate.Decision network = link.step(now, "WaitFull".equals(page) ? "Wait" : page,
                "Overview".equals(page) || "Reward".equals(page) || EntryMap.recovery(page));
        if (network != LinkGate.Decision.PASS) {
            pending.pause(now);
            if(back!=null)back.pauseClock(now);
            blocked = -1;
            switch (network) {
                case EXPIRED: return end("连接超时", now);
                case OK: return propose(Action.OK, f.width / 2 + 10, 495);
                case CONFIRM: return propose(Action.CONFIRM, f.width / 2 + 160, 495);
                case RESUME:
                    log.add("已恢复连接，重新识别");
                    if(back!=null)back.resume(now);
                    pending.resume(now); stationAt = now;
                    break;
                default: break;
            }
            return Action.WAIT;
        }
        // Navigation may intervene after an already-dispatched claim. Keep this
        // round, its pending result and ordinary retry count. Never replay on a tab.
        if (EntryMap.recovery(page) || back!=null && ("Unknown".equals(page) || !fresh)) {
            pending.interrupt();
            blocked=-1;
            if(back==null)back=new EntryFlow(now,mode,null);
            EntryFlow.Move move=back.step(now,fresh?f.tabView():null);
            if(move==EntryFlow.Move.TAP)
                return propose("FishPrompt".equals(page)?Action.CANCEL_FISH:Action.UPGRADE,back.x,back.y);
            if(move==EntryFlow.Move.END) {
                retryableFailure=back.retryableFailure;
                if(retryableFailure && mode==Mode.AUTO && retry!=null)retryAt=retry.plan(now,ends.clone());
                return end(back.end,now);
            }
            return Action.WAIT;
        }
        if(back!=null && ("Overview".equals(page) || "Reward".equals(page))){
            back=null;
            log.add("已退出其他特勤处页，按新画面核对领取结果");
        }
        if (!fresh) return unmatched(now, "读取不到新画面");
        if ("Full".equals(page)) {
            return unmatched(now, "仓库提示未消失");
        }
        if ("Error".equals(page)) return unmatched(now, "领取错误提示未消失");
        if ("Reward".equals(page)) {
            if (pending.active()) {
                count("获得奖励");
                rewardOpen = true;
                blocked = now; lastClose = -1; closeTaps=0;
            } else if (!rewardOpen && lastOwner >= 0) {
                // An already credited claim can still expose a late or flickering popup.
                // No new claim has been dispatched, so it can never be a second receipt.
                log.add(Summary.NAMES[lastOwner]+" · 已确认的奖励再次显示，仅关闭");
                rewardOpen=true; lastClose=-1; closeTaps=0; blocked=now;
                pending.interrupt();
            }
            if (!rewardOpen) {
                log.add("未确认归属的奖励，仅关闭");
                rewardOpen=true; lastClose=-1; closeTaps=0; blocked=now;
            }
            examined=lastOwner;
            if (blocked < 0) blocked = now;
            if (now - blocked >= Waits.page) return pageTimeout("奖励画面未关闭", now);
            if (lastClose < 0 || now - lastClose >= 1000) {
                lastClose = now;
                return propose(Action.CLOSE, f.width/2, 676);
            }
            return Action.WAIT;
        }
        if (!"Overview".equals(page)) {
            astray="Unknown".equals(page);
            return unmatched(now, "未恢复制造总览");
        }
        astray=false;
        if (rewardOpen) {
            rewardOpen = false;
            pending.interrupt(); stationAt = now;
        }
        blocked = -1;
        return inspect(now, f);
    }
}
