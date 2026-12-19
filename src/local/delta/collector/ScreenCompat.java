package local.delta.collector;

/** Only retry display allocation. Never retry the game launch or a gesture. */
final class ScreenCompat {
    static final int GROUP_SDK = 33;
    static final int FOCUS_SDK = 34;
    // Android DisplayManager bits. Tier selection follows MaaEnd's MaaFwApp, see README.
    static final int TRUSTED = 1 << 10;
    static final int OWN_DISPLAY_GROUP = 1 << 11;
    static final int ALWAYS_UNLOCKED = 1 << 12;
    static final int TOUCH_FEEDBACK_DISABLED = 1 << 13;
    static final int OWN_FOCUS = 1 << 14;
    static final int DEVICE_DISPLAY_GROUP = 1 << 15;
    static final int STEAL_TOP_FOCUS_DISABLED = 1 << 16;
    static final int BASE = 1 | (1 << 3) | (1 << 6) | (1 << 8); // public, own content, touch, destroy
    static final String STANDARD = "标准模式";
    static final String BASIC = "兼容模式";
    static final String FALLBACK = "兼容模式（系统拒绝受信任虚拟屏）";
    static final String SUCCESS = "display:";
    static boolean showRootHint(int sdk){return sdk==33;}

    static boolean packageMismatch(Throwable failure){
        for(int i=0;failure!=null && i<5;i++,failure=failure.getCause()){
            if(failure instanceof SecurityException && failure.getMessage()!=null
                    && failure.getMessage().contains("packageName must match the calling uid"))return true;
        }
        return false;
    }

    // Display.getFlags() uses different bits than DisplayManager.createVirtualDisplay().
    static String effectiveMode(String requested, int actual) {
        int independent = (1 << 7) | (1 << 8) | (1 << 9);
        if (STANDARD.equals(requested) && (actual & independent) != independent)
            return BASIC + "（系统未启用完整的独立显示能力）";
        return requested;
    }

    interface Factory<T> { T create(int flags, boolean matchRefresh); }
    static final class Result<T> {
        final T display;
        final String mode;
        Result(T display, String mode) {
            if (display == null) throw new IllegalStateException("系统拒绝创建虚拟屏");
            this.display = display;
            this.mode = mode;
        }
    }

    static <T> Result<T> create(int sdk, Factory<T> factory) {
        if (sdk < GROUP_SDK) return new Result<>(factory.create(BASE, false), BASIC);
        int basic = BASE | TOUCH_FEEDBACK_DISABLED;
        int flags = basic | TRUSTED | OWN_DISPLAY_GROUP | ALWAYS_UNLOCKED;
        if (sdk >= FOCUS_SDK) flags |= OWN_FOCUS | DEVICE_DISPLAY_GROUP | STEAL_TOP_FOCUS_DISABLED;
        try {
            if (sdk >= FOCUS_SDK) {
                try {
                    return new Result<>(factory.create(flags, true), STANDARD);
                } catch (IllegalArgumentException unsupportedRate) {
                    // Some displays reject the physical panel's requested refresh rate.
                }
            }
            return new Result<>(factory.create(flags, false), STANDARD);
        } catch (SecurityException denied) {
            // A different flag set cannot change the identity of the display owner.
            if(packageMismatch(denied))throw denied;
            try {
                return new Result<>(factory.create(basic, false), FALLBACK);
            } catch (RuntimeException failure) {
                throw new IllegalStateException("标准模式被拒绝，兼容模式创建失败 · " + failure, failure);
            }
        }
    }
}
