package local.delta.collector;

/** One production request for one selected recipe. All clocks use active foreground time. */
final class StartCheck {
    enum Move { WAIT, START, BACK, FINISH }
    enum Button { START, STOP, REMAINING, FILL, LOCKED, BLOCKED, UNKNOWN }
    private long began=-1,greenAt=-1,lastSent=-1,reviewAt=-1;
    private int sends;
    private boolean proposed,uncertain,review,started;
    private String result="";
    long endAt;

    boolean sent(){return sends>0;}
    boolean started(){return started;}
    String outcome(){return result;}
    int radius(){return sent()?6:0;}
    boolean expired(long now){return began>=0 && now-began>=30000;}
    void pauseFor(long delay){
        if(began>=0)began+=delay;
        if(lastSent>=0)lastSent+=delay;
        if(reviewAt>=0)reviewAt+=delay;
        interrupt();
    }
    void interrupt(){greenAt=-1;}
    boolean maySend(long now) {
        return proposed && !expired(now) && !review && !uncertain && !started && result.isEmpty();
    }
    private Move back(){review=true;interrupt();return Move.BACK;}
    private Move finish(String value){result=value;return Move.FINISH;}

    // Pass STOP only for a stop button on this station. A bare duration before
    // production is neither a stop button nor evidence of a running timer.
    Move detail(long now,long captured,Button button,boolean sameTarget){
        if(proposed)throw new IllegalStateException("missing production result");
        if(!result.isEmpty())return Move.FINISH;
        if(button==Button.STOP){
            if(sent())started=true;
            return back();
        }
        if(review || uncertain || expired(now) || button==Button.REMAINING)return back();
        if(!sameTarget || button!=Button.START){interrupt();return Move.WAIT;}
        if(began<0)began=now;
        if(sent()){
            if(greenAt<0)greenAt=captured;
            if(now-lastSent<4000 || captured-greenAt<500)return Move.WAIT;
        }
        proposed=true;
        return Move.START;
    }
    void ack(long now,Pending.Send result){
        if(!proposed || result==null)throw new IllegalStateException("unexpected production result");
        proposed=false;
        interrupt();
        if(result==Pending.Send.NOT_SENT)return;
        sends++;
        lastSent=now;
        uncertain=result==Pending.Send.UNKNOWN;
    }
    // This method is called after the confirmation step has returned to the overview.
    // A confirmed start survives a missing timer. Never fabricate a manufacturing time.
    Move overview(long now,long captured,char card,long left){
        if(proposed)throw new IllegalStateException("missing production result");
        if(!result.isEmpty())return Move.FINISH;
        review=true;
        if(reviewAt<0)reviewAt=now;
        if(card=='T' && left>=0){
            endAt=captured+left;
            if(sent())started=true;
            return finish(started?"已开始制造":"制造中");
        }
        if(!started && card=='I' && (!sent() || expired(now)))return finish("未开工");
        if(now-reviewAt<30000)return Move.WAIT;
        return finish(started?"已开始制造，时间待复查":"开工结果待复查");
    }
}
