package local.delta.collector;

/** Advisory copy only. No permission changes or scheduling decisions. */
final class ScheduleHints {
    private String previous = "";

    static String home(boolean popup) {
        return "使用定时或无人值守任务前，展开「其他权限」检查后台自启动、"
                + (popup ? "后台弹出界面和悬浮窗。" : "悬浮窗和本机通知。")
                + "建议在最近任务中锁定助手，减少后台中断。";
    }

    static String recovery(boolean popup) {
        return "若屏幕已解锁却没打开任务台，请到首页展开「其他权限」，检查"
                + (popup ? "「后台弹出界面」和「悬浮窗」。" : "「悬浮窗」和系统后台启动设置。");
    }

    static String action(boolean locked) {
        return locked ? "若未自动继续，请解锁后点此打开任务台。" : "若未自动继续，点此打开任务台。";
    }

    static boolean missing(boolean current, int verified, int bit) {
        return current && (verified & (bit << 8)) != 0 && (verified & bit) == 0;
    }

    void reset() { previous = ""; }

    String reminder(boolean overlay, boolean popup, boolean auto, boolean notifications, boolean normal) {
        StringBuilder items = new StringBuilder();
        if (auto) items.append("、后台自启动");
        if (popup) items.append("、后台弹出界面");
        if (overlay) items.append("、悬浮窗");
        String text = items.length()==0 ? "" : items.substring(1)+"未开启，助手被系统清理后可能无法自动上号。";
        if (notifications) text += "本机通知未开启，可能看不到任务提醒。";
        if (normal) text += "普通闹钟可能延迟，可检查精确闹钟权限。";
        if (text.equals(previous)) return "";
        previous = text;
        return text.isEmpty() ? "" : text+"请到首页展开「其他权限」查看。";
    }
}
