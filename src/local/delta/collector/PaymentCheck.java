package local.delta.collector;

/** Reuses the host's editor. No secret or input characters cross the Maa bridge. */
final class PaymentCheck {
    interface Editor {
        boolean configured();
        int fill()throws Exception;
    }
    enum Request { WAIT, FOCUS, CONFIRM, STOP }
    private final Editor editor;
    private long prior=-1;
    private int x,y,length,misses;
    private boolean attempted,submitted,acknowledged,resolved;
    String error="";
    boolean retryable;
    PaymentCheck(Editor editor){this.editor=editor;}
    boolean pending(){return attempted && !resolved;}
    // A verified return can resume the original checks. It is not proof of purchase.
    boolean returnedToAction(){
        if(!pending() || !acknowledged || !error.isEmpty())return false;
        resolved=true;
        return true;
    }
    int expected(){return length;}
    void clearReading(){prior=-1;}
    private Request fail(String message){error=message;return Request.STOP;}
    private Request retryNextRound(String message){retryable=true;return fail(message);}
    private boolean same(CraftView v){
        return Math.abs(v.backX-x)<=5 && Math.abs(v.backY-y)<=5;
    }
    Request read(CraftView v,long now){
        if(!error.isEmpty())return Request.STOP;
        if(v.verificationFailed)return fail("二级密码验证失败，请核对游戏账号和密码，未再次尝试");
        if(v.verificationPassed){
            if(submitted)resolved=true;
            clearReading();
            return Request.WAIT;
        }
        if(resolved)return fail("再次出现二级密码验证，请核对游戏账号和密码");
        if(submitted || v.backX<0 || v.backY<0 || now-v.frame.captured>3000 || attempted && !v.masked){
            clearReading();return Request.WAIT;
        }
        prior=v.frame.captured;x=v.backX;y=v.backY;
        if(!attempted && (editor==null || !editor.configured()))
            return retryNextRound("请在更多选项中设置游戏二级密码");
        return attempted?Request.CONFIRM:Request.FOCUS;
    }
    boolean valid(CraftView v,long now,boolean confirm){
        return "Verify".equals(v.page) && same(v) && !submitted && error.isEmpty() &&
            now-v.frame.captured<=3000 && prior>=0 && v.frame.captured-prior<=3000 &&
            !v.verificationFailed && !v.verificationPassed &&
            (confirm?attempted && v.masked:!attempted && editor!=null && editor.configured());
    }
    void sent(boolean confirm,Pending.Send result){
        clearReading();
        if(result==Pending.Send.NOT_SENT)return;
        if(confirm){submitted=true;acknowledged=result==Pending.Send.SENT;return;}
        if(attempted || result!=Pending.Send.SENT){
            retryNextRound("未确认二级密码输入框，未尝试再次输入");return;
        }
        attempted=true;
        try{length=editor.fill();}
        catch(Exception ex){
            if(ex instanceof InterruptedException)Thread.currentThread().interrupt();
            length=0;
        }
        if(length>0)return;
        // The game can ignore a tap while the dialog is still opening. The editor only accepts an
        // empty field and replaces its text, so another tap cannot enter the password twice.
        if(++misses<3)attempted=false;
        else retryNextRound("未能确认二级密码输入，请手动核对");
    }
}
