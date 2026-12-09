package app.ruiz.framecontroller;

import android.app.AlarmManager;
import android.app.KeyguardManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.media.AudioManager;
import android.net.ConnectivityManager;
import android.net.LinkAddress;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.IBinder;
import android.os.PowerManager;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.Base64;
import android.util.Log;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import org.json.JSONArray;
import org.json.JSONObject;

public final class FrameLan extends Service {
    static final int PORT = 8765;
    private static final String CHANNEL = "frame-lan";
    private static final String ALPHABET = "23456789ABCDEFGHJKLMNPQRSTUVWXYZ";
    private static String code;
    private static long expires;
    private static int attempts;
    private volatile boolean stopped;
    private volatile ServerSocket server;
    private volatile Socket client;
    private final ScheduledExecutorService timer = Executors.newSingleThreadScheduledExecutor();

    static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences("frame_lan", MODE_PRIVATE);
    }

    static void sync(Context context) {
        Intent intent = new Intent(context, FrameLan.class);
        if (prefs(context).getBoolean("enabled", false)) context.startForegroundService(intent);
        else context.stopService(intent);
    }

    static synchronized String pairingCode() {
        StringBuilder value = new StringBuilder();
        for (int i = 0; i < 6; i++) {
            value.append(ALPHABET.charAt(FrameWire.RANDOM.nextInt(ALPHABET.length())));
        }
        expires = SystemClock.elapsedRealtime() + 120000;
        attempts = 5;
        return code = value.toString();
    }

    private static synchronized char[] attempt() {
        return code == null || attempts <= 0 || SystemClock.elapsedRealtime() >= expires
                ? null : (--attempts >= 0 ? code.toCharArray() : null);
    }

    private static synchronized boolean finishPair(char[] original) {
        if (code == null || SystemClock.elapsedRealtime() >= expires
                || !Arrays.equals(code.toCharArray(), original)) return false;
        code = null;
        return true;
    }

    static synchronized void closePairing() {
        code = null;
    }

    private static int value(byte[] bytes) {
        int result = 0;
        for (byte b : bytes) result = (result << 8) | (b & 255);
        return result;
    }

    private static boolean clientAllowed(LinkAddress link, InetAddress peer) {
        if (!(peer instanceof Inet4Address) || !peer.isSiteLocalAddress()) return false;
        int prefix = link.getPrefixLength();
        if (prefix < 8 || prefix >= 32) return false;
        int mask = -1 << (32 - prefix);
        return ((value(link.getAddress().getAddress()) ^ value(peer.getAddress())) & mask) == 0;
    }

    static LinkAddress wifi(Context context) {
        ConnectivityManager manager = context.getSystemService(ConnectivityManager.class);
        for (Network network : manager.getAllNetworks()) {
            NetworkCapabilities caps = manager.getNetworkCapabilities(network);
            if (caps == null || !caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
                    || caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) continue;
            LinkProperties links = manager.getLinkProperties(network);
            if (links == null) continue;
            for (LinkAddress link : links.getLinkAddresses()) {
                if (link.getAddress() instanceof Inet4Address && link.getAddress().isSiteLocalAddress()
                        && link.getPrefixLength() >= 8 && link.getPrefixLength() < 32) return link;
            }
        }
        return null;
    }

    @Override public void onCreate() {
        super.onCreate();
        getSystemService(NotificationManager.class).createNotificationChannel(
                new NotificationChannel(CHANNEL, "Frame LAN control", NotificationManager.IMPORTANCE_LOW));
        startForeground(8756, new Notification.Builder(this, CHANNEL)
                .setSmallIcon(android.R.drawable.ic_menu_manage)
                .setContentTitle("Frame LAN control enabled").setOngoing(true).build());
        new Thread(this::serve, "frame-lan").start();
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (!prefs(this).getBoolean("enabled", false)) stopSelf();
        return START_STICKY;
    }

    @Override public IBinder onBind(Intent intent) { return null; }

    @Override public void onDestroy() {
        stopped = true;
        closePairing();
        try { if (server != null) server.close(); } catch (Exception ignored) {}
        try { if (client != null) client.close(); } catch (Exception ignored) {}
        timer.shutdownNow();
        super.onDestroy();
    }

    private void serve() {
        while (!stopped && prefs(this).getBoolean("enabled", false)) {
            LinkAddress bind = wifi(this);
            if (bind == null) {
                SystemClock.sleep(1000);
                continue;
            }
            try (ServerSocket listener = new ServerSocket()) {
                server = listener;
                listener.setReuseAddress(true);
                listener.bind(new InetSocketAddress(bind.getAddress(), PORT), 4);
                listener.setSoTimeout(1000);
                while (!stopped && bind.equals(wifi(this))) {
                    try (Socket peer = listener.accept()) {
                        client = peer;
                        if (!stopped && clientAllowed(bind, peer.getInetAddress())) {
                            peer.setSoTimeout(3500);
                            ScheduledFuture<?> limit = timer.schedule(() -> {
                                try { peer.close(); } catch (Exception ignored) {}
                            }, 6, TimeUnit.SECONDS);
                            try { handle(peer); } catch (Exception ignored) {
                                // Reject invalid or incomplete exchanges without exposing details to the peer.
                            } finally { limit.cancel(false); }
                        }
                    } catch (SocketTimeoutException ignored) {}
                }
            } catch (Exception error) {
                if (!stopped) Log.w("FrameController", "LAN listener unavailable", error);
                SystemClock.sleep(1000);
            }
        }
    }

    private void handle(Socket peer) throws Exception {
        DataInputStream in = new DataInputStream(peer.getInputStream());
        DataOutputStream out = new DataOutputStream(peer.getOutputStream());
        if (in.readInt() != FrameWire.MAGIC) return;
        byte[] nonce = FrameWire.random(32);
        int mode = in.readUnsignedByte();
        SharedPreferences prefs = prefs(this);
        if (mode == FrameWire.PAIR) {
            char[] original = attempt();
            if (original == null) return;
            try {
                byte[] secret = FrameWire.pair(in, out, original.clone(), true);
                if (!prefs.getBoolean("enabled", false) || stopped || !finishPair(original)) return;
                byte[] id = FrameWire.random(16), credential = FrameWire.random(32);
                if (prefs.getAll().size() >= 17
                        || !prefs.edit().putString("client_" + base64(id), base64(credential)).commit()) return;
                byte[] response = Arrays.copyOf(id, 48);
                System.arraycopy(credential, 0, response, 16, 32);
                out.write(nonce);
                FrameWire.send(out, FrameWire.key("credential", secret, nonce), response);
            } finally {
                Arrays.fill(original, '\0');
            }
        } else if (mode == FrameWire.CONTROL) {
            String id = "client_" + base64(FrameWire.read(in, 16));
            String encoded = prefs.getString(id, null);
            if (encoded == null) return;
            byte[] secret = Base64.decode(encoded, Base64.NO_WRAP);
            out.write(nonce);
            byte[] request = FrameWire.receive(in, FrameWire.key("request", secret, nonce));
            if (!encoded.equals(prefs.getString(id, null)) || stopped
                    || !prefs.getBoolean("enabled", false)) return;
            JSONObject response;
            try {
                response = command(new JSONObject(new String(request, StandardCharsets.UTF_8)));
                if (!response.has("ok")) response.put("ok", true);
            } catch (Exception error) {
                response = new JSONObject().put("ok", false).put("error", "invalid_or_unavailable");
            }
            FrameWire.send(out, FrameWire.key("response", secret, nonce),
                    response.toString().getBytes(StandardCharsets.UTF_8));
        }
    }

    private static String base64(byte[] value) { return Base64.encodeToString(value, Base64.NO_WRAP); }

    private static final String[] INPUTS = {"star", "volume", "portrait", "landscape",
            FrameKeys.SWIPE_ARROWS, ReachWake.PREFERENCE};

    private JSONObject command(JSONObject data) throws Exception {
        AudioManager audio = getSystemService(AudioManager.class);
        PowerManager power = getSystemService(PowerManager.class);
        SharedPreferences keys = FrameKeys.preferences(this);
        String action = data.getString("action");
        JSONObject result = new JSONObject();
        switch (action) {
            case "status":
                return result.put("display_on", power.isInteractive())
                        .put("photo_app", PhotoApp.selected(this))
                        .put("photo_app_installed", PhotoApp.installed(this))
                        .put("photo_app_foreground", FrameKeys.foreground())
                        .put("photo_app_launch", nullable(PhotoApp.lastLaunch()))
                        .put("last_sleep_reason", nullable(FrameAlarm.lastSleepReason(power)))
                        .put("local_time", Instant.now().atZone(ZoneId.systemDefault()).toString())
                        .put("system_zone", ZoneId.systemDefault().getId())
                        .put("auto_time_zone", Settings.Global.getInt(getContentResolver(),
                                Settings.Global.AUTO_TIME_ZONE, 0) != 0)
                        .put("screen_timeout_ms", Settings.System.getInt(getContentResolver(),
                                Settings.System.SCREEN_OFF_TIMEOUT, -1))
                        .put("keyguard_showing", getSystemService(KeyguardManager.class).isKeyguardLocked())
                        .put("volume", audio.getStreamVolume(AudioManager.STREAM_MUSIC))
                        .put("name", FrameName.get(this))
                        .put("brightness", FrameBrightness.setting(this))
                        .put("brightness_on_screen", FrameBrightness.onScreen(this))
                        .put("auto_brightness", FrameBrightness.automatic(this))
                        .put("stay_awake", new ScheduleStore(this).stayAwake())
                        .put("night_sleep_at", nullable(nightSleepAt()));
            case "open":
                return launchPhotoApp(result);
            case "wake":
                if (!FrameAlarm.changePower(this, true)) throw new IllegalStateException();
                return launchPhotoApp(result.put("wake_requested", true));
            case "sleep":
                if (!FrameAlarm.changePower(this, false)) throw new IllegalStateException();
                break;
            case "stay_awake":
                Object stay = data.get("value");
                if (!(stay instanceof Boolean)) throw new IllegalArgumentException();
                FrameAlarm.setStayAwake(this, (Boolean) stay);
                return result.put("stay_awake", stay).put("night_sleep_at", nullable(nightSleepAt()));
            case "screen_timeout":
                int timeout = range(data, "seconds", 30, 86400) * 1000;
                if (!Settings.System.putInt(getContentResolver(), Settings.System.SCREEN_OFF_TIMEOUT,
                        timeout)) throw new IllegalStateException();
                return result.put("screen_timeout_ms", timeout);
            case "set_system_zone":
                String zone = data.getString("zone");
                if (!ZoneId.getAvailableZoneIds().contains(zone)) throw new IllegalArgumentException();
                int previous = Settings.Global.getInt(getContentResolver(), Settings.Global.AUTO_TIME_ZONE, 0);
                if (!Settings.Global.putInt(getContentResolver(), Settings.Global.AUTO_TIME_ZONE, 0)) {
                    throw new IllegalStateException();
                }
                try {
                    getSystemService(AlarmManager.class).setTimeZone(zone);
                } catch (RuntimeException error) {
                    Settings.Global.putInt(getContentResolver(), Settings.Global.AUTO_TIME_ZONE, previous);
                    throw error;
                }
                return result.put("system_zone_requested", zone).put("auto_time_zone", false);
            case "next": case "previous":
                if (!FrameKeys.navigate(action.equals("next") ? 1 : -1)) throw new IllegalStateException();
                break;
            case "key":
                if (!FrameKeys.press(data.getString("key"))) throw new IllegalStateException();
                break;
            case "volume":
                audio.setStreamVolume(AudioManager.STREAM_MUSIC,
                        range(data, "value", 0, audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)), 0);
                break;
            case "brightness":
                if (!FrameBrightness.set(this, range(data, "value", 1, 255))) throw new IllegalStateException();
                break;
            case "auto_brightness":
                Object automatic = data.get("value");
                if (!(automatic instanceof Boolean)) throw new IllegalArgumentException();
                if (!FrameBrightness.setAutomatic(this, (Boolean) automatic)) throw new IllegalStateException();
                return result.put("auto_brightness", automatic);
            case "set_name":
                if (!FrameName.set(this, data.getString("name"))) throw new IllegalStateException();
                return result.put("name", FrameName.get(this));
            case "orientation":
                int rotation = range(data, "value", -1, 3);
                if (rotation >= 0 && !Settings.System.putInt(getContentResolver(),
                        Settings.System.USER_ROTATION, rotation)) throw new IllegalStateException();
                if (!Settings.System.putInt(getContentResolver(), Settings.System.ACCELEROMETER_ROTATION,
                        rotation < 0 ? 1 : 0)) throw new IllegalStateException();
                break;
            case "inputs":
                for (String key : INPUTS) {
                    result.put(key, keys.getBoolean(key, true));
                }
                return result.put("light_seconds", keys.getInt("light_seconds", FrameLights.DEFAULT_SECONDS));
            case "set_input":
                String name = data.getString("name");
                if (!Arrays.asList(INPUTS).contains(name)
                        || !keys.edit().putBoolean(name, data.getBoolean("enabled")).commit()) throw new IllegalArgumentException();
                break;
            case "lights":
                int seconds = range(data, "seconds", 0, 60);
                if (!keys.edit().putInt("light_seconds", seconds).commit()) throw new IllegalStateException();
                FrameLights.request(seconds);
                break;
            case "photo_apps":
                JSONArray apps = new JSONArray();
                for (PhotoAppList.Entry app : PhotoApp.choices(this)) {
                    apps.put(new JSONObject().put("package", app.packageName).put("label", app.label));
                }
                return result.put("selected", PhotoApp.selected(this)).put("apps", apps);
            case "set_photo_app":
                if (!PhotoApp.select(this, data.getString("package"))) throw new IllegalArgumentException();
                return result.put("photo_app", PhotoApp.selected(this));
            case "schedule": return schedule(new ScheduleStore(this).load());
            case "set_schedule":
                FrameSchedule desired = new FrameSchedule(data.getBoolean("enabled"),
                        LocalTime.parse(data.getString("wake")), LocalTime.parse(data.getString("sleep")),
                        ZoneId.of(data.getString("zone")), range(data, "days", 0, FrameSchedule.ALL_DAYS));
                if (desired.wake.getSecond() != 0 || desired.sleep.getSecond() != 0
                        || desired.wake.getNano() != 0 || desired.sleep.getNano() != 0) throw new IllegalArgumentException();
                android.os.Handler main = new android.os.Handler(getMainLooper());
                java.util.concurrent.FutureTask<JSONObject> update = new java.util.concurrent.FutureTask<>(() -> {
                    ScheduleStore store = new ScheduleStore(this);
                    if (desired.enabled && !store.load().enabled) throw new IllegalStateException();
                    if (!store.save(desired)) throw new IllegalStateException();
                    store.setArmed(FrameAlarm.arm(this, desired, Instant.now()));
                    return schedule(desired);
                });
                main.post(update);
                return update.get(2, TimeUnit.SECONDS);
            default: throw new IllegalArgumentException();
        }
        return result;
    }

    private JSONObject launchPhotoApp(JSONObject result) throws Exception {
        boolean requested = PhotoApp.open(this);
        Object foreground = FrameKeys.foreground();
        for (int i = 0; requested && Boolean.FALSE.equals(foreground) && i < 5; i++) {
            SystemClock.sleep(200);
            foreground = FrameKeys.foreground();
        }
        return result.put("ok", requested)
                .put("photo_app_launch", nullable(PhotoApp.lastLaunch()))
                .put("photo_app_foreground", foreground);
    }

    private String nightSleepAt() {
        Instant at = new ScheduleStore(this).nightSleepAt();
        return at == null ? null : at.toString();
    }

    private static Object nullable(String value) {
        return value == null ? JSONObject.NULL : value;
    }

    private static int range(JSONObject data, String name, int min, int max) throws Exception {
        Object value = data.get(name);
        if (!(value instanceof Integer) || (int) value < min || (int) value > max) throw new IllegalArgumentException();
        return (int) value;
    }

    private static JSONObject schedule(FrameSchedule value) throws Exception {
        FrameSchedule.Transition next = value.nextAfter(Instant.now());
        return new JSONObject().put("enabled", value.enabled).put("wake", value.wake.toString())
                .put("sleep", value.sleep.toString()).put("zone", value.zone.getId()).put("days", value.days)
                .put("next", next == null ? JSONObject.NULL : next.at.toString())
                .put("next_action", next == null ? JSONObject.NULL : next.wake ? "wake" : "sleep");
    }
}
