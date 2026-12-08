package app.ruiz.framecontroller;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.InetAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

public final class StatusApiTest {
    private static String request(int port, String line, String host, String auth) throws IOException {
        try (Socket socket = new Socket("127.0.0.1", port)) {
            socket.setSoTimeout(3000);
            socket.getOutputStream().write((line + "\r\nHost: " + host + "\r\n"
                    + (auth == null ? "" : "Authorization: " + auth + "\r\n") + "\r\n")
                    .getBytes(StandardCharsets.US_ASCII));
            return new BufferedReader(new InputStreamReader(socket.getInputStream(),
                    StandardCharsets.UTF_8)).lines().collect(Collectors.joining("\n"));
        }
    }

    private static String authorization(byte[] secret, long timestamp, String nonce) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(secret, "HmacSHA256"));
        byte[] signature = mac.doFinal(("GET\n/v1/status\n" + timestamp + "\n" + nonce)
                .getBytes(StandardCharsets.US_ASCII));
        StringBuilder header = new StringBuilder("FrameHMAC " + timestamp + ":" + nonce + ":");
        for (byte b : signature) {
            header.append(String.format("%02x", b & 255));
        }
        return header.toString();
    }

    private static void check(String response, int code, String expected) {
        if (!response.startsWith("HTTP/1.1 " + code + " ") || !response.contains(expected)) {
            throw new AssertionError(response);
        }
    }

    public static void main(String[] args) throws Exception {
        AtomicBoolean display = new AtomicBoolean(true);
        AtomicReference<IOException> failure = new AtomicReference<>();
        byte[] secret = new byte[32];
        StatusApi api = new StatusApi(InetAddress.getByName("127.0.0.1"), 0, secret,
                () -> "{\"display_on\":" + display.get() + "}");
        Thread server = new Thread(() -> {
            try {
                api.serve();
            } catch (IOException error) {
                failure.set(error);
            }
        });
        server.start();
        try {
            int port = api.port();
            String host = "127.0.0.1:" + port;
            String status = "GET /v1/status HTTP/1.1";
            long now = System.currentTimeMillis() / 1000;
            String first = authorization(secret, now, "00000000000000000000000000000001");
            String second = authorization(secret, now, "00000000000000000000000000000002");
            check(request(port, status, host, null), 401, "unauthorized");
            check(request(port, status, host, first), 200, "{\"display_on\":true}");
            check(request(port, status, host, first), 401, "unauthorized");
            check(request(port, status, host,
                    authorization(secret, now - 60, "00000000000000000000000000000003")), 401, "unauthorized");
            byte[] wrongKey = secret.clone();
            wrongKey[0] = 1;
            check(request(port, status, host,
                    authorization(wrongKey, now, "00000000000000000000000000000002")), 401, "unauthorized");
            display.set(false);
            check(request(port, status, host, second), 200, "{\"display_on\":false}");
            check(request(port, "POST /v1/status HTTP/1.1", host, null), 405, "Allow: GET");
            check(request(port, "GET /v1/other HTTP/1.1", host, null), 404, "not_found");
            check(request(port, status, "example.test:" + port, null), 400, "bad_request");
            check(request(port, "", host, null), 400, "bad_request");
        } finally {
            api.close();
            server.join(3000);
        }
        if (server.isAlive() || failure.get() != null) {
            throw new AssertionError("Listener did not shut down cleanly", failure.get());
        }
        System.out.println("Status API tests passed");
    }
}
