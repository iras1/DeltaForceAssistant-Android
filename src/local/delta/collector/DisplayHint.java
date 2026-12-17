package local.delta.collector;

/** The system version is a capability estimate. A live session can report a downgrade. */
enum DisplayHint {
    INDEPENDENT("虚拟屏兼容性良好", "可申请独立显示和输入焦点。运行时请保持亮屏并解锁。",
            0xffe1f6eb, 0xff106347, 0xff15392f, 0xff90edc0),
    SHARED("虚拟屏焦点受限", "操作主屏可能干扰游戏点击。请保持亮屏并解锁，尽量不要切换应用。",
            0xfffff2cd, 0xff805000, 0xff42351b, 0xffffd77e),
    BASIC("虚拟屏兼容模式", "切换应用可能导致游戏黑屏或画面停滞。请保持亮屏并解锁，建议停留在任务台。",
            0xffffe8e8, 0xffa12838, 0xff45252c, 0xffffacb2),
    DOWNGRADED("虚拟屏已切换至兼容模式", "本次未能启用完整的独立显示功能。切换应用可能中断操作，请保持亮屏并解锁。",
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
