package local.delta.collector;

/** One virtual display. Host rounds have their own LinkGate and schedule. */
final class PreviewLink {
    private LinkGate gate=new LinkGate();
    private boolean expired;
    private long last=-1, normalAt;
    private String normal="";
    PreviewLink(){this(false);}
    PreviewLink(boolean timedOut){expired=timedOut;}
    boolean watching(){return expired || gate.active();}
    boolean stopped(){return expired;}
    int radius(){return gate.confirmRadius();}
    static boolean button(String page){return "Confirm".equals(page) || "Exception".equals(page);}
    LinkGate.Decision sample(long now,long id,String page,String expected){
        if(id<=last)page="Stale";
        else last=id;
        boolean visible=EntryFlow.visible(page);
        if(expired){
            if(!visible)normal="";
            else if(!normal.equals(page)){normal=page;normalAt=now;}
            else if(now-normalAt>=500){
                expired=false;normal="";gate=new LinkGate();
                return LinkGate.Decision.RESUME;
            }
            return LinkGate.Decision.PAUSE;
        }
        // Start the clock on first sight. Reserve a press only on the matching second frame.
        if(button(page) && !page.equals(expected))page="Wait";
        LinkGate.Decision decision=gate.step(now,page,visible);
        if(decision==LinkGate.Decision.EXPIRED)expired=true;
        return decision;
    }
}
