package local.delta.bridge;

import android.graphics.Bitmap;
import java.io.IOException;
import java.io.InputStream;
import java.util.Collection;

/** Everything a game script can ask of the app. An updated script comes from another class loader, so only
 *  JDK and Android types and the classes of this package cross here. Changing or adding a method needs a
 *  new API number, a new APK and new packs. */
public interface ScriptHost {
    int API=1;

    // This round
    /** ONCE, AUTO or TIMED. */
    String mode();
    /** Version of the data and pictures in use. */
    String version();
    /** The checked game-data.json of this round. */
    String gameData();
    /** A picture, the recognition graph or the text model. */
    InputStream open(String name)throws IOException;
    Collection<String> recipes(int station)throws Exception;
    boolean sortWarehouse();

    // Game screen
    long now();
    long launchedAt();
    /** Throws when the user stopped the task or changed the profile. */
    void check()throws Exception;
    void rest(int ms)throws Exception;
    /** A 720 high picture, or null without one before the deadline. Fills in its number and time.
     *  It stays valid until the next capture. A secret picture is never kept for diagnostics. */
    Bitmap capture(boolean secret,long deadline,long[] stamp)throws Exception;
    /** A tap, or a vertical swipe with a duration, on the last picture. Empty when it was sent. */
    String input(int x,int y,int endY,int duration)throws Exception;

    // Progress
    void progress(String text);
    /** Current step, kept for a failure report. */
    void context(String text);
    /** Debug recording only. */
    void event(String text);
    void error(Throwable failure);

    // Stations
    int level(int station);
    void level(int station,int value);
    String recipe(int station);
    void record(int station,String state,String item,long end,boolean started);
    void balance(String text,long captured)throws Exception;
    CraftPlan plan(int station);
    void exclude(int station,String recipe);
    void started(int station,int candidate,String recipe,int units);
    /** The app types the saved in-game password itself. The script only learns its length. */
    boolean secretReady();
    int fillSecret()throws Exception;
}
