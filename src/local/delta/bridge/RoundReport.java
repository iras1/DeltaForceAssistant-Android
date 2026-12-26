package local.delta.bridge;

/** How a round ended. The texts are shown and logged as they are. */
public final class RoundReport {
    public final String text;
    public final boolean failed,retryable;
    /** Notification after a completed round, empty for none. */
    public final String notice;

    public RoundReport(String text,boolean failed,boolean retryable,String notice){
        this.text=text;this.failed=failed;this.retryable=retryable;this.notice=notice;
    }
}
