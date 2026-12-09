package app.ruiz.framecontroller;

import android.content.Context;
import android.net.LocalSocket;
import android.net.LocalSocketAddress;
import android.os.Handler;
import android.os.PowerManager;
import android.util.Log;
import java.io.IOException;
import java.io.InputStream;

/**
 * Wakes the screen when a hand comes near the gesture sensor while the screen is off.
 * The frame-led helper owns the sensor: it switches to proximity mode while a watch
 * connection is open and back to gesture mode when it reports a hand or the
 * connection closes. The CPU must stay awake for it to sample, so a watch holds a
 * partial wake lock for its whole lifetime.
 */
final class ReachWake {
    static final String PREFERENCE = "reach_wake";
    private static final String TAG = "FrameController";
    private static final int WATCH = 0xff;
    private static final int ARMED = 1;
    private static final int HAND = 2;

    private final Handler main;
    private final Runnable onHand;
    private final PowerManager.WakeLock awake;
    private volatile LocalSocket socket;

    ReachWake(Context context, Handler main, Runnable onHand) {
        this.main = main;
        this.onHand = onHand;
        awake = context.getSystemService(PowerManager.class)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "FrameController:reach-wake");
        awake.setReferenceCounted(false);
    }

    private final Runnable begin = this::begin;

    /**
     * Main thread only. Starts watching after {@code delayMs}. The wake lock is held
     * from now: a Handler delay does not advance while the processor is suspended,
     * so without it the frame could suspend first and never start watching.
     */
    void start(long delayMs) {
        stop();
        awake.acquire();
        main.postDelayed(begin, delayMs);
    }

    private void begin() {
        LocalSocket watch = new LocalSocket(LocalSocket.SOCKET_SEQPACKET);
        socket = watch;
        new Thread(() -> watch(watch), "reach-wake").start();
    }

    /** Main thread only. The helper returns the sensor to gesture mode on hangup. */
    void stop() {
        main.removeCallbacks(begin);
        LocalSocket watch = socket;
        socket = null;
        if (watch != null) close(watch);
        awake.release();
    }

    private void watch(LocalSocket watch) {
        int reply = -1;
        try {
            watch.connect(new LocalSocketAddress("frame-led", LocalSocketAddress.Namespace.RESERVED));
            watch.getOutputStream().write(WATCH);
            InputStream input = watch.getInputStream();
            if (input.read() == ARMED) reply = input.read();
            else Log.w(TAG, "Reach-to-wake unavailable");
        } catch (IOException error) {
            if (isCurrent(watch)) Log.w(TAG, "Reach-to-wake stopped", error);
        }
        boolean hand = reply == HAND;
        main.post(() -> {
            if (socket != watch) return;
            stop();
            if (hand) {
                Log.i(TAG, "Hand near the frame");
                onHand.run();
            }
        });
    }

    private boolean isCurrent(LocalSocket watch) {
        return socket == watch;
    }

    private static void close(LocalSocket watch) {
        try {
            watch.shutdownInput();
        } catch (IOException | RuntimeException ignored) {
            // Not connected yet; closing is enough.
        }
        try {
            watch.close();
        } catch (IOException ignored) {
            // Already closed by the helper.
        }
    }
}
