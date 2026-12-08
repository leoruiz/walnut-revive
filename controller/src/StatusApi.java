package app.ruiz.framecontroller;

import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

final class StatusApi implements AutoCloseable {
    private final ServerSocket listener = new ServerSocket();
    private final Supplier<String> status;
    private final SecretKeySpec key;
    private final Map<String, Long> usedNonces = new HashMap<>();
    private final String address;
    private Socket activeClient;

    StatusApi(InetAddress address, int port, byte[] secret, Supplier<String> status) throws IOException {
        this.address = address.getHostAddress();
        this.key = new SecretKeySpec(secret, "HmacSHA256");
        this.status = status;
        try {
            listener.bind(new InetSocketAddress(address, port), 4);
        } catch (IOException error) {
            listener.close();
            throw error;
        }
    }

    int port() {
        return listener.getLocalPort();
    }

    void serve() throws IOException {
        while (!listener.isClosed()) {
            try (Socket client = listener.accept()) {
                synchronized (this) {
                    if (listener.isClosed()) {
                        return;
                    }
                    activeClient = client;
                }
                try {
                    handle(client);
                } catch (IOException ignored) {
                    // A stalled or disconnected client must not stop the listener.
                } finally {
                    synchronized (this) {
                        activeClient = null;
                    }
                }
            } catch (IOException error) {
                if (!listener.isClosed()) {
                    throw error;
                }
            }
        }
    }

    private void handle(Socket client) throws IOException {
        InputStream input = new BufferedInputStream(client.getInputStream());
        StringBuilder request = new StringBuilder();
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(1);
        for (int i = 0; i < 4096; i++) {
            long left = deadline - System.nanoTime();
            if (left <= 0) {
                return;
            }
            client.setSoTimeout((int) TimeUnit.NANOSECONDS.toMillis(left) + 1);
            int c = input.read();
            if (c == -1) {
                return;
            }
            request.append((char) c);
            int end = request.length();
            if (c == '\n' && end >= 4 && request.substring(end - 4).equals("\r\n\r\n")) {
                respond(client, request.toString());
                return;
            }
        }
        send(client, "400 Bad Request", "{\"error\":\"bad_request\"}");
    }

    private void respond(Socket client, String request) throws IOException {
        String[] lines = request.split("\r\n", -1);
        String[] first = lines[0].split(" ", -1);
        String host = null;
        String auth = null;
        for (int i = 1; i < lines.length; i++) {
            if (lines[i].regionMatches(true, 0, "Host:", 0, 5)) {
                if (host != null) {
                    send(client, "400 Bad Request", "{\"error\":\"bad_request\"}");
                    return;
                }
                host = lines[i].substring(5).trim();
            } else if (lines[i].regionMatches(true, 0, "Authorization:", 0, 14)) {
                if (auth != null) {
                    send(client, "400 Bad Request", "{\"error\":\"bad_request\"}");
                    return;
                }
                auth = lines[i].substring(14).trim();
            }
        }
        if (first.length != 3 || !first[2].equals("HTTP/1.1")
                || !(address + ":" + port()).equals(host)) {
            send(client, "400 Bad Request", "{\"error\":\"bad_request\"}");
        } else if (!first[1].equals("/v1/status")) {
            send(client, "404 Not Found", "{\"error\":\"not_found\"}");
        } else if (!first[0].equals("GET")) {
            send(client, "405 Method Not Allowed", "{\"error\":\"method_not_allowed\"}");
        } else if (!authenticate(auth)) {
            send(client, "401 Unauthorized", "{\"error\":\"unauthorized\"}");
        } else {
            send(client, "200 OK", status.get());
        }
    }

    private boolean authenticate(String authorization) {
        if (authorization == null || !authorization.matches("FrameHMAC [0-9]{10}:[0-9a-f]{32}:[0-9a-f]{64}")) {
            return false;
        }
        String[] fields = authorization.substring(10).split(":");
        long now = System.currentTimeMillis() / 1000;
        long timestamp = Long.parseLong(fields[0]);
        if (timestamp < now - 30 || timestamp > now + 30) {
            return false;
        }
        usedNonces.values().removeIf(expiry -> expiry < System.nanoTime());
        if (usedNonces.size() >= 256 || usedNonces.containsKey(fields[1])) {
            return false;
        }
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(key);
            String message = "GET\n/v1/status\n" + fields[0] + "\n" + fields[1];
            byte[] expected = mac.doFinal(message.getBytes(StandardCharsets.US_ASCII));
            byte[] provided = new byte[expected.length];
            for (int i = 0; i < provided.length; i++) {
                provided[i] = (byte) Integer.parseInt(fields[2].substring(i * 2, i * 2 + 2), 16);
            }
            if (!MessageDigest.isEqual(expected, provided)) {
                return false;
            }
        } catch (GeneralSecurityException unavailable) {
            return false;
        }
        usedNonces.put(fields[1], System.nanoTime() + TimeUnit.SECONDS.toNanos(61));
        return true;
    }

    private static void send(Socket client, String result, String json) throws IOException {
        byte[] body = json.getBytes(StandardCharsets.UTF_8);
        String headers = "HTTP/1.1 " + result + "\r\nConnection: close\r\n"
                + "Content-Type: application/json\r\nCache-Control: no-store\r\n"
                + "X-Content-Type-Options: nosniff\r\n"
                + (result.startsWith("405") ? "Allow: GET\r\n" : "")
                + (result.startsWith("401") ? "WWW-Authenticate: FrameHMAC\r\n" : "")
                + "Content-Length: " + body.length + "\r\n\r\n";
        client.getOutputStream().write(headers.getBytes(StandardCharsets.US_ASCII));
        client.getOutputStream().write(body);
    }

    @Override public synchronized void close() throws IOException {
        try {
            listener.close();
        } finally {
            if (activeClient != null) {
                activeClient.close();
            }
        }
    }
}
