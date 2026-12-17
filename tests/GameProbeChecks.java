package local.delta.collector;

public final class GameProbeChecks {
    static void check(boolean ok){if(!ok)throw new AssertionError();}
    public static void main(String[] args){
        GameProbe g=new GameProbe("com.demo.game");
        check(g.windows("Display #0\n* Hist #0: ActivityRecord{u0 com.demo.gamex/.Other}\nDisplay #15 (activities)\nmResumedActivity: ActivityRecord{u0 com.demo.game/.Activity}",false).equals("[15:resumed]"));
        check(g.windows("Display: mDisplayId=0\nmCurrentFocus=Window{u0 com.demo.game/.Secret}",true).equals("[0]"));
        check(g.windows(null,true).equals("unknown"));
        check(g.layers("RequestedLayerState{com.demo.game/.Activity#32 parentId=20}\nother.game/secret\nActivityRecord{com.demo.game/.Activity}").get(0).equals("com.demo.game/.Activity#32"));
        check(GameProbe.latency("16666666\n10 20 30\n0 9223372036854775807 0\n0 0 0\n11 25 34").equals("samples=2 lastPresentNs=25"));
        check(GameProbe.latency("").equals("noTiming"));
        String exit=g.exit("ACTIVITY MANAGER PROCESS EXIT INFO\nApplicationExitInfo #0:\ntimestamp=2026-12-17 10:12:13.000 pid=42 process=com.demo.game reason=4 (CRASH) subreason=0 status=3 description=SECRET");
        check(exit.contains("reason=4")&&!exit.contains("SECRET"));
        System.out.println("PASS display, focus, package isolation, layer names, timing, missing data, exit privacy");
    }
}
