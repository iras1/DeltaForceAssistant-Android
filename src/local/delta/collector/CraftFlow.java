package local.delta.collector;

import java.util.ArrayList;
import java.util.List;
import static local.delta.collector.StartCheck.Button;

/** One station selected by Round. Re-locate every input on a newer frame.
 *  Prices, priorities, level exclusions and ordering are supplied by the local host. */
final class CraftFlow {
    enum Move { WAIT, OPEN, SELECT, TO_TOP, NEXT_PAGE, FILL, SUBMIT, CLOSE, START,
                BACK, FOCUS_VERIFY, CONFIRM_VERIFY, RECONNECT, OK, DONE, RESCAN, INTERRUPTED }
    final Round.Idle idle;
    final List<String> log=new ArrayList<>();
    final int station;
    private final String[] targets;
    private final long[] caps;
    private int index;
    private final LinkGate link=new LinkGate();
    private StartCheck start=new StartCheck();
    private RecipeSearch search=new RecipeSearch();
    private RefillCheck sheet;
    private final PaymentCheck.Editor editor;
    private PaymentCheck verification;
    private RefillCheck.Decision quote;
    java.util.function.Consumer<String> restricted=ignored->{},missing=ignored->{};
    private final java.util.Set<String> skipped=new java.util.HashSet<>();
    private boolean detail,returning,closeSheet,skipAfterClose,credited,opened;
    private long latestId,latestCapture,lastSend=-1,previous=-1,paused=-1,stalled=-1;
    private long progressAt,fillAt=-1,missingAt=-1,selectedAt=-1,lastNav=-1,blockedAt=-1;
    private String lastRows="",lastPage="",reason="";
    private int navCount;
    private Move lastMove,proposed,terminal;
    private CraftView verified;
    private String proposedRows;
    private boolean reenter,reentered,sawSheet,sawRequote,sawVerification,passedVerification;
    private long lastPaidAmount=-1;
    private String submittedPage="",submittedLabel="";
    private String loggedSkip;
    int x,y,offsetX,radius,quantity=-1;
    long endAt;
    String outcome="";

