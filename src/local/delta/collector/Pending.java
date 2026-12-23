package local.delta.collector;

/** Exactly one unresolved reward. Do not consume an attempt for a rejected gesture. */
final class Pending {
    enum Send { NOT_SENT, SENT, UNKNOWN }
    enum Outcome { WAIT, SEND, IDLE, TIMER, FAIL, UNCONFIRMED }
    private long since = -1, sentAt = -1, stableAt, pausedAt = -1;
    private int attempts;
    private boolean uncertain, recovered, refunded;
    private char previous;
    boolean active() { return sentAt >= 0; }
    boolean inWindow(long now) { return !active() || now-since < 30000; }
    void pause(long now) {
        interrupt();
        if (active() && pausedAt<0) pausedAt=now;
    }
    void interrupt() { previous = 0; }
    void sent(long now, Send result) {
        interrupt();
        if (result == Send.NOT_SENT) return;
        if (since < 0) since = now;
        sentAt = now;
        refunded = false;
        uncertain = result == Send.UNKNOWN;
        if (!uncertain) attempts++;
    }
    void resume(long now) {
        interrupt();
        if (active()) {
            if (!uncertain && !refunded) {
                since = sentAt = now;
                recovered = true;
                refunded = true;
            } else if (pausedAt >= 0) {
                since += now-pausedAt;
                sentAt += now-pausedAt;
            }
        }
        pausedAt=-1;
    }
    Outcome observe(long now, long captured, char state) {
        if (state != previous) {
            previous = state;
            stableAt = captured;
        }
        boolean stable = captured - stableAt >= 500;
        if (active() && state == 'I' && stable) return Outcome.IDLE;
        if (active() && state == 'T' && stable) return Outcome.TIMER;
        if (active() && now - since >= 30000) return Outcome.UNCONFIRMED;
        if (!stable || state != 'R' || uncertain) return Outcome.WAIT;
        if (!active()) return Outcome.SEND;
        if (recovered) {
            recovered = false;
            // Only the interrupted attempt is free. Earlier ordinary attempts still count.
            attempts = Math.max(0, attempts - 1);
            return Outcome.SEND;
        }
        if (now - sentAt < 4000) return Outcome.WAIT;
        return attempts >= 2 ? Outcome.FAIL : Outcome.SEND;
    }
}
