package local.delta.collector;

import java.security.*;
import java.security.cert.Certificate;
import java.util.*;
import javax.crypto.spec.SecretKeySpec;

// Provide a test-only AES key. Production PushStore performs all encryption and migration.
public class TestKeys extends KeyStoreSpi {
    private static final Key KEY=new SecretKeySpec(new byte[32],"AES");
    public Key engineGetKey(String name,char[] pass){return KEY;}
    public Certificate[] engineGetCertificateChain(String alias){return null;}
    public Certificate engineGetCertificate(String alias){return null;}
    public Date engineGetCreationDate(String alias){return null;}
    public void engineSetKeyEntry(String a,Key k,char[] p,Certificate[] c){throw new AssertionError();}
    public void engineSetKeyEntry(String a,byte[] k,Certificate[] c){throw new AssertionError();}
    public void engineSetCertificateEntry(String a,Certificate c){throw new AssertionError();}
    public void engineDeleteEntry(String a){throw new AssertionError();}
    public Enumeration<String> engineAliases(){return Collections.emptyEnumeration();}
    public boolean engineContainsAlias(String a){return true;}
    public int engineSize(){return 1;}
    public boolean engineIsKeyEntry(String a){return true;}
    public boolean engineIsCertificateEntry(String a){return false;}
    public String engineGetCertificateAlias(Certificate c){return null;}
    public void engineStore(java.io.OutputStream s,char[] p){}
    public void engineLoad(java.io.InputStream s,char[] p){}
}