    CraftFlow(Round.Idle idle,CraftPass.Plan plan,long now){
        this(idle,plan,now,null);
    }
    CraftFlow(Round.Idle idle,CraftPass.Plan plan,long now,PaymentCheck.Editor editor){
        if(idle==null || plan==null || plan.candidates.length==0)
            throw new IllegalArgumentException("station plan");
        this.idle=idle;station=idle.index;targets=plan.candidates.clone();
        for(String name:targets)if(name==null || name.trim().isEmpty())
            throw new IllegalArgumentException("empty candidate");
        caps=plan.caps.clone();this.editor=editor;
        verification=new PaymentCheck(editor);
        progressAt=now;
        // The overview that showed the idle card may open it.
        latestId=idle.frame.id-1;latestCapture=idle.frame.captured-1;
    }
    String target(){return targets[index];}
    int candidate(){return index;}
    int verificationLength(){
        return !returning && !start.sent() && sheet!=null && sheet.awaitingPayment()?verification.expected():-1;
    }
    boolean inspectRows(){return !returning && !start.sent() && !closeSheet && fillAt<0;}
    boolean started(){return credited;}
    private void credit(){
        if(!credited && start.started()){
            credited=true;
            log.add(Summary.NAMES[station]+" · "+target()+" · 已开始制造");
        }
    }
    private Move finish(Move move,String text){
        outcome=text;terminal=move;return move;
    }
    private String label(){
        return Summary.NAMES[station]+" · "+target()+" · ";
    }
    private String quoteText(String amount){
        long cap=caps[index];
        String budget=cap==Long.MAX_VALUE?"预算不限":String.format(java.util.Locale.US,"预算 %,d",cap);
        return String.format(java.util.Locale.US,"报价 %,d，",RefillCheck.amount(amount))+budget;
    }
    private void newTarget(long t,String why){
        if(!why.equals(loggedSkip))log.add(label()+why);
        loggedSkip=null;
        // A recipe can come from the ranking and an explicit queue entry. Retain source indices.
        int next=index+1;
        while(next<targets.length && skipped.contains(targets[next]))next++;
        if(next==targets.length){
            reason=why;returning=true;progressAt=t;return;
        }
        index=next;progressAt=t;fillAt=missingAt=selectedAt=blockedAt=-1;opened=false;
        lastRows="";lastMove=null;
        sawSheet=sawRequote=sawVerification=passedVerification=false;
        lastPaidAmount=-1;
        search=new RecipeSearch();start=new StartCheck();sheet=null;quantity=-1;reason="";
        verification=new PaymentCheck(editor);
    }
    private boolean fresh(CraftView v,long now){
        return v!=null && v.frame.id>latestId && v.frame.captured>latestCapture
            && v.frame.captured>lastSend && v.frame.captured<=now;
    }
    private void read(CraftView v){
        latestId=v.frame.id;latestCapture=v.frame.captured;
    }
    private static int interval(Move move){
        switch(move){
            case OPEN:case BACK:return 800;
            case SELECT:case CLOSE:return 500;
            default:return 2000;
        }
    }
    private Move offer(Move move,CraftView v,long t){
        if(move!=Move.START && move!=Move.SUBMIT && move!=Move.RECONNECT && move!=Move.OK &&
                move!=Move.TO_TOP && move!=Move.NEXT_PAGE && lastMove==move &&
                t-lastNav<interval(move))return Move.WAIT;
        proposed=move;verified=null;proposedRows=v.rowsKey();
        aim(move,v);
        return move;
    }
    private void aim(Move move,CraftView v){
        int count=lastMove==move?navCount:0;
        offsetX=radius=0;
        switch(move){
            case OPEN:
                x=269+v.frame.dx+258*(station%2);y=260+v.frame.dy+270*(station/2);
                radius=count>0?8:0;break;
            case SELECT:
                CraftView.Row row=v.matchingRow();
                x=row.x;y=row.y;radius=count>0?4:0;break;
            case NEXT_PAGE:case TO_TOP:
                x=(move==Move.TO_TOP?200:190)+v.backX-29;y=move==Move.TO_TOP?165:590;break;
            case START:case FILL:
                x=v.actionX;y=v.actionY;
                radius=move==Move.START?start.radius():count>0?6:0;break;
            case BACK:case CLOSE:
                x=v.backX;y=v.backY;radius=count>0?2:0;break;
            case FOCUS_VERIFY:x=v.backX-344;y=v.backY-240;break;
            case CONFIRM_VERIFY:x=v.backX;y=v.backY;break;
            case SUBMIT:
                x=v.quoteX;y=v.quoteY;
                radius=count>0 && submittedPage.equals(v.page) &&
                    ("Requote".equals(v.page) || submittedLabel.equals(v.quote))?6:0;
                break;
            case RECONNECT:x=v.frame.width/2+160;y=495;radius=link.confirmRadius();break;
            case OK:x=v.frame.width/2+10;y=495;break;
            default:throw new IllegalStateException("not an input");
        }
    }
    private boolean idleCard(CraftView v){
        return "Overview".equals(v.page) && v.frame.cards.charAt(station)=='I';
    }
    private boolean own(CraftView v){
        return v.station==station && target().equals(v.target) && "Station".equals(v.page);
    }
    private boolean refillPage(CraftView v){
        return "Sheet".equals(v.page) || "Requote".equals(v.page);
    }
    private boolean freeToSelect(CraftView v){
        return own(v) && !v.selected() && v.button!=Button.STOP && v.button!=Button.REMAINING;
    }
    private boolean targetValid(long time,CraftView v){
        switch(proposed){
            case RECONNECT:return v.page.equals("Confirm") && link.inWindow(time);
            case OK:return v.page.equals("Exception") && link.inWindow(time);
            case OPEN:return idleCard(v);
            case SELECT:return freeToSelect(v) && v.matchingRow()!=null;
            case NEXT_PAGE:case TO_TOP:
                return freeToSelect(v) && !v.rows.isEmpty() && v.matchingRow()==null &&
                    proposedRows.equals(v.rowsKey()) && !(proposed==Move.TO_TOP && v.top);
            case START:return start.maySend(time) && own(v) && v.selected() && v.button==Button.START;
            case FILL:return own(v) && v.selected() && v.button==Button.FILL && time-fillAt<Waits.refill;
            case SUBMIT:return refillPage(v) && target().equals(v.target) && time-fillAt<Waits.refill
                    && sheet.verify(v,quote);
            case FOCUS_VERIFY:case CONFIRM_VERIFY:
                return time-fillAt<Waits.refill && target().equals(v.target)
                    && verification.valid(v,time,proposed==Move.CONFIRM_VERIFY);
            case CLOSE:return refillPage(v) && closeSheet && v.backX>=0 && v.backY>=0;
            case BACK:return own(v) && returning;
            default:return false;
        }
    }
    // The decision frame already supplied the button, amount, target, row and scroll origin.
    // The game draws the total in one piece and it is only read inside a complete button,
    // so one clear reading is final. Repeated taps are harmless. Only network dialogs look twice.
    boolean usesDecisionFrame(){
        switch(proposed){
            case RECONNECT:case OK:return false;
            default:return true;
        }
    }
    boolean useDecision(CraftView v){
        if(!usesDecisionFrame())return false;
        if(x<0 || y<0 || x>=v.frame.width || y>=720)return false;
        verified=v;
        return true;
    }
    boolean relocate(long now,CraftView v){
        if(proposed==null || verified!=null || now<previous || !fresh(v,now) || !targetValid(now,v))return false;
        aim(proposed,v);
        if(x<0 || y<0 || x>=v.frame.width || y>=720)return false;
        read(v);verified=v;previous=now;
        return true;
    }
    void ack(long now,Pending.Send result){
        if(proposed==null || now<previous || result==null ||
                result!=Pending.Send.NOT_SENT && verified==null)
            throw new IllegalStateException("invalid manufacture callback");
        Move move=proposed;
        proposed=null;previous=now;
        if(move==Move.START)start.ack(now,result);
        if(move==Move.SUBMIT)sheet.ack(now,result);
        if(move==Move.FOCUS_VERIFY || move==Move.CONFIRM_VERIFY)
            verification.sent(move==Move.CONFIRM_VERIFY,result);
        if(move==Move.TO_TOP || move==Move.NEXT_PAGE)
            search.sent(RecipeSearch.Move.valueOf(move.name()),verified,now,result);
        if(result==Pending.Send.NOT_SENT){
            if(move==Move.RECONNECT)link.notSent(LinkGate.Decision.CONFIRM);
            if(move==Move.OK)link.notSent(LinkGate.Decision.OK);
        }else{
            lastSend=now;
            if(move!=Move.RECONNECT && move!=Move.OK){
                if(move==Move.START)quantity=verified.units;
                if(move==Move.SELECT)selectedAt=now;
                if(move==Move.FILL){opened=true;missingAt=-1;sheet.returnedToStation();}
                if(move==Move.SUBMIT){
                    missingAt=-1;submittedPage=verified.page;submittedLabel=verified.quote;
                    if(quote==RefillCheck.Decision.PAY){
                        long amount=RefillCheck.amount(verified.quote);
                        // Only the rechecked, submitted lower quote after a return to the station
                        // is evidence of fewer missing materials. Plain repeated clicks never reset.
                        if(lastMove==Move.FILL && lastPaidAmount>=0 && amount<lastPaidAmount)fillAt=now;
                        if(lastPaidAmount<0 || amount<lastPaidAmount)lastPaidAmount=amount;
                    }
                    String detail=quote==RefillCheck.Decision.ACCEPT_CHANGE?"材料变价，按新价补齐":
                            quote==RefillCheck.Decision.FREE?"本次补料免费":quoteText(verified.quote);
                    log.add(label()+detail+"，等待确认");
                }
                navCount=lastMove==move?navCount+1:1;
                lastMove=move;lastNav=now;
            }
        }
        log.add(target()+" · "+move+" "+result);
        verified=null;
    }
    private static long shift(long time,long delay){return time<0?time:time+delay;}
    private void pauseFor(long delay){
        start.pauseFor(delay);
        search.pauseFor(delay);
        if(sheet!=null)sheet.pauseFor(delay);
        progressAt+=delay;
        lastNav=shift(lastNav,delay);
        fillAt=shift(fillAt,delay);
        selectedAt=shift(selectedAt,delay);
        stalled=shift(stalled,delay);
    }
    private void interrupted(){
        start.interrupt();
        verification.clearReading();
        missingAt=-1;
        if(sheet!=null)sheet.resetReading();
    }
    boolean retryable;
    private Move verificationError(){
        retryable=verification.retryable;
        return finish(Move.INTERRUPTED,verification.error);
    }
    private Move verificationTimeout(){
        retryable=true;
        return finish(Move.INTERRUPTED,"二级密码验证超时");
    }
    // The page is lost, not the game or the account. Other stations can still continue.
    boolean stationOnly;
    private Move expiredPage(String reason){
        retryable=stationOnly=true;
        return finish(Move.INTERRUPTED,reason);
    }
    private Move unavailable(long now,String failure){
        interrupted();
        if(stalled<0)stalled=now;
        return now-stalled>=Waits.page?expiredPage(failure):Move.WAIT;
    }
    private Move overview(long now,CraftView v){
        if(reenter){
            reenter=false;
            detail=returning=false;
            lastMove=null;lastRows="";selectedAt=-1;
            reason="";
            search=new RecipeSearch();
            progressAt=now;
        }
        if(!detail){
            if(!idleCard(v))return finish(Move.RESCAN,"重新核对制造站");
            if(now-progressAt>=Waits.page)return finish(Move.DONE,"未进入制造站");
            return offer(Move.OPEN,v,now);
        }
        if(!returning && !start.sent() && !start.started())
            return finish(Move.RESCAN,"已回总览，重新核对");
        returning=true;
        if(!reason.isEmpty() && !start.sent())return finish(Move.DONE,reason);
        if(start.overview(now,v.frame.captured,v.frame.cards.charAt(station),
                v.frame.left[station])!=StartCheck.Move.FINISH)return Move.WAIT;
        credit();
        endAt=start.endAt;
        return finish(Move.DONE,start.outcome());
    }
    private Move goBack(long now,CraftView v,String why){
        if(!returning){
            returning=true;progressAt=now;reason=why;
        }
        if(now-progressAt>=Waits.page)return expiredPage("返回制造总览超时");
        return offer(Move.BACK,v,now);
    }
    private Move refill(long now,CraftView v){
        missingAt=-1;
        // Opening the same list or seeing an OCR fluctuation never buys more time.
        boolean change=v.page.equals("Requote");
        if(!closeSheet && (change?!sawRequote:!sawSheet)){
            if(change)sawRequote=true;
            else sawSheet=true;
            fillAt=now;
        }
        if(!closeSheet && now-fillAt>=Waits.refill){
            closeSheet=true;
            reason="补料超时";progressAt=now;
        }
        if(!closeSheet){
            quote=sheet.observe(v,v.frame.captured);
            switch(quote){
                case INELIGIBLE:reason=v.restriction;break;
                case OVER:
                    reason=caps[index]==0?"预算为 0，已跳过":"超出预算，已跳过";
                    log.add(label()+quoteText(v.quote)+"，已跳过");
                    loggedSkip=reason;
                    break;
                case FREE:case PAY:case ACCEPT_CHANGE:
                    return offer(Move.SUBMIT,v,now);
                default:return Move.WAIT;
            }
            closeSheet=skipAfterClose=true;
            progressAt=now;
        }
        if(now-progressAt>=Waits.page)return expiredPage("补齐清单未关闭");
        if(v.backX<0 || v.backY<0)return Move.WAIT;
        return offer(Move.CLOSE,v,now);
    }
    private Move select(long now,CraftView v){
        if(selectedAt>=0 && now-selectedAt<500)return Move.WAIT;
        String rows=v.rowsKey();
        if(!rows.isEmpty() && !lastRows.equals(rows)){
            lastRows=rows;progressAt=now;
        }
        if(now-progressAt>=Waits.page){
            String why=rows.isEmpty()?"配方列表未读清":selectedAt>=0?"目标配方未选中":"配方列表未能继续滚动";
            if(!reentered && (rows.isEmpty() || selectedAt<0)){
                reentered=reenter=true;
                log.add(label()+why+"，重新进入本站一次");
            }
            return goBack(now,v,why);
        }
        if(selectedAt>=0 && !rows.isEmpty() && v.matchingRow()==null)search.rewind();
        RecipeSearch.Move action=search.step(v,v.frame.captured);
        if(action==RecipeSearch.Move.EXHAUSTED){
            if(skipped.add(target()))missing.accept(target());
            newTarget(now,Summary.NOT_FOUND);
            return Move.WAIT;
        }
        if(action==RecipeSearch.Move.WAIT)return Move.WAIT;
        return offer(Move.valueOf(action.name()),v,now);
    }
    private Move station(long now,CraftView v){
        detail=true;
        if(closeSheet){
            closeSheet=false;
            if(skipAfterClose){
                skipAfterClose=false;
                newTarget(now,reason);
                return Move.WAIT;
            }
        }
        if(sheet!=null)sheet.resetReading();
        if(v.button!=Button.FILL || !v.selected())missingAt=-1;
        if(start.sent() || v.button==Button.STOP || v.button==Button.REMAINING ||
                !returning && v.selected() && v.button==Button.START){
            StartCheck.Move requested=start.detail(now,v.frame.captured,v.button,v.selected());
            credit();
            if(requested==StartCheck.Move.BACK)return goBack(now,v,"");
            if(requested==StartCheck.Move.START)return offer(Move.START,v,now);
            return Move.WAIT;
        }
        if(returning)return goBack(now,v,reason);
        if(fillAt>=0 && now-fillAt>=Waits.refill){
            if(v.selected() && v.button==Button.FILL){
                newTarget(now,"补料超时");
                return Move.WAIT;
            }
            if(now-fillAt>=Waits.refillUnsure)return goBack(now,v,"补料结果待核对");
            return Move.WAIT;
        }
        if(!v.selected()){
            if(fillAt>=0)return Move.WAIT;
            return select(now,v);
        }
        if(selectedAt>=0){selectedAt=-1;progressAt=now;}
        if(v.button==Button.LOCKED || v.button==Button.BLOCKED){
            if(v.button==Button.BLOCKED){
                if(blockedAt<0)blockedAt=v.frame.captured;
                if(v.frame.captured-blockedAt<Waits.restricted)return Move.WAIT;
                if(skipped.add(target()))restricted.accept(target());
            }
            newTarget(now,v.button==Button.LOCKED?"配方未解锁":Summary.RESTRICTED);
            return Move.WAIT;
        }
        blockedAt=-1;
        if(v.button==Button.FILL){
            if(fillAt<0){
                fillAt=now;sheet=new RefillCheck(caps[index]);
            }
            if(sheet.attempts>0 && lastMove!=Move.FILL){
                if(missingAt<0)missingAt=v.frame.captured;
                if(v.frame.captured-missingAt<800)return Move.WAIT;
            }
            return offer(Move.FILL,v,now);
        }
        if(fillAt<0 && now-progressAt>=Waits.page){
            newTarget(now,"未识别到配方操作");
            if(returning)return goBack(now,v,reason);
        }
        return Move.WAIT;
    }
    Move step(long now,CraftView v){
        if(terminal!=null)return terminal;
        if(!verification.error.isEmpty())return verificationError();
        if(proposed!=null || now<previous)throw new IllegalStateException("invalid manufacture step");
        previous=now;
        boolean newer=fresh(v,now);
        String page=newer?v.page:"";
        if(newer)read(v);
        // A fresh explicit warehouse message belongs to a dispatched purchase only.
        // WaitFull also carries the network triangle. Neither popup authorizes another tap.
        if(newer && sheet!=null && sheet.awaitingPayment() && !start.sent() &&
                ("Full".equals(v.frame.page) || "WaitFull".equals(v.frame.page))){
            log.add(Summary.NAMES[station]+" · "+target()+" · "+Summary.REFILL_FULL);
            stationOnly=true;
            return finish(Move.INTERRUPTED,Summary.REFILL_FULL);
        }
        boolean detailFrame=newer && own(v);
        boolean orderFrame=newer && opened && !returning && !start.sent() && sheet!=null
                && target().equals(v.target) && refillPage(v);
        boolean password=verificationLength()>=0 && ("Verify".equals(page) || "VerifyResult".equals(page));
        boolean normal=detailFrame || orderFrame || password || "Overview".equals(page) || "Reward".equals(page);
        LinkGate.Decision net=link.step(now,page,normal);
        if(net==LinkGate.Decision.EXPIRED)return finish(Move.INTERRUPTED,"连接超时");
        if(net==LinkGate.Decision.RESUME){
            pauseFor(now-paused);
            paused=-1;
            log.add("网络恢复，重新核对"+target());
        }else if(net!=LinkGate.Decision.PASS){
            if(paused<0)paused=now;
            interrupted();
            if(net==LinkGate.Decision.CONFIRM)return offer(Move.RECONNECT,v,now);
            if(net==LinkGate.Decision.OK)return offer(Move.OK,v,now);
            return Move.WAIT;
        }
        if(!newer)return unavailable(now,"读取不到新画面");
        if(!detail && "Reward".equals(page))return finish(Move.RESCAN,"奖励页延迟显示");
        if(password){
            sheet.resetReading();missingAt=-1;stalled=-1;
            if(!sawVerification){sawVerification=true;fillAt=now;}
            if(v.verificationPassed && !passedVerification){passedVerification=true;fillAt=now;}
            if(now-fillAt>=Waits.refill)return verificationTimeout();
            switch(verification.read(v,now)){
                case STOP:return verificationError();
                case FOCUS:return offer(Move.FOCUS_VERIFY,v,now);
                case CONFIRM:return offer(Move.CONFIRM_VERIFY,v,now);
                default:return Move.WAIT;
            }
        }
        verification.clearReading();
        if(verification.pending() && !start.sent()){
            boolean selected=detailFrame && v.selected();
            boolean sameFill=selected && v.button==Button.FILL;
            boolean sameSheet=orderFrame && page.equals(submittedPage) && v.quoteX>=0 && v.quoteY>=0;
            if((sameFill || sameSheet) && verification.returnedToAction()){
                fillAt=now;
                log.add(target()+" · 验证框已关闭，回到原操作，重新核对材料和报价");
            }else if(!(selected && v.button==Button.START)){
                if(now-fillAt>=Waits.refill)return verificationTimeout();
                return Move.WAIT;
            }
        }
        if(!detailFrame && !orderFrame && !"Overview".equals(page))return unavailable(now,"制造画面未识别");
        stalled=-1;
        if(!page.equals(lastPage)){
            lastPage=page;progressAt=now;interrupted();
        }
        if("Overview".equals(page))return overview(now,v);
        if(orderFrame)return refill(now,v);
        return station(now,v);
    }
}
