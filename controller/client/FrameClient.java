package app.ruiz.framecontroller;

import java.io.Console;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Arrays;

public final class FrameClient {
    public static void main(String[] args) throws Exception {
        if (args.length < 3 || args.length > 4
                || !(args[0].equals("pair") && args.length == 3 || args[0].equals("send") && args.length == 4)) {
            throw new IllegalArgumentException("pair IP CREDENTIAL_FILE | send IP CREDENTIAL_FILE JSON");
        }
        boolean pairing = args[0].equals("pair");
        Path file = Paths.get(args[2]);
        if (pairing && Files.exists(file)) throw new IllegalArgumentException("Credential file already exists");
        try (Socket socket = new Socket()) {
            char[] code = null;
            if (pairing) {
                Console console = System.console();
                if (console == null) throw new IllegalStateException("Pairing requires an interactive terminal");
                code = console.readPassword("Six-character code: ");
                if (code == null || code.length != 6) throw new IllegalArgumentException("Expected six characters");
                for (int i = 0; i < code.length; i++) code[i] = Character.toUpperCase(code[i]);
            }
            socket.connect(new InetSocketAddress(args[1], 8765), 2500);
            socket.setSoTimeout(6500);
            DataInputStream in = new DataInputStream(socket.getInputStream());
            DataOutputStream out = new DataOutputStream(socket.getOutputStream());
            out.writeInt(FrameWire.MAGIC);
            out.writeByte(pairing ? FrameWire.PAIR : FrameWire.CONTROL);
            if (pairing) {
                byte[] secret = FrameWire.pair(in, out, code, false);
                byte[] nonce = FrameWire.read(in, 32);
                byte[] credential = FrameWire.receive(in, FrameWire.key("credential", secret, nonce));
                if (credential.length != 48) throw new IllegalStateException("Invalid credential");
                Files.createFile(file, PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")));
                Files.write(file, credential);
                System.out.println("Paired");
            } else {
                if (!Files.getPosixFilePermissions(file).equals(PosixFilePermissions.fromString("rw-------"))) {
                    throw new IllegalArgumentException("Credential file must have mode 0600");
                }
                byte[] credential = Files.readAllBytes(file);
                if (credential.length != 48) throw new IllegalArgumentException("Invalid credential file");
                byte[] secret = Arrays.copyOfRange(credential, 16, 48);
                out.write(credential, 0, 16);
                byte[] nonce = FrameWire.read(in, 32);
                FrameWire.send(out, FrameWire.key("request", secret, nonce),
                        args[3].getBytes(StandardCharsets.UTF_8));
                System.out.println(new String(FrameWire.receive(in, FrameWire.key("response", secret, nonce)),
                        StandardCharsets.UTF_8));
            }
        }
    }
}
