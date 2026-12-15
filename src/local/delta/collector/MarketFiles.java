package local.delta.collector;

import java.io.*;
import java.nio.file.*;
import java.util.function.Function;

/** Stored under the app's private no-backup directory. */
final class MarketFiles<T> implements MarketGate.Store<T> {
    interface Decoder<V> { V decode(byte[] payload)throws Exception; }
    private final Path limit, snapshot;
    private final Function<T,byte[]> encode;
    private final Decoder<T> decode;
    MarketFiles(Path directory,Function<T,byte[]> encode,Decoder<T> decode){
        limit=directory.resolve("market-limit-v1");
        snapshot=directory.resolve("market-data-v1");
        this.encode=encode;this.decode=decode;
    }
    public MarketGate.Limit readLimit()throws IOException{
        if(Files.notExists(limit))return new MarketGate.Limit(0,0,false);
        try(DataInputStream in=new DataInputStream(Files.newInputStream(limit))){
            return new MarketGate.Limit(in.readLong(),in.readInt(),in.readBoolean());
        }
    }
    public MarketGate.Snapshot<T> readSnapshot()throws Exception{
        if(Files.notExists(snapshot))return null;
        try(DataInputStream in=new DataInputStream(Files.newInputStream(snapshot))){
            long time=in.readLong();
            int size=in.readInt();
            if(size<=0 || size>32*1024*1024)throw new IOException("行情缓存损坏");
            byte[] data=new byte[size];
            in.readFully(data);
            return new MarketGate.Snapshot<>(decode.decode(data),time);
        }
    }
    private interface Writer {void write(DataOutputStream out)throws IOException;}
    private void replace(Path path,Writer writer)throws IOException{
        Path tmp=path.resolveSibling(path.getFileName()+".tmp");
        try(FileOutputStream file=new FileOutputStream(tmp.toFile());
            DataOutputStream out=new DataOutputStream(file)){
            writer.write(out);
            out.flush();
            file.getFD().sync();
        }
        Files.move(tmp,path,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
    }
    public void saveLimit(MarketGate.Limit data)throws IOException{
        replace(limit,out->{out.writeLong(data.until);out.writeInt(data.failures);out.writeBoolean(data.paused);});
    }
    public void saveSnapshot(MarketGate.Snapshot<T> data)throws IOException{
        replace(snapshot,out->{
            byte[] bytes=encode.apply(data.value);
            out.writeLong(data.fetched);
            out.writeInt(bytes.length);
            out.write(bytes);
        });
    }
}
