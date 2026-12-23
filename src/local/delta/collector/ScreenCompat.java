package local.delta.collector;

/** Maps the live Maa display to the assistant UI. No secondary display factory. */
final class ScreenCompat {
    static final int GROUP_SDK = 33;
    static final int FOCUS_SDK = 34;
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
    static String mode(int sdk,int tier,int actual,int groupId) {
        if(sdk<GROUP_SDK)return BASIC;
        if(tier!=0)return FALLBACK;
        int independent = (1 << 7) | (1 << 8) | (1 << 9);
        if((actual & independent)!=independent)return BASIC+"（系统未启用完整的独立显示能力）";
        if(groupId<=0)return BASIC+"（未确认独立显示组）";
        return STANDARD;
    }
}
