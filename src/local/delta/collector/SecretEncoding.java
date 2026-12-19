package local.delta.collector;

import java.nio.*;
import java.nio.charset.*;
import java.util.Arrays;

final class SecretEncoding {
    static byte[] encode(char[] chars){
        if(chars.length==0)throw new IllegalArgumentException();
        byte[] bytes=new byte[chars.length*3];
        try{
            ByteBuffer out=ByteBuffer.wrap(bytes);
            CharsetEncoder enc=StandardCharsets.UTF_8.newEncoder();
            if(!enc.encode(CharBuffer.wrap(chars),out,true).isUnderflow() ||
               !enc.flush(out).isUnderflow())throw new IllegalArgumentException();
            return Arrays.copyOf(bytes,out.position());
        }finally{Arrays.fill(bytes,(byte)0);}
    }
}
