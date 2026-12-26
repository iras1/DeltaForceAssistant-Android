package local.delta.collector;

/** Exactly one unresolved reward. Do not consume an attempt for a rejected gesture. */
final class Pending {
    enum Send { NOT_SENT, SENT, UNKNOWN }
    enum Outcome { WAIT, SEND, IDLE, TIMER, FAIL, UNCONFIRMED }
    private long since = -1, sentAt = -1, stableAt, pausedAt = -1;
    private char previous;
    // One window from first offer. Only a delivered or uncertain claim can earn a receipt.
    boolean active() { return sentAt >= 0; }
    boolean inWindow(long now) { return since < 0 || now-since < Waits.claim; }
    void pause(long now) {
        interrupt();
        if (since >= 0 && pausedAt < 0) pausedAt=now;
    }
    void interrupt() { previous = 0; }
    void sent(long now, Send result) {
        interrupt();
        if (result == Send.NOT_SENT) return;
        if (since < 0) since = now;
        sentAt = now;
    }
    void resume(long now) {
        interrupt();
        if (pausedAt >= 0) {
            since += now-pausedAt;
            if (active()) sentAt += now-pausedAt;
            pausedAt=-1;
        }
    }
    Outcome observe(long now, long captured, char state) {
        if (state != previous) {
            previous = state;
            stableAt = captured;
        }
        // The popup normally follows the idle card. Round counts it as soon as it appears.
        if (active() && state == 'I' && captured-stableAt >= Waits.idle) return Outcome.IDLE;
        if (active() && state == 'T') return Outcome.TIMER;
        if (active() && !inWindow(now)) return state == 'R' ? Outcome.FAIL : Outcome.UNCONFIRMED;
        if (state != 'R') return Outcome.WAIT;
        if (since < 0) since = now;
        return !active() || now-sentAt >= 1000 ? Outcome.SEND : Outcome.WAIT;
    }
}
