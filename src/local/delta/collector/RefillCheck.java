package local.delta.collector;

/** Ordinary lists have independent caps. Only a paid order can lead to a price change. */
final class RefillCheck {
    enum Decision { WAIT, INELIGIBLE, OVER, FREE, PAY, ACCEPT_CHANGE }
    private final long cap;
    private String seen="";
    private long submitted=-1;
    private String submittedPage="";
    private boolean uncertain,paidOrderPending;
    // Some materials may already be bought by then. Finish this recipe instead of wasting them.
    private boolean changeAccepted;
    private Decision ready;
    int attempts;
    RefillCheck(long perConfirmation){
        if(perConfirmation<0)throw new IllegalArgumentException("negative station cap");
        cap=perConfirmation;
    }
    // Zero must be visible. An empty, malformed or partly recognized price is not free.
    static long amount(String label){
        if(label==null)return -1;
        String text=label.trim().replace('，',',');
        if(!text.matches("[0-9]+|[0-9]{1,3}(,[0-9]{3})+"))return -1;
        try{return Long.parseLong(text.replace(",",""));}
        catch(NumberFormatException overflow){return -1;}
    }
    Decision classify(CraftView v){
        if(!v.restriction.isEmpty())return Decision.INELIGIBLE;
        if(v.quoteX<0 || v.quoteY<0)return Decision.WAIT;
        if(v.page.equals("Requote"))
            return paidOrderPending?Decision.ACCEPT_CHANGE:Decision.WAIT;
        if(!v.page.equals("Sheet"))return Decision.WAIT;
        if(v.quote.equals("确认") || v.quote.equals("确定"))return Decision.FREE;
        long value=amount(v.quote);
        if(value<0)return Decision.WAIT;
        if(value>cap && !changeAccepted)return Decision.OVER;
        return value==0?Decision.FREE:Decision.PAY;
    }
    private String key(CraftView v){
        if(v.page.equals("Requote"))return v.page;
        return v.page+"|"+v.restriction+"|"+v.quote.replace("，",",");
    }
    void resetReading(){seen="";ready=null;}
    void returnedToStation(){
        resetReading();
        paidOrderPending=uncertain=false;
    }
    void pauseFor(long delay){
        resetReading();
        if(submitted>=0)submitted+=delay;
    }
    Decision observe(CraftView v,long activeTime){
        ready=null;
        Decision decision=classify(v);
        if(decision==Decision.WAIT){resetReading();return decision;}
        if(decision==Decision.INELIGIBLE || decision==Decision.OVER)return decision;
        // A separate change-of-price dialog is actionable immediately.
        if(submitted>=0 && v.page.equals(submittedPage) && activeTime-submitted<1600)return Decision.WAIT;
        seen=key(v);
        ready=decision;
        return decision;
    }
    boolean verify(CraftView v,Decision pending){
        return ready!=null && pending==ready
                && key(v).equals(seen) && classify(v)==pending;
    }
    void ack(long now,Pending.Send reply){
        if(reply!=Pending.Send.NOT_SENT){
            submittedPage=ready==Decision.ACCEPT_CHANGE?"Requote":"Sheet";
            paidOrderPending=ready==Decision.PAY || ready==Decision.ACCEPT_CHANGE;
            changeAccepted|=ready==Decision.ACCEPT_CHANGE;
        }
        resetReading();
        if(reply==Pending.Send.NOT_SENT)return;
        submitted=now;attempts++;
        uncertain=reply==Pending.Send.UNKNOWN;
    }
    boolean awaitingPayment(){return paidOrderPending || uncertain;}
}
