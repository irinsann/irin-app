package im.irin.app;

import java.util.Arrays;
import java.util.Base64;
import org.bouncycastle.crypto.params.X25519PrivateKeyParameters;
import org.junit.Test;
import static org.junit.Assert.*;

public class AccessBoxTest {
    private static byte[] bytes(int size,int v){byte[] b=new byte[size];Arrays.fill(b,(byte)v);return b;}
    private static byte[] hex(String s){byte[] b=new byte[s.length()/2];for(int i=0;i<b.length;i++)b[i]=(byte)Integer.parseInt(s.substring(i*2,i*2+2),16);return b;}

    // Standard C NaCl vector, also used in golang.org/x/crypto/nacl/box TestBox.
    @Test public void opensNaClVectorAndRejectsTampering() throws Exception {
        byte[] encrypted=hex("78ea30b19d2341ebbdba54180f821eec265cf86312549bea8a37652a8bb94f07b78a73ed1708085e6ddd0e943bbdeb8755079a37eb31d86163ce241164a47629c0539f330b4914cd135b3855bc2a2dfc");
        byte[] transfer=new byte[24+encrypted.length];
        Arrays.fill(transfer,0,24,(byte)4);
        System.arraycopy(encrypted,0,transfer,24,encrypted.length);
        AccessBox receiver=new AccessBox(bytes(32,1));
        String peer=Base64.getUrlEncoder().encodeToString(new X25519PrivateKeyParameters(bytes(32,2),0).generatePublicKey().getEncoded());
        assertArrayEquals(bytes(64,3),receiver.open(transfer,peer));
        transfer[40]^=1;
        try {receiver.open(transfer,peer);fail("tamper accepted");}catch(java.security.GeneralSecurityException expected){}
    }
    @Test public void eachRequestUsesFreshKey() {
        AccessBox first=new AccessBox(),second=new AccessBox();
        assertNotEquals(first.capability(),second.capability());
        assertEquals(32,Base64.getUrlDecoder().decode(first.capability()).length);
    }
}
