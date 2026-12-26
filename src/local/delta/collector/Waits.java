package local.delta.collector;

/** Upper limits only. Every step continues on the first frame that shows the next page,
 *  so a longer limit costs a fast phone nothing. Offline tests shorten them. */
final class Waits {
    /** One known page that does not change, or no recognizable page. */
    static long page=40_000;
    /** Loading into the game, and a cold start. */
    static long load=90_000, boot=120_000;
    /** Refill without progress, then with an unknown result. */
    static long refill=60_000, refillUnsure=90_000;
    /** One reward from the first tap. */
    static long claim=30_000;
    /** The card turns idle before the reward popup. Without a popup, trust the card after this. */
    static long idle=1_000;
    /** Capture to tap, including text recognition on a slow phone. */
    static long frame=4_500;
    /** After a tap the next page needs about half a second to appear. An earlier frame only
     *  shows the old page and costs a full recognition. */
    static int settle=500;
    /** A fast fling to the top keeps moving a little longer. */
    static int top=800;
    /** A list that did not move after a scroll. */
    static long scroll=1_500;
    /** A disabled recipe is saved, so look at it twice. */
    static long restricted=800;
    /** Optional balance reading in the warehouse. */
    static long balance=5_000;
    /** An unknown page in the middle of a round, before navigating back to the overview. */
    static long astray=5_000;
    private Waits(){}
}
