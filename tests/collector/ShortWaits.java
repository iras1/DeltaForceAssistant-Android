package local.delta.collector;

/** The decision tests below use compact clocks. FlowWaitTest covers the shipped limits. */
final class ShortWaits {
    static void set(){
        Waits.page=Waits.claim=30000;
        Waits.load=90000;Waits.boot=120000;
        Waits.refill=60000;Waits.refillUnsure=90000;
        Waits.idle=500;Waits.scroll=1500;
        Waits.restricted=0;Waits.balance=5000;
    }
}