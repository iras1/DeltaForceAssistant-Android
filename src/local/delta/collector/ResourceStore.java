package local.delta.collector;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.util.Arrays;
import local.delta.collector.ResourcePack.Origin;

/** Private, bounded storage. Three slots may be referenced at once, leaving a spare for staging.
 * Only the index publishes a pack. Unreferenced files and an unfinished index are never scanned. */
class ResourceStore {
    // RSC1 was GitHub-only. RSC2 adds local provenance, not a new signed resource format.
    private static final int LEGACY=0x52534331, MAGIC=0x52534332, SLOTS=4;
    private final Path root,index,temp;
    final ResourcePack.Verifier verifier;

    static final class State {
        final ResourcePack active,previous,pending;
        final long highest;
        final String fingerprint;
        final boolean enabled,manual;
        final Origin lastOrigin;
        final long verifiedAt;

        State(ResourcePack active,ResourcePack previous,ResourcePack pending,
              long highest,String fingerprint,boolean enabled,boolean manual,Origin lastOrigin,long verifiedAt){
            this.active=active;
            this.previous=previous;
            this.pending=pending;
            this.highest=highest;
            this.fingerprint=fingerprint;
            this.enabled=enabled;
            // A damaged rollback target is discarded during restart. No intent may outlive it.
            this.manual=manual && pending!=null;
            this.lastOrigin=lastOrigin;
            this.verifiedAt=verifiedAt;
        }

        static State initial(boolean on){return new State(ResourcePack.BUILTIN,null,null,0,"",on,false,null,0);}

        State automatic(boolean on){
            return new State(active,previous,on || manual?pending:null,highest,fingerprint,on,manual,lastOrigin,verifiedAt);
        }

        State stage(ResourcePack pack,long now){
            return new State(active,previous,pack,pack.version,pack.fingerprint,true,false,pack.origin,now);
        }

        State confirmed(Origin origin,long now){
            // A mirror can validate the same version without replacing the installed bytes.
            return new State(active,previous,pending,highest,fingerprint,enabled,manual,origin,now);
        }

        State restore(ResourcePack pack){
            return new State(active,previous,pack==active?null:pack,highest,fingerprint,false,pack!=active,lastOrigin,verifiedAt);
        }

        /** Leaves a version whose script failed. Updates stay on and its number stays used up, so only a
         *  newer version replaces the built-in script. One that is already waiting is kept. */
        State retire(){
            return pending!=null || active==ResourcePack.BUILTIN?this:
                new State(active,previous,ResourcePack.BUILTIN,highest,fingerprint,enabled,true,lastOrigin,verifiedAt);
        }

        State idle(){
            if(pending==null)return this;
            return new State(pending,pending.fingerprint.equals(active.fingerprint)?previous:active,
                    null,highest,fingerprint,enabled,false,lastOrigin,verifiedAt);
        }

        int freeSlot(){
            for(int slot=0;slot<SLOTS;slot++){
                if(slot!=active.slot && (previous==null || slot!=previous.slot)
                        && (pending==null || slot!=pending.slot))return slot;
            }
            throw new IllegalStateException("No free resource slot");
        }
    }

    ResourceStore(Path root,ResourcePack.Verifier verifier){
        this.root=root;
        this.verifier=verifier;
        index=root.resolve("index");
        temp=root.resolve("index.new");
    }

    private static byte[] read(Path path,int limit)throws IOException{
        long size=Files.size(path);
        if(size<=0 || size>limit)throw new IOException("Invalid resource length");
        byte[] bytes=new byte[(int)size];
        try(DataInputStream input=new DataInputStream(Files.newInputStream(path))){
            input.readFully(bytes);
            if(input.read()!=-1)throw new IOException("Changed resource length");
        }
        return bytes;
    }

    private static void sync(Path path,byte[] bytes)throws IOException{
        try(FileOutputStream out=new FileOutputStream(path.toFile())){
            out.write(bytes);
            out.getFD().sync();
        }
    }

    private Path slot(int number)throws IOException{
        if(number<0 || number>=SLOTS)throw new IOException("Invalid slot");
        return root.resolve("slot"+number);
    }

    ResourcePack stage(int slot,byte[] raw,byte[] signature,byte[] data,String fingerprint,Origin origin)throws Exception{
        Path dir=Files.createDirectories(slot(slot));
        sync(dir.resolve(ResourcePack.MANIFEST),raw);
        sync(dir.resolve(ResourcePack.SIGNATURE),signature);
        sync(dir.resolve(ResourcePack.FILE),data);
        return load(slot,fingerprint,origin);
    }

    private ResourcePack load(int slot,String expected,Origin origin)throws Exception{
        Path dir=slot(slot);
        ResourcePack.Manifest manifest=verifier.verify(
                read(dir.resolve(ResourcePack.MANIFEST),ResourcePack.MAX_MANIFEST),
                read(dir.resolve(ResourcePack.SIGNATURE),ResourcePack.MAX_SIGNATURE));
        if(!manifest.fingerprint.equals(expected))throw new IOException("Slot changed");
        return manifest.load(slot,read(dir.resolve(ResourcePack.FILE),manifest.size),origin);
    }

    ResourcePack recheck(ResourcePack pack)throws Exception{
        return pack==ResourcePack.BUILTIN?pack:load(pack.slot,pack.fingerprint,pack.origin);
    }

    private static void reference(DataOutputStream out,ResourcePack pack)throws IOException{
        out.writeInt(pack==null?-2:pack.slot);
        if(pack!=null && pack.slot>=0){
            out.writeUTF(pack.fingerprint);
            out.writeByte(pack.origin.code);
        }
    }

    private ResourcePack reference(DataInputStream input,long highest,String fingerprint,boolean legacy)throws IOException{
        int slot=input.readInt();
        if(slot==-2)return null;
        if(slot==-1)return ResourcePack.BUILTIN;
        String expected=input.readUTF();
        Origin origin=legacy?Origin.GITHUB:Origin.decode(input.readUnsignedByte());
        try{
            ResourcePack pack=load(slot,expected,origin);
            if(pack.version>highest || (pack.version==highest && !fingerprint.equals(expected)))return null;
            return pack;
        }catch(Exception invalid){return null;}
    }

    /** Updates are on unless turned off. App 1.4.0 had them off at first and kept an index only once the
     *  switch or a rollback was used, so an index left by it holds a choice made by the user. */
    private boolean earlierChoice()throws IOException{
        Path before=root.resolveSibling("recognition-v2").resolve("index");
        return Files.notExists(before) || read(before,1024)[4]!=0;
    }

    boolean recovered;
    State readIndex()throws Exception{
        if(Files.notExists(index))return State.initial(earlierChoice());
        byte[] bytes=read(index,1024);
        if(bytes.length<32)throw new IOException("Truncated resource index");
        byte[] body=Arrays.copyOf(bytes,bytes.length-32);
        if(!MessageDigest.isEqual(MessageDigest.getInstance("SHA-256").digest(body),
                Arrays.copyOfRange(bytes,body.length,bytes.length)))throw new IOException("Damaged resource index");
        try(DataInputStream input=new DataInputStream(new ByteArrayInputStream(body))){
            int format=input.readInt();
            boolean legacy=format==LEGACY;
            if(!legacy && format!=MAGIC)throw new IOException("Unknown resource index");
            boolean enabled=input.readBoolean();
            long highest=input.readLong();
            String fingerprint=input.readUTF();
            if(highest<0 || (highest==0?!fingerprint.isEmpty():!fingerprint.matches("[0-9a-f]{64}")))
                throw new IOException("Invalid resource history");
            ResourcePack active=reference(input,highest,fingerprint,legacy);
            ResourcePack previous=reference(input,highest,fingerprint,legacy);
            int intent=input.readUnsignedByte();
            if(intent>2 || (intent==1 && !enabled))throw new IOException("Invalid update intent");
            ResourcePack pending=reference(input,highest,fingerprint,legacy);
            int last=legacy?0:input.readUnsignedByte();
            Origin lastOrigin=last==0?null:Origin.decode(last);
            long verifiedAt=legacy?0:input.readLong();
            if(input.read()!=-1)throw new IOException("Trailing resource state");
            recovered=intent!=0?pending==null:active==null;
            if(active==null){
                active=previous==null?ResourcePack.BUILTIN:previous;
                previous=null;
            }
            // The previous process cannot have any readers left. A staged change is now due.
            return new State(active,previous,intent==0?null:pending,highest,fingerprint,enabled,intent==2,
                    lastOrigin,verifiedAt).idle();
        }
    }

    // Only the dedicated writer prepares the temp file. Neither downloads nor fsync hold the round lock.
    void prepare(State state)throws Exception{
        Files.createDirectories(root);
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();
        try(DataOutputStream out=new DataOutputStream(bytes)){
            out.writeInt(MAGIC);
            out.writeBoolean(state.enabled);
            out.writeLong(state.highest);
            out.writeUTF(state.fingerprint);
            reference(out,state.active);
            reference(out,state.previous);
            out.writeByte(state.pending==null?0:state.manual?2:1);
            reference(out,state.pending);
            out.writeByte(state.lastOrigin==null?0:state.lastOrigin.code);
            out.writeLong(state.verifiedAt);
            out.write(MessageDigest.getInstance("SHA-256").digest(bytes.toByteArray()));
        }
        sync(temp,bytes.toByteArray());
    }

    void commit()throws IOException{
        Files.move(temp,index,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
    }
}
