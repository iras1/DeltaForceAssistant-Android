package local.delta.collector;

final class LaunchChecks {
    static int n;
    static void test(boolean ok){if(!ok)throw new AssertionError(++n);n++;}
    static String row(String user){return "ActivityRecord{abcdef u"+user+"   com.example.game/.Game t3}";}
    static String hist(String user){return "   * Hist  #0: "+row(user)+"\n";}
    static String check(String state){return LaunchCheck.inspect(state,"3","999","com.example.game");}
    public static void main(String[] args){
        String d="  Display #3:\n",other="Display #30 (activities from top to bottom):\n";
        test("ok".equals(check(d+hist("999"))));
        test("ok".equals(LaunchCheck.inspect("Display #0 (activities from top to bottom):\n"+hist("0"),"0","0","com.example.game")));
        test("no_display".equals(check(other+hist("999"))));
        test("other_user".equals(check(d+hist("0")+other+hist("999"))));
        test("other_user".equals(check(d+hist("0")+hist("999"))));
        test("ok".equals(check(d+hist("0")+"    state=DESTROYED\n"+hist("999"))));
        test("ok".equals(check(d+hist("0")+hist("999")+" topResumedActivity="+row("999"))));
        String global="\n  Resumed activities in task display areas (from top to bottom):\n  ResumedActivity: ";
        test("ok".equals(check(d+"    topResumedActivity="+row("999")+"\n"+hist("999")+global+row("0"))));
        test("other_user".equals(check(d+hist("0")+global+row("999"))));
        test("no_activity".equals(check(d+global+row("999"))));
        test("other_user".equals(check(d+hist("999")+" mResumedActivity="+row("0"))));
        test("other_top".equals(check(d+hist("999").replace("game/","game2/"))));
        test("other_user".equals(check(d+hist("9990"))));
        test("no_activity".equals(check(d+hist("999")+" app=null\n state=STOPPED\n")));
        test(AppProfile.window("Window{ff u999\t com.example.game/.A}","999","com.example.game"));
        String main="  User 0: ceDataInode=1 installed=true hidden=false\n";
        test(!LaunchCheck.needsGuard(main,"0"));
        test(LaunchCheck.needsGuard(main,"999"));
        test(LaunchCheck.needsGuard("","0"));
        test(LaunchCheck.needsGuard(main+"  User 999: installed=true","0"));
        test(!LaunchCheck.needsGuard(main+"  User 999: installed=false","0"));
        test(LaunchCheck.needsGuard(main+"  User 999: unknown","0"));
        String busy=d+" topResumedActivity="+row("0").replace("com.example.game","android.dialog");
        test("other_active".equals(check(busy)));
        test("ok".equals(check(d+" topResumedActivity="+row("999"))));
        test(!LaunchCheck.startFailed("Starting: Intent\nWarning: Activity not started, intent delivered to existing instance"));
        test(LaunchCheck.startFailed("Starting: Intent\nError type 3"));
        test(LaunchCheck.startFailed("Permission Denial: start"));
        test(LaunchCheck.startFailed("SecurityException: denied"));
        System.out.println(n+" launch checks passed");
    }
}
