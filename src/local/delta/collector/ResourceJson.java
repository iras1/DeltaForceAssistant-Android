package local.delta.collector;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Only the flat JSON subset used by the signed manifest and the game data overlay.
 * Android's JSONObject accepts duplicate keys and several non-JSON extensions. */
final class ResourceJson {
    private final String text;
    private int pos;

    private ResourceJson(String text){this.text=text;}

    static Map<String,Object> object(byte[] raw,int limit)throws IOException{
        if(raw==null || raw.length>limit)throw new IOException("Invalid resource size");
        String text=StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(raw)).toString();
        return new ResourceJson(text).parse();
    }

    private Map<String,Object> parse()throws IOException{
        Map<String,Object> fields=new LinkedHashMap<>();
        whitespace();
        expect('{');
        whitespace();
        if(!take('}')){
            do{
                whitespace();
                String key=string();
                if(fields.containsKey(key))throw bad();
                whitespace();
                expect(':');
                whitespace();
                fields.put(key,value());
                whitespace();
            }while(take(','));
            expect('}');
        }
        whitespace();
        if(pos!=text.length())throw bad();
        return fields;
    }

    private Object value()throws IOException{
        if(pos==text.length())throw bad();
        if(text.charAt(pos)=='"')return string();
        if(take('[')){
            List<String> items=new ArrayList<>();
            whitespace();
            if(take(']'))return items;
            do{
                if(items.size()==256)throw bad();
                whitespace();
                items.add(string());
                whitespace();
            }while(take(','));
            expect(']');
            return items;
        }
        if(take('0'))return 0L;
        int start=pos;
        long n=0;
        while(pos<text.length()){
            int d=text.charAt(pos)-'0';
            if(d<0 || d>9)break;
            if(n>(Long.MAX_VALUE-d)/10)throw bad();
            n=n*10+d;
            pos++;
        }
        if(pos==start)throw bad();
        return n;
    }

    private String string()throws IOException{
        expect('"');
        StringBuilder s=new StringBuilder();
        boolean needLow=false;
        while(!take('"')){
            char c=next();
            if(c<' ')throw bad();
            if(c=='\\')c=escape();
            if(Character.isLowSurrogate(c)!=needLow)throw bad();
            needLow=Character.isHighSurrogate(c);
            s.append(c);
        }
        if(needLow)throw bad();
        return s.toString();
    }

    private char escape()throws IOException{
        char c=next();
        switch(c){
            case '"':case '\\':case '/':return c;
            case 'b':return '\b';
            case 'f':return '\f';
            case 'n':return '\n';
            case 'r':return '\r';
            case 't':return '\t';
            case 'u':break;
            default:throw bad();
        }
        int code=0;
        for(int i=0;i<4;i++){
            char h=next();
            int d=Character.digit(h,16);
            if(h>127 || d<0)throw bad();
            code=code*16+d;
        }
        return (char)code;
    }

    private void whitespace(){
        while(pos<text.length() && " \t\r\n".indexOf(text.charAt(pos))>=0)pos++;
    }
    private char next()throws IOException{
        if(pos==text.length())throw bad();
        return text.charAt(pos++);
    }
    private boolean take(char c){
        if(pos==text.length() || text.charAt(pos)!=c)return false;
        pos++;
        return true;
    }
    private void expect(char c)throws IOException{if(next()!=c)throw bad();}
    private IOException bad(){return new IOException("Invalid resource JSON");}
}
