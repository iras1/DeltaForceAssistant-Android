package local.delta.collector;

import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** A value received once from a host. No files, URLs, resource activation or graph fragments. */
final class RoundTerms {
    static final int API=1;
    private static final List<String> DEFAULTS=Collections.unmodifiableList(
            Arrays.asList("空间不足","仓库已满","容量不足","空间不够"));
    private static final RoundTerms DEFAULT=new RoundTerms("builtin",DEFAULTS,"");
    final String version, fallback;
    final List<String> warehouseFullTerms;

    private RoundTerms(String version,List<String> owned,String reason){
        this.version=version;
        this.warehouseFullTerms=Collections.unmodifiableList(owned);
        this.fallback=reason;
    }
    static RoundTerms builtIn(){return DEFAULT;}
    private static RoundTerms rejected(String reason){return new RoundTerms("builtin",DEFAULTS,reason);}

    static RoundTerms fromList(String version,int api,List<String> input){
        if(api!=API)return rejected("interface");
        if(version==null || version.trim().isEmpty())return rejected("version");
        for(int i=0;i<version.length();i++)if(Character.isISOControl(version.charAt(i)))return rejected("version");
        if(input==null)return rejected("missing");
        try{
            List<String> owned=new ArrayList<>(12);
            for(String term:input){
                int i=owned.size();
                if(i>=12 || !literal(term) || owned.contains(term))return rejected("terms");
                if(i<DEFAULTS.size() && !term.equals(DEFAULTS.get(i)))return rejected("prefix");
                owned.add(term);
            }
            if(owned.size()<DEFAULTS.size())return rejected("prefix");
            return new RoundTerms(version,owned,"");
        }catch(RuntimeException badCollection){return rejected("terms");}
    }

    private static boolean literal(String value){
        if(value==null || value.length()>24)return false;
        int length=value.codePointCount(0,value.length());
        if(length<4 || length>12)return false;
        for(int i=0;i<value.length();){
            int cp=value.codePointAt(i);
            if(!Character.isIdeographic(cp) || Character.UnicodeScript.of(cp)!=Character.UnicodeScript.HAN)
                return false;
            i+=Character.charCount(cp);
        }
        return true;
    }

    // Strict wire format: a JSON string array of complete terms, never the host's update file.
    // The only JSON escape that can represent a Han code point is a Unicode escape.
    static RoundTerms fromUtf8(String version,int api,byte[] payload){
        if(api!=API)return rejected("interface");
        if(payload==null)return rejected("missing");
        try{
            CharBuffer in=StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(payload));
            if(token(in)!='[')return rejected("array");
            List<String> terms=new ArrayList<>(12);
            int sep;
            do {
                if(terms.size()>=12 || token(in)!='"')return rejected("array");
                StringBuilder word=new StringBuilder();
                for(char c;(c=in.get())!='"';){
                    if(c<32 || word.length()>=24)return rejected("array");
                    if(c=='\\'){
                        if(in.get()!='u')return rejected("array");
                        c=0;
                        for(int i=0;i<4;i++){
                            char h=in.get();
                            int d=Character.digit(h,16);
                            if(h>127 || d<0)return rejected("array");
                            c=(char)(c*16+d);
                        }
                    }
                    word.append(c);
                }
                terms.add(word.toString());
                sep=token(in);
            }while(sep==',');
            if(sep!=']' || token(in)!=-1)return rejected("array");
            return fromList(version,api,terms);
        }catch(CharacterCodingException | RuntimeException malformed){return rejected("encoding");}
    }
    private static int token(CharBuffer in){
        while(in.hasRemaining()){
            char c=in.get();
            if(" \t\r\n".indexOf(c)<0)return c;
        }
        return -1;
    }
}
