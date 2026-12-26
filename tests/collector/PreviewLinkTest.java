package local.delta.collector;
import static local.delta.collector.LinkGate.Decision.*;

public final class PreviewLinkTest {
    private static int n;
    private static void check(boolean ok){if(!ok)throw new AssertionError("preview "+n);n++;}
    public static void main(String[] args){
        PreviewLink p=new PreviewLink();
        check(p.sample(0,1,"Lobby",null)==PASS);
        check(p.sample(10,2,"Confirm",null)==PAUSE && p.watching());
        check(p.sample(20,2,"Confirm","Confirm")==PAUSE);
        check(p.sample(30,3,"Exception","Confirm")==PAUSE);
        check(p.sample(40,4,"Confirm","Confirm")==CONFIRM && p.radius()==0);
        check(p.sample(2039,5,"Confirm","Confirm")==PAUSE);
        check(p.sample(2040,6,"Confirm","Confirm")==CONFIRM && p.radius()==6);
        check(p.sample(4000,7,"Wait",null)==PAUSE);
        check(p.sample(88000,8,"Lobby",null)==PAUSE);
        check(p.sample(88499,9,"Lobby",null)==PAUSE);
        check(p.sample(90009,10,"Wait",null)==PAUSE);
        check(p.sample(90010,11,"Confirm","Confirm")==EXPIRED && p.stopped());
        check(p.sample(94000,12,"Confirm","Confirm")==PAUSE);
        check(p.sample(96000,13,"Lobby",null)==PAUSE);
        check(p.sample(98000,13,"Lobby",null)==PAUSE);
        check(p.sample(100000,14,"Lobby",null)==PAUSE);
        check(p.sample(102000,15,"Lobby",null)==RESUME && !p.watching());
        check(p.sample(103000,16,"Exception",null)==PAUSE);
        check(p.sample(103100,17,"Exception","Exception")==OK);
        check(p.sample(103600,18,"Exception","Exception")==PAUSE);
        check(p.sample(105100,19,"Exception","Exception")==OK);
        check(p.sample(193000,20,"Exception","Exception")==EXPIRED);
        p=new PreviewLink();
        check(p.sample(10,1,"Wait",null)==PAUSE);
        check(p.sample(510,2,"Overview",null)==PAUSE);
        check(p.sample(1010,3,"Overview",null)==RESUME);
        p=new PreviewLink(true);
        check(p.watching() && p.stopped());
        check(p.sample(0,1,"Confirm","Confirm")==PAUSE);
        check(p.sample(92000,2,"Confirm","Confirm")==PAUSE);
        check(p.sample(94000,3,"Lobby",null)==PAUSE);
        check(p.sample(96000,4,"Lobby",null)==RESUME);
        check(!p.watching() && !p.stopped());
        p=new PreviewLink();
        check(p.sample(0,1,"Confirm",null)==PAUSE);
        check(p.sample(100,2,"Confirm","Confirm")==CONFIRM);
        check(p.sample(300,3,"Lobby",null)==PAUSE);
        check(p.sample(1800,4,"Lobby",null)==PAUSE);
        check(p.sample(2100,5,"Wait",null)==PAUSE);
        check(p.sample(2200,6,"Lobby",null)==PAUSE);
        check(p.sample(5199,7,"Lobby",null)==PAUSE);
        check(p.sample(5200,8,"Lobby",null)==RESUME);
        p=new PreviewLink();
        check(p.sample(0,1,"Wait",null)==PAUSE);
        check(p.sample(100,2,"Confirm","Confirm")==CONFIRM);
        check(p.sample(88000,3,"Lobby",null)==PAUSE);
        check(p.sample(89999,4,"Wait",null)==PAUSE);
        check(p.sample(90000,5,"Lobby",null)==EXPIRED);
        System.out.println("PASS "+n+" preview checks");
    }
}
