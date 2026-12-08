package app.ruiz.framecontroller;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.Arrays;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

public final class FrameWireTest {
    public static void main(String[] args) throws Exception {
        exchange("A7K9WX", true);
        exchange("A7K9WY", false);
        byte[] secret = FrameWire.random(32);
        byte[] nonce = FrameWire.random(32);
        byte[] key = FrameWire.key("request", secret, nonce);
        ByteArrayOutputStream wire = new ByteArrayOutputStream();
        byte[] message = {1, 2, 3};
        FrameWire.send(new DataOutputStream(wire), key, message);
        check(Arrays.equals(message, FrameWire.receive(input(wire), key)));
        reject(wire, FrameWire.key("response", secret, nonce));
        reject(wire, FrameWire.key("request", secret, FrameWire.random(32)));
        System.out.println("Frame LAN PAKE and authenticated records passed");
    }

    private static DataInputStream input(ByteArrayOutputStream wire) {
        return new DataInputStream(new ByteArrayInputStream(wire.toByteArray()));
    }

    private static void reject(ByteArrayOutputStream wire, byte[] wrong) throws Exception {
        try {
            FrameWire.receive(input(wire), wrong);
        } catch (javax.crypto.AEADBadTagException expected) {
            return;
        }
        throw new AssertionError("Accepted record with wrong direction or challenge");
    }

    private static byte[] handshake(Socket socket, String code, boolean frame) throws Exception {
        socket.setSoTimeout(7000);
        return FrameWire.pair(new DataInputStream(socket.getInputStream()),
                new DataOutputStream(socket.getOutputStream()), code.toCharArray(), frame);
    }

    private static void exchange(String password, boolean success) throws Exception {
        try (ServerSocket listener = new ServerSocket(0)) {
            FutureTask<byte[]> peer = new FutureTask<>(() -> {
                try (Socket socket = listener.accept()) {
                    return handshake(socket, "A7K9WX", true);
                } catch (org.bouncycastle.crypto.CryptoException rejected) {
                    return null;
                }
            });
            Thread server = new Thread(peer);
            server.setDaemon(true);
            server.start();
            byte[] local;
            try (Socket socket = new Socket("127.0.0.1", listener.getLocalPort())) {
                try {
                    local = handshake(socket, password, false);
                } catch (org.bouncycastle.crypto.CryptoException rejected) {
                    local = null;
                }
                byte[] remote = peer.get(8, TimeUnit.SECONDS);
                check(success ? local != null && Arrays.equals(local, remote) : local == null && remote == null);
            }
        }
    }

    private static void check(boolean condition) {
        if (!condition) throw new AssertionError("Unexpected LAN authentication result");
    }
}
