package local.delta.collector;

/** A new wait window is earned only by a confirmed receipt. */
final class FinishWait {
    static final int WAIT = -1, DONE = -2;
    private int lastCount = -1;
    private long started;
    int restMs;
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
        long remaining=120000-(now-started);
        if (nearest>120000 || remaining<=0) return DONE;
        int interval=nearest>30000?5000:nearest>10000?2000:nearest>3000?1000:0;
        restMs=(int)Math.min(interval,remaining);
        return WAIT;
    }
}
