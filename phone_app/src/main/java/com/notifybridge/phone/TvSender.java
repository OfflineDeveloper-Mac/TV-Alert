package com.notifybridge.phone;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

public class TvSender {

    private static final String TAG = "TvSender";
    private static final ExecutorService executor = Executors.newCachedThreadPool();

    public interface Callback {
        void onSuccess();
        void onError(String message);
    }

    public interface PairCallback {
        void onSuccess(String roomName);
        void onError(String message);
    }

    public static void pairWithTv(Context context, String ip, int port, String tokenOrPin, PairCallback callback) {
        executor.execute(() -> {
            String cleanIp = (ip != null) ? ip.replaceAll("[^0-9.]", "").trim() : "";
            if (cleanIp.isEmpty()) {
                if (callback != null) {
                    new Handler(Looper.getMainLooper()).post(() -> callback.onError("Invalid IP address"));
                }
                return;
            }

            try {
                JSONObject payload = new JSONObject();
                payload.put("token", tokenOrPin != null ? tokenOrPin.trim() : "");
                payload.put("phone_name", getPhoneDeviceName(context));
                payload.put("port", PhoneCommandServer.PORT);

                int targetPort = port > 0 ? port : 8899;
                URL url = new URL("http://" + cleanIp + ":" + targetPort + "/pair");
                HttpURLConnection conn = (HttpURLConnection) url.openConnection();
                conn.setRequestMethod("POST");
                conn.setRequestProperty("Content-Type", "application/json; charset=utf-8");
                conn.setConnectTimeout(5000);
                conn.setReadTimeout(5000);
                conn.setDoOutput(true);

                byte[] input = payload.toString().getBytes(StandardCharsets.UTF_8);
                try (OutputStream os = conn.getOutputStream()) {
                    os.write(input, 0, input.length);
                }

                int code = conn.getResponseCode();
                if (code == 200) {
                    BufferedReader reader = new BufferedReader(new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8));
                    StringBuilder sb = new StringBuilder();
                    String line;
                    while ((line = reader.readLine()) != null) {
                        sb.append(line);
                    }
                    JSONObject res = new JSONObject(sb.toString());
                    String roomName = res.optString("room_name", "Android TV");
                    if (callback != null) {
                        new Handler(Looper.getMainLooper()).post(() -> callback.onSuccess(roomName));
                    }
                } else {
                    String errorMsg = "Pairing code rejected or expired. Please scan the active QR code on your TV.";
                    try {
                        BufferedReader reader = new BufferedReader(new InputStreamReader(conn.getErrorStream(), StandardCharsets.UTF_8));
                        StringBuilder sb = new StringBuilder();
                        String line;
                        while ((line = reader.readLine()) != null) {
                            sb.append(line);
                        }
                        JSONObject res = new JSONObject(sb.toString());
                        if (res.has("error")) errorMsg = res.getString("error");
                    } catch (Exception ignored) {}

                    final String finalErr = errorMsg;
                    if (callback != null) {
                        new Handler(Looper.getMainLooper()).post(() -> callback.onError(finalErr));
                    }
                }
            } catch (Exception e) {
                if (callback != null) {
                    new Handler(Looper.getMainLooper()).post(() -> callback.onError("Connection failed: " + e.getMessage()));
                }
            }
        });
    }

    public static String getPhoneDeviceName(Context context) {
        SharedPreferences prefs = context.getSharedPreferences("notifybridge_prefs", Context.MODE_PRIVATE);
        String name = prefs.getString("phone_name", null);
        if (name != null && !name.trim().isEmpty()) {
            return name.trim();
        }
        return Build.MODEL;
    }

    public static void registerPhoneWithTvs(Context context) {
        List<TvDevice> targets = TvManager.getEnabledTvs(context);
        String phoneName = getPhoneDeviceName(context);
        for (TvDevice tv : targets) {
            executor.execute(() -> {
                try {
                    JSONObject payload = new JSONObject();
                    payload.put("device_name", phoneName);
                    payload.put("port", PhoneCommandServer.PORT);

                    String cleanIp = tv.getIp().replaceAll("[^0-9.]", "").trim();
                    URL url = new URL("http://" + cleanIp + ":" + tv.getPort() + "/register_phone");
                    HttpURLConnection conn = (HttpURLConnection) url.openConnection();
                    conn.setRequestMethod("POST");
                    conn.setRequestProperty("Content-Type", "application/json; charset=utf-8");
                    conn.setConnectTimeout(4000);
                    conn.setReadTimeout(4000);
                    conn.setDoOutput(true);

                    byte[] input = payload.toString().getBytes(StandardCharsets.UTF_8);
                    try (OutputStream os = conn.getOutputStream()) {
                        os.write(input, 0, input.length);
                    }
                    conn.getResponseCode();
                } catch (Exception ignored) {}
            });
        }
    }

    public static void send(Context context, String type, String app, String title, String message, int duration, Callback callback) {
        List<TvDevice> targets = TvManager.getEnabledTvs(context);
        if (targets.isEmpty()) {
            if (callback != null) {
                new Handler(Looper.getMainLooper()).post(() -> callback.onError("No active Android TVs selected."));
            }
            return;
        }

        String phoneName = getPhoneDeviceName(context);
        AtomicInteger pending = new AtomicInteger(targets.size());
        AtomicBoolean anySuccess = new AtomicBoolean(false);

        for (TvDevice tv : targets) {
            executor.execute(() -> {
                boolean success = sendWithRetry(tv.getIp(), tv.getPort(), type, app, title, message, duration, phoneName, 2);
                if (success) {
                    anySuccess.set(true);
                }

                if (pending.decrementAndGet() == 0 && callback != null) {
                    new Handler(Looper.getMainLooper()).post(() -> {
                        if (anySuccess.get()) {
                            callback.onSuccess();
                        } else {
                            callback.onError("Could not reach any configured TVs on Wi-Fi.");
                        }
                    });
                }
            });
        }
    }

    public static void sendTestToTv(Context context, TvDevice tv, Callback callback) {
        String phoneName = getPhoneDeviceName(context);
        executor.execute(() -> {
            boolean success = sendWithRetry(tv.getIp(), tv.getPort(), "notification", "TV Alerts",
                    "Test Alert", "Connected successfully! 🚀", 6, phoneName, 2);
            if (callback != null) {
                new Handler(Looper.getMainLooper()).post(() -> {
                    if (success) callback.onSuccess();
                    else callback.onError("Could not connect to " + tv.getName() + " (" + tv.getIp() + ")");
                });
            }
        });
    }

    private static boolean sendWithRetry(String ip, int port, String type, String app, String title,
                                         String message, int duration, String phoneName, int retries) {
        for (int i = 0; i < retries; i++) {
            boolean ok = sendToSingleTv(ip, port, type, app, title, message, duration, phoneName);
            if (ok) return true;
            try {
                Thread.sleep(250);
            } catch (InterruptedException ignored) {}
        }
        return false;
    }

    private static boolean sendToSingleTv(String ip, int port, String type, String app, String title,
                                          String message, int duration, String phoneName) {
        if (ip == null || ip.trim().isEmpty()) return false;
        String cleanIp = ip.replaceAll("[^0-9.]", "").trim();
        if (cleanIp.isEmpty()) return false;

        try {
            JSONObject payload = new JSONObject();
            payload.put("type", type);
            payload.put("app", app);
            payload.put("title", title);
            payload.put("message", message);
            payload.put("duration", duration);
            payload.put("device_name", phoneName);

            int targetPort = port > 0 ? port : 8899;
            URL url = new URL("http://" + cleanIp + ":" + targetPort + "/notify");
            HttpURLConnection conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod("POST");
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            conn.setConnectTimeout(6000);
            conn.setReadTimeout(6000);
            conn.setDoOutput(true);

            byte[] input = payload.toString().getBytes(StandardCharsets.UTF_8);
            try (OutputStream os = conn.getOutputStream()) {
                os.write(input, 0, input.length);
            }

            int code = conn.getResponseCode();
            return (code >= 200 && code < 300);
        } catch (Exception e) {
            Log.w(TAG, "Failed to send alert to " + cleanIp + ": " + e.getMessage());
            return false;
        }
    }
}
