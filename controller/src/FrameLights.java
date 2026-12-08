package app.ruiz.framecontroller;

import android.content.Context;
import android.net.LocalSocket;
import android.net.LocalSocketAddress;
import android.util.Log;
import java.io.IOException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

final class FrameLights {
    static final int DEFAULT_SECONDS = 5;
    private static final ExecutorService WORKER = Executors.newSingleThreadExecutor();

    static void pulse(Context context) {
        int seconds = FrameKeys.preferences(context).getInt("light_seconds", DEFAULT_SECONDS);
        if (seconds > 0) {
            request(seconds);
        }
    }

    static void request(int seconds) {
        WORKER.execute(() -> {
            try (LocalSocket socket = new LocalSocket(LocalSocket.SOCKET_SEQPACKET)) {
                socket.connect(new LocalSocketAddress("frame-led", LocalSocketAddress.Namespace.RESERVED));
                socket.setSoTimeout(500);
                socket.getOutputStream().write(seconds);
                if (socket.getInputStream().read() != 1) {
                    Log.w("FrameController", "Button lighting request failed");
                }
            } catch (IOException error) {
                Log.w("FrameController", "Button lighting unavailable", error);
            }
        });
    }
}
