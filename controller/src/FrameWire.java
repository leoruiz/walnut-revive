package app.ruiz.framecontroller;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Arrays;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.bouncycastle.crypto.agreement.jpake.JPAKEParticipant;
import org.bouncycastle.crypto.agreement.jpake.JPAKERound1Payload;
import org.bouncycastle.crypto.agreement.jpake.JPAKERound2Payload;
import org.bouncycastle.crypto.agreement.jpake.JPAKERound3Payload;

final class FrameWire {
    static final int MAGIC = 0x46524d31;
    static final int PAIR = 1, CONTROL = 2;
    static final SecureRandom RANDOM = new SecureRandom();

    static byte[] random(int length) {
        byte[] bytes = new byte[length];
        RANDOM.nextBytes(bytes);
        return bytes;
    }

    static byte[] read(DataInputStream in, int length) throws IOException {
        byte[] bytes = new byte[length];
        in.readFully(bytes);
        return bytes;
    }

    private static BigInteger number(DataInputStream in) throws IOException {
        int size = in.readUnsignedShort();
        if (size < 1 || size > 385) throw new IOException("Invalid PAKE field");
        return new BigInteger(read(in, size));
    }

    private static void number(DataOutputStream out, BigInteger value) throws IOException {
        byte[] bytes = value.toByteArray();
        out.writeShort(bytes.length);
        out.write(bytes);
    }

    private static BigInteger[] proof(DataInputStream in) throws IOException {
        return new BigInteger[]{number(in), number(in)};
    }

    private static void proof(DataOutputStream out, BigInteger[] values) throws IOException {
        for (BigInteger value : values) number(out, value);
    }

    static byte[] pair(DataInputStream in, DataOutputStream out, char[] code, boolean frame)
            throws Exception {
        String client = "frame-lan-v1/client", device = "frame-lan-v1/frame";
        String peer = frame ? client : device;
        JPAKEParticipant participant = new JPAKEParticipant(frame ? device : client, code);
        Arrays.fill(code, '\0');
        JPAKERound1Payload one = participant.createRound1PayloadToSend();
        number(out, one.getGx1());
        number(out, one.getGx2());
        proof(out, one.getKnowledgeProofForX1());
        proof(out, one.getKnowledgeProofForX2());
        out.flush();
        participant.validateRound1PayloadReceived(new JPAKERound1Payload(peer,
                number(in), number(in), proof(in), proof(in)));
        JPAKERound2Payload two = participant.createRound2PayloadToSend();
        number(out, two.getA());
        proof(out, two.getKnowledgeProofForX2s());
        out.flush();
        participant.validateRound2PayloadReceived(new JPAKERound2Payload(peer, number(in), proof(in)));
        BigInteger key = participant.calculateKeyingMaterial();
        number(out, participant.createRound3PayloadToSend(key).getMacTag());
        out.flush();
        participant.validateRound3PayloadReceived(new JPAKERound3Payload(peer, number(in)), key);
        return key("pair", key.toByteArray(), new byte[0]);
    }

    static byte[] key(String direction, byte[] secret, byte[] challenge) throws GeneralSecurityException {
        javax.crypto.Mac mac = javax.crypto.Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(secret, "HmacSHA256"));
        mac.update(("frame-lan-v1/" + direction + "\0").getBytes(StandardCharsets.US_ASCII));
        return mac.doFinal(challenge);
    }

    private static byte[] crypt(int mode, byte[] key, byte[] value) throws GeneralSecurityException {
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        // Each direction has a separate key used once per random server challenge.
        cipher.init(mode, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, new byte[12]));
        return cipher.doFinal(value);
    }

    static void send(DataOutputStream out, byte[] key, byte[] value) throws Exception {
        if (value.length > 2048) throw new IOException("Frame message too large");
        byte[] sealed = crypt(Cipher.ENCRYPT_MODE, key, value);
        out.writeShort(sealed.length);
        out.write(sealed);
        out.flush();
    }

    static byte[] receive(DataInputStream in, byte[] key) throws Exception {
        int size = in.readUnsignedShort();
        if (size < 16 || size > 2064) throw new IOException("Invalid frame message");
        return crypt(Cipher.DECRYPT_MODE, key, read(in, size));
    }
}
