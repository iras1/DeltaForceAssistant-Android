package local.delta.collector;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

final class Summary {
    static final String[] NAMES = {"技术中心", "工作台", "制药台", "防具台"};
    static final String FULL = "仓库空间不足，未领取", UNKNOWN = "已点击，领取结果未确认";
    static final String REFILL_FULL = "补料时仓库空间不足，未开工";
    static final String NOT_FOUND="未找到该配方", RESTRICTED="配方无法制造";
    static String build(boolean timeout, String[] states, long retryAtMs) {
        StringBuilder msg = new StringBuilder(timeout ? "连接超时 · 本轮已结束" : "仓库空间不足");
        boolean hasFull = false;
        for (int i = 0; i < NAMES.length; i++) {
            String status = states[i];
            boolean full = status != null && (status.contains(FULL) || status.contains(REFILL_FULL));
            if (!timeout && !full) continue;
            if (full) hasFull = true;
            msg.append('\n').append(NAMES[i]).append('　')
               .append(status == null ? "未检查" : status);
        }
        if (!timeout && !hasFull) return "";
        if (timeout && retryAtMs > 0) {
            SimpleDateFormat fmt = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.CHINA);
            msg.append("\n下次重试　").append(fmt.format(new Date(retryAtMs)));
        }
        return msg.toString();
    }
}
