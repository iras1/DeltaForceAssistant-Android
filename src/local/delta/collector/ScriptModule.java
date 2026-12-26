package local.delta.collector;

import dalvik.system.InMemoryDexClassLoader;
import java.nio.ByteBuffer;
import local.delta.bridge.Script;

/** Loads the script of a verified pack straight from memory, so no file can change between check and use.
 *  The script runs with the app's own permissions. The signature of the pack is what makes it trusted. */
final class ScriptModule {
    private static final String ENTRY="local.delta.script.GameScript";
    private static ResourcePack loaded;
    private static Class<?> entry;
    private ScriptModule(){}

    static synchronized Script open(ResourcePack pack)throws Exception{
        if(loaded!=pack){
            entry=new InMemoryDexClassLoader(ByteBuffer.wrap(pack.script),Script.class.getClassLoader()).loadClass(ENTRY);
            loaded=pack;
        }
        return (Script)entry.getDeclaredConstructor().newInstance();
    }
}
