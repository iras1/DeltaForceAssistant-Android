package local.delta.collector;

/** The system version is a capability estimate. A live session can report a downgrade. */
enum DisplayHint {
    INDEPENDENT("虚拟屏兼容性良好", "上号收菜过程中请保持亮屏并解锁。",
            0xffe1f6eb, 0xff106347, 0xff15392f, 0xff90edc0),
    SHARED("虚拟屏焦点受限", "上号自动收菜过程中请保持亮屏并解锁，尽量不要切换应用。",
            0xfffff2cd, 0xff805000, 0xff42351b, 0xffffd77e),
    BASIC("虚拟屏兼容模式", "上号收菜过程中请保持亮屏并解锁，建议停留在软件内的界面。",
            0xffffe8e8, 0xffa12838, 0xff45252c, 0xffffacb2),
    DOWNGRADED("虚拟屏已切换至兼容模式", "切换应用可能中断操作，上号收菜过程中请保持亮屏并解锁。",
            0xfffff2cd, 0xff805000, 0xff42351b, 0xffffd77e);

    final String title, detail;
    private final int lightBg, lightInk, darkBg, darkInk;

    DisplayHint(String title, String detail, int lightBg, int lightInk, int darkBg, int darkInk) {
        this.title = title;
        this.detail = detail;
        this.lightBg = lightBg;
        this.lightInk = lightInk;
        this.darkBg = darkBg;
        this.darkInk = darkInk;
    }

    int background(boolean dark) { return dark ? darkBg : lightBg; }
    int ink(boolean dark) { return dark ? darkInk : lightInk; }

    static DisplayHint resolve(int sdk, String activeMode) {
        if (sdk < ScreenCompat.GROUP_SDK) return BASIC;
        if (activeMode.startsWith(ScreenCompat.BASIC)) return DOWNGRADED;
        return sdk < ScreenCompat.FOCUS_SDK ? SHARED : INDEPENDENT;
    }
}
