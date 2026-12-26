package local.delta.bridge;

/** One game script. The APK carries one and a signed update can carry a newer one. */
public interface Script {
    /** Runs one round on the calling thread. A new object is made for every round. */
    RoundReport run(ScriptHost host,boolean inspect,boolean flowTest)throws Exception;
}
