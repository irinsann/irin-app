package im.irin.app;

import org.bouncycastle.crypto.engines.Salsa20Engine;
import org.bouncycastle.crypto.engines.XSalsa20Engine;
import org.bouncycastle.crypto.macs.Poly1305;
import org.bouncycastle.crypto.params.KeyParameter;
import org.bouncycastle.crypto.params.ParametersWithIV;
import org.bouncycastle.crypto.params.X25519PrivateKeyParameters;
import org.bouncycastle.crypto.params.X25519PublicKeyParameters;
import org.bouncycastle.util.Pack;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;

/** NaCl crypto_box opening, using Bouncy Castle primitives. The transfer
 * format is nonce (24), Poly1305 tag (16), ciphertext, as in cloudflared. */
final class AccessBox {
    private final X25519PrivateKeyParameters secret;

    AccessBox() {
        secret = new X25519PrivateKeyParameters(new SecureRandom());
    }
    // Only used in a deterministic interoperability unit test.
    AccessBox(byte[] testSecret) {
        secret = new X25519PrivateKeyParameters(testSecret, 0);
    }
    String capability() {
        return Base64.getUrlEncoder().encodeToString(secret.generatePublicKey().getEncoded());
    }
    static byte[] hsalsa20(byte[] key) {
        // HSalsa20 applies the Salsa20 core without feed-forward and takes
        // eight specified words. The input nonce here is sixteen zero bytes.
        int[] state = new int[16], output = new int[16];
        state[0] = 0x61707865; state[5] = 0x3320646e;
        state[10] = 0x79622d32; state[15] = 0x6b206574;
        for (int i = 0; i < 4; i++) {
            state[1 + i] = Pack.littleEndianToInt(key, 4*i);
            state[11 + i] = Pack.littleEndianToInt(key, 16+4*i);
        }
        Salsa20Engine.salsaCore(20, state, output);
        byte[] subkey = new byte[32];
        int[] words = {0, 5, 10, 15, 6, 7, 8, 9};
        for (int i=0; i<words.length; i++) {
            int w=words[i];
            Pack.intToLittleEndian(output[w] - state[w], subkey, i*4);
        }
        Arrays.fill(state,0); Arrays.fill(output,0);
        return subkey;
    }
    byte[] open(byte[] data, String peerKey) throws GeneralSecurityException {
        if (data.length < 40 || data.length > 65536) throw new GeneralSecurityException("Invalid encrypted reply");
        byte[] peer;
        try { peer = Base64.getUrlDecoder().decode(peerKey); }
        catch (RuntimeException e) { throw new GeneralSecurityException("Invalid peer key"); }
        if (peer.length!=32) throw new GeneralSecurityException("Invalid peer key");
        byte[] shared = new byte[32], key=null, polyKey=new byte[32], tag=new byte[16];
        try {
            secret.generateSecret(new X25519PublicKeyParameters(peer,0),shared,0);
            key=hsalsa20(shared);
            XSalsa20Engine stream=new XSalsa20Engine();
            stream.init(false,new ParametersWithIV(new KeyParameter(key),Arrays.copyOf(data,24)));
            stream.processBytes(polyKey,0,polyKey.length,polyKey,0);
            Poly1305 mac=new Poly1305();
            mac.init(new KeyParameter(polyKey));
            mac.update(data,40,data.length-40);
            mac.doFinal(tag,0);
            if(!MessageDigest.isEqual(tag,Arrays.copyOfRange(data,24,40))) throw new GeneralSecurityException("Invalid relay authentication tag");
            byte[] result=new byte[data.length-40];
            stream.processBytes(data,40,result.length,result,0);
            return result;
        } catch(IllegalArgumentException|IllegalStateException e) {
            throw new GeneralSecurityException("Invalid encrypted reply",e);
        } finally {
            Arrays.fill(shared,(byte)0);
            if(key!=null)Arrays.fill(key,(byte)0);
            Arrays.fill(polyKey,(byte)0);Arrays.fill(tag,(byte)0);
        }
    }
}
