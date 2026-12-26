package local.delta.collector;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

/** One live reference. The host alone owns the backing slots. Consumers receive immutable values. */
final class RoundResources implements AutoCloseable {
    private final RecognitionResources owner;
    private boolean closed;
    final String roundId,version,source;
    final ResourcePack pack;
    final GameData game;
    final int api=WarehouseTerms.API;
    final List<String> warehouseFullTerms;
    // A read-only view of the package, also available when the app has no writable storage.
    final Map<String,String> directory;

    RoundResources(RecognitionResources owner,String roundId,ResourcePack pack){
        this.owner=owner;
        this.roundId=roundId;
        this.pack=pack;
        version=pack.id();
        game=pack.game;
        source=pack.source;
        warehouseFullTerms=pack.terms;
        directory=pack.directory;
    }

    // The parser only admits Han literals, which cannot contain JSON escapes or separators.
    byte[] warehouseFullTermsUtf8(){
        return ("[\""+String.join("\",\"",warehouseFullTerms)+"\"]").getBytes(StandardCharsets.UTF_8);
    }

    synchronized RoundResources retain(){
        if(closed)throw new IllegalStateException("Round already finished");
        return owner.acquireRound(roundId);
    }

    @Override public synchronized void close(){
        if(closed)return;
        closed=true;
        owner.release();
    }
}
