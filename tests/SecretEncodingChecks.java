package local.delta.collector;

import java.util.Arrays;
import java.nio.charset.StandardCharsets;

public class SecretEncodingChecks {
    public static void main(String[] args){
        for(String sample:new String[]{"000012"," 示例 ","🙂"}){
            if(!Arrays.equals(sample.getBytes(StandardCharsets.UTF_8),
                    SecretEncoding.encode(sample.toCharArray())))throw new AssertionError();
        }
        for(char[] invalid:new char[][]{{},{(char)0xd800}}){
            try{SecretEncoding.encode(invalid);throw new AssertionError();}
            catch(IllegalArgumentException expected){}
        }
        System.out.println("5 passed");
    }
}
