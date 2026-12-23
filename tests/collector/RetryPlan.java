package local.delta.collector;

/** Preview only: no alarm, preferences or notification channel is touched. */
final class RetryPlan implements Round.Retry {
    private final long wallOffset;
    private final int lead;
    private final boolean late;
    private final DailyExclusions exclusions;
    RetryPlan(long wallOffset, int lead, boolean late, DailyExclusions exclusions) {
        this.wallOffset = wallOffset; this.lead = lead; this.late = late; this.exclusions = exclusions;
    }
    public long plan(long now, long[] ends) {
        long due = exclusions.next(wallOffset + now + LoginTiming.retryDelay(now, ends, lead, late));
        return due == Long.MAX_VALUE ? 0 : due;
    }
}
