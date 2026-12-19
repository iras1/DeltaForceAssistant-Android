package local.delta.collector;

/** The service that supplied this round's frames is the only permitted input destination. */
final class ServiceGuard {
    static boolean current(Object original,Object current,boolean alive){
        return alive && original!=null && original==current;
    }
}
