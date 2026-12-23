package local.delta.collector;

/** A new wait window is earned only by a confirmed receipt. */
final class FinishWait {
    static final int WAIT = -1, DONE = -2;
    private int lastCount = -1;
    private long started;
    int choose(long now, long[] left, int confirmed) {
        if (confirmed > lastCount) {
            lastCount = confirmed;
            started = now;
        }
        long nearest = Long.MAX_VALUE;
        for (int i = 0; i < 4; i++) {
            if (left[i] == 0) return i;
            if (left[i] > 0) nearest = Math.min(nearest, left[i]);
        }
        return nearest <= 120000 && now - started < 120000 ? WAIT : DONE;
    }
}
