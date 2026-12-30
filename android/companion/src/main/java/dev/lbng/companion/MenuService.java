/* SPDX-License-Identifier: GPL-3.0-or-later */
package dev.lbng.companion;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.webkit.CookieManager;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.Proxy;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

public final class MenuService extends Service {
    static final String PORT = "port";
    static final String CODE = "code";
    static volatile int status = R.string.idle;
    private static final String CHANNEL = "menu";
    private static final String API = "/api/v1/android-companion";
    private static final String TITLE = "/resource/liquidbounce/#/title?static";
    private static final String FRAME_FORMAT_HEADER = "X-LiquidBounce-Frame-Format";
    private static final String LZ4_RGBA = "application/x-lbng-lz4-rgba";
    private static final int MAX_FRAME_EDGE = 2880;
    private static final int MAX_FRAME_PIXELS = 2880 * 1440;
    private static final int IO_TIMEOUT_MS = 2000;
    private static final int CONNECTION_GRACE_MS = 8000;
    private static final int FIRST_FRAME_TIMEOUT_MS = 20_000;
    private static final String TAG = "LiquidBounceCompanion";

    private final Handler main = new Handler(Looper.getMainLooper());
    private Connection connected;
    private final Map<Long, MenuDisplay> displays = new HashMap<>();

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null) {
            stopSelf(startId);
            return START_NOT_STICKY;
        }
        NotificationManager notifications = getSystemService(NotificationManager.class);
        notifications.createNotificationChannel(new NotificationChannel(CHANNEL,
            getString(R.string.notification), NotificationManager.IMPORTANCE_LOW));
        startForeground(1, new Notification.Builder(this, CHANNEL)
            .setContentTitle(getString(R.string.app_name)).setContentText(getString(R.string.notification))
            .setSmallIcon(android.R.drawable.stat_notify_sync).setOnlyAlertOnce(true).setOngoing(true)
            .setContentIntent(PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class),
                PendingIntent.FLAG_IMMUTABLE)).build());

        closeConnection();
        status = R.string.connecting;
        connected = new Connection(intent.getIntExtra(PORT, 0));
        connected.start(intent.getStringExtra(CODE));
        return START_NOT_STICKY;
    }

    private void closeConnection() {
        if (connected != null) {
            connected.close();
            connected = null;
        }
        displays.values().forEach(MenuDisplay::close);
        displays.clear();
    }

    @Override public IBinder onBind(Intent intent) { return null; }

    @Override public void onDestroy() {
        closeConnection();
        if (status != R.string.failed && status != R.string.menu_failed && status != R.string.lost) {
            status = R.string.idle;
        }
        super.onDestroy();
    }

    private void fail(Connection connection, int reason) {
        main.post(() -> {
            if (connected != connection) return;
            status = reason;
            stopSelf();
        });
    }

    private final class Connection {
        private final String origin;
        private final ScheduledExecutorService requests = Executors.newSingleThreadScheduledExecutor();
        private String cookie;
        private boolean lz4Frames;
        private long lastSuccess;
        private long sequence;
        private volatile boolean closed;
        private volatile boolean everUploaded;
        private final Runnable firstFrameTimeout = () -> {
            Log.w(TAG, "Paired, but the game has not accepted a menu frame");
            fail(this, R.string.menu_failed);
        };

        Connection(int port) { origin = "http://127.0.0.1:" + port; }

        void start(String code) {
            requests.execute(() -> {
                try {
                    pair(code);
                    main.post(() -> {
                        if (connected != this) return;
                        CookieManager.getInstance().setCookie(origin, cookie + "; HttpOnly; Path=/; SameSite=Strict",
                            accepted -> {
                                if (connected != this) return;
                                if (!accepted) {
                                    fail(this, R.string.failed);
                                    return;
                                }
                                status = R.string.loading;
                                main.postDelayed(firstFrameTimeout, FIRST_FRAME_TIMEOUT_MS);
                                lastSuccess = SystemClock.elapsedRealtime();
                                requests.scheduleWithFixedDelay(this::poll, 0, 25, TimeUnit.MILLISECONDS);
                            });
                    });
                } catch (IOException | JSONException e) {
                    fail(this, R.string.failed);
                }
            });
        }

        private void pair(String code) throws IOException, JSONException {
            HttpURLConnection request = open(API + "/pair");
            try {
                request.setRequestMethod("POST");
                request.setRequestProperty("X-LiquidBounce-Pair-Code", code);
                request.setRequestProperty(FRAME_FORMAT_HEADER, LZ4_RGBA);
                JSONObject reply = readJson(request);
                String auth = reply.getString("auth");
                if (!auth.matches("[a-zA-Z0-9_-]{1,256}") || !TITLE.equals(reply.getString("page"))) {
                    throw new IOException("Invalid pairing response");
                }
                cookie = "lb_auth=" + auth;
                lz4Frames = LZ4_RGBA.equals(reply.optString("frameFormat"));
            } finally {
                request.disconnect();
            }
        }

        private void poll() {
            try {
                JSONObject state = state();
                lastSuccess = SystemClock.elapsedRealtime();
                JSONArray views = state.getJSONArray("views");
                JSONArray events = state.getJSONArray("events");
                if (events.length() != 0) sequence = events.getJSONObject(events.length() - 1).getLong("sequence");
                main.post(() -> show(views, events));
            } catch (IOException | JSONException e) {
                if (SystemClock.elapsedRealtime() - lastSuccess > CONNECTION_GRACE_MS) fail(this, R.string.lost);
            }
        }

        private JSONObject state() throws IOException, JSONException {
            HttpURLConnection request = open(API + "/state?after=" + sequence);
            try {
                request.setRequestProperty("Cookie", cookie);
                return readJson(request);
            } finally {
                request.disconnect();
            }
        }

        private void show(JSONArray views, JSONArray events) {
            if (connected != this) return;
            try {
                if (views.length() > 4) throw new IllegalArgumentException("Too many Companion views");
                Set<Long> active = new HashSet<>();
                for (int i = 0; i < views.length(); i++) active.add(views.getJSONObject(i).getLong("id"));
                displays.entrySet().removeIf(entry -> {
                    if (active.contains(entry.getKey())) return false;
                    entry.getValue().close();
                    return true;
                });
                for (int i = 0; i < views.length(); i++) {
                    JSONObject view = views.getJSONObject(i);
                    long id = view.getLong("id");
                    if (displays.containsKey(id)) continue;
                    int width = view.getInt("width");
                    int height = view.getInt("height");
                    int maxWidth = lz4Frames ? MAX_FRAME_EDGE : 1280;
                    int maxHeight = lz4Frames ? MAX_FRAME_EDGE : 900;
                    if (width < 1 || height < 1 || width > maxWidth || height > maxHeight ||
                        (long) width * height > MAX_FRAME_PIXELS) {
                        throw new IllegalArgumentException("Invalid viewport");
                    }
                    String route = view.getString("route");
                    int sourceWidth = view.getInt("sourceWidth");
                    String url = origin + "/resource/liquidbounce/#/" + route + "?static&sourceWidth=" + sourceWidth;
                    MenuDisplay display = new MenuDisplay(MenuService.this, url, route, width, height, lz4Frames,
                        (bytes, length) -> upload(id, bytes, length), () -> {
                            if (displays.containsKey(id)) fail(this, R.string.menu_failed);
                        });
                    displays.put(id, display);
                }
                for (int i = 0; i < events.length(); i++) {
                    JSONObject event = events.getJSONObject(i);
                    MenuDisplay display = displays.get(event.getLong("view"));
                    if (display != null) display.input(event);
                }
            } catch (RuntimeException | JSONException e) {
                Log.w(TAG, "Could not render the game interface", e);
                fail(this, R.string.menu_failed);
            }
        }

        private boolean upload(long id, byte[] bytes, int length) {
            if (closed) return true;
            try {
                HttpURLConnection upload = open(API + "/frame?view=" + id);
                try {
                    upload.setRequestMethod("POST");
                    upload.setRequestProperty("Content-Type", lz4Frames ? LZ4_RGBA : "image/png");
                    upload.setRequestProperty("Cookie", cookie);
                    upload.setDoOutput(true);
                    upload.setFixedLengthStreamingMode(length);
                    try (var body = upload.getOutputStream()) { body.write(bytes, 0, length); }
                    int response = upload.getResponseCode();
                    if (response == 204) {
                        if (!everUploaded) main.post(this::menuReady);
                    } else if (response == 408 || response == 429 || response >= 500) {
                        return false;
                    } else if (response != 409) {
                        Log.w(TAG, "Game rejected a menu frame (HTTP " + response + ")");
                        fail(this, R.string.menu_failed);
                    }
                    return true;
                } finally {
                    upload.disconnect();
                }
            } catch (IOException ignored) {
                return false;
            }
        }

        private void menuReady() {
            if (connected != this || everUploaded) return;
            everUploaded = true;
            main.removeCallbacks(firstFrameTimeout);
            status = R.string.connected;
        }

        private JSONObject readJson(HttpURLConnection request) throws IOException, JSONException {
            try (var body = request.getInputStream()) {
                var output = new ByteArrayOutputStream();
                byte[] buffer = new byte[4096];
                int count;
                while ((count = body.read(buffer)) != -1) {
                    if (output.size() + count > 128 * 1024) throw new IOException("Companion response is too large");
                    output.write(buffer, 0, count);
                }
                return new JSONObject(new String(output.toByteArray(), StandardCharsets.UTF_8));
            }
        }

        private HttpURLConnection open(String path) throws IOException {
            HttpURLConnection request = (HttpURLConnection) new URL(origin + path).openConnection(Proxy.NO_PROXY);
            request.setInstanceFollowRedirects(false);
            request.setConnectTimeout(IO_TIMEOUT_MS);
            request.setReadTimeout(IO_TIMEOUT_MS);
            return request;
        }

        void close() {
            closed = true;
            main.removeCallbacks(firstFrameTimeout);
            requests.shutdownNow();
        }
    }
}
