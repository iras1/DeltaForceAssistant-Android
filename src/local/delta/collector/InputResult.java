package local.delta.collector;

/** A lost acknowledgement is never an invitation to send the same action again. */
final class InputResult {
    static Pending.Send classify(String result) {
        if ("".equals(result)) return Pending.Send.SENT;
        if (result != null && (result.startsWith("entry_frame_changed_no_input ") ||
                result.equals("任务已取消，手势未发送") ||
                result.equals("系统输入未发送，请检查任务状态") ||
                result.equals("SecurityException: INJECT_EVENTS permission denied"))) return Pending.Send.NOT_SENT;
        return Pending.Send.UNKNOWN;
    }
}
