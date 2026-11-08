package com.notifybridge.tv;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.nsd.NsdManager;
import android.net.nsd.NsdServiceInfo;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.IBinder;
import android.os.PowerManager;
import android.provider.Settings;
import android.util.Log;

import androidx.core.app.NotificationCompat;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;

public class TvReceiverService extends Service {

    private static final String TAG = "TvReceiverService";
    public static final int PORT = 8899;
    public static final String SERVICE_TYPE = "_notifybridge._tcp.";
    private static final String CHANNEL_ID = "tv_receiver_channel";

    private ServerSocket serverSocket;
    private boolean isRunning = false;
    private Thread serverThread;

    private NsdManager nsdManager;
    private NsdManager.RegistrationListener nsdRegistrationListener;
    private String registeredServiceName;

    private PowerManager.WakeLock wakeLock;
    private WifiManager.WifiLock wifiLock;
    private WifiManager.MulticastLock multicastLock;

    @Override
    public void onCreate() {
        super.onCreate();
        createNotificationChannel();
        startForeground(101, buildForegroundNotification());
        acquireLocks();
        startServer();
        registerNsdService();
    }

    private void acquireLocks() {
        try {
            PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
            if (pm != null) {
                wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "TVAlerts:TvReceiverWakeLock");
                wakeLock.setReferenceCounted(false);
                wakeLock.acquire();
            }
        } catch (Exception e) {
            Log.e(TAG, "Failed to acquire WakeLock: " + e.getMessage());
        }

        try {
            WifiManager wm = (WifiManager) getApplicationContext().getSystemService(Context.WIFI_SERVICE);
            if (wm != null) {
                wifiLock = wm.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "TVAlerts:TvReceiverWifiLock");
                wifiLock.setReferenceCounted(false);
                wifiLock.acquire();

                multicastLock = wm.createMulticastLock("TVAlerts:TvMulticastLock");
                multicastLock.setReferenceCounted(false);
                multicastLock.acquire();
                Log.i(TAG, "Acquired High-Perf WifiLock and MulticastLock");
            }
        } catch (Exception e) {
            Log.e(TAG, "Failed to acquire WifiLock: " + e.getMessage());
        }
    }

    private void releaseLocks() {
        try {
            if (wakeLock != null && wakeLock.isHeld()) {
                wakeLock.release();
                wakeLock = null;
            }
        } catch (Exception ignored) {}

        try {
            if (wifiLock != null && wifiLock.isHeld()) {
                wifiLock.release();
                wifiLock = null;
            }
        } catch (Exception ignored) {}

        try {
            if (multicastLock != null && multicastLock.isHeld()) {
                multicastLock.release();
                multicastLock = null;
            }
        } catch (Exception ignored) {}
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(
                    CHANNEL_ID,
                    "TV Alerts Receiver Service",
                    NotificationManager.IMPORTANCE_LOW
            );
            channel.setDescription("Listens for incoming phone notifications over LAN");
            NotificationManager manager = getSystemService(NotificationManager.class);
            if (manager != null) {
                manager.createNotificationChannel(channel);
            }
        }
    }

    private Notification buildForegroundNotification() {
        return new NotificationCompat.Builder(this, CHANNEL_ID)
                .setContentTitle("TV Alerts is Active")
                .setContentText("Listening for phone alerts on port " + PORT)
                .setSmallIcon(R.drawable.ic_bell)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .build();
    }

    private String getRoomName() {
        SharedPreferences prefs = getSharedPreferences("notifybridge_tv_prefs", MODE_PRIVATE);
        String name = prefs.getString("room_name", null);
        if (name == null || name.trim().isEmpty()) {
            try {
                String dName = Settings.Global.getString(getContentResolver(), "device_name");
                if (dName != null && !dName.isEmpty()) {
                    return dName;
                }
            } catch (Exception ignored) {}
            return Build.MODEL + " (TV)";
        }
        return name.trim();
    }

    private void registerNsdService() {
        try {
            nsdManager = (NsdManager) getSystemService(Context.NSD_SERVICE);
            if (nsdManager == null) return;

            String roomName = getRoomName();

            NsdServiceInfo serviceInfo = new NsdServiceInfo();
            serviceInfo.setServiceName(roomName);
            serviceInfo.setServiceType(SERVICE_TYPE);
            serviceInfo.setPort(PORT);

            nsdRegistrationListener = new NsdManager.RegistrationListener() {
                @Override
                public void onServiceRegistered(NsdServiceInfo nsdServiceInfo) {
                    registeredServiceName = nsdServiceInfo.getServiceName();
                    Log.i(TAG, "NSD Service registered as: " + registeredServiceName);
                }

                @Override
                public void onRegistrationFailed(NsdServiceInfo serviceInfo, int errorCode) {
                    Log.e(TAG, "NSD Registration failed code: " + errorCode);
                }

                @Override
                public void onServiceUnregistered(NsdServiceInfo arg0) {
                    Log.i(TAG, "NSD Service unregistered");
                }

                @Override
                public void onUnregistrationFailed(NsdServiceInfo serviceInfo, int errorCode) {
                    Log.e(TAG, "NSD Unregistration failed code: " + errorCode);
                }
            };

            nsdManager.registerService(serviceInfo, NsdManager.PROTOCOL_DNS_SD, nsdRegistrationListener);
        } catch (Exception e) {
            Log.e(TAG, "Failed to register NSD: " + e.getMessage());
        }
    }

    private void unregisterNsdService() {
        try {
            if (nsdManager != null && nsdRegistrationListener != null) {
                nsdManager.unregisterService(nsdRegistrationListener);
                nsdRegistrationListener = null;
            }
        } catch (Exception ignored) {}
    }

    private void startServer() {
        isRunning = true;
        serverThread = new Thread(() -> {
            try {
                serverSocket = new ServerSocket(PORT);
                Log.i(TAG, "TV Alerts Server listening on port " + PORT);

                while (isRunning && !serverSocket.isClosed()) {
                    try {
                        Socket clientSocket = serverSocket.accept();
                        handleClient(clientSocket);
                    } catch (Exception e) {
                        if (!isRunning) break;
                        Log.e(TAG, "Client handling error: " + e.getMessage());
                    }
                }
            } catch (Exception e) {
                Log.e(TAG, "Server socket exception: " + e.getMessage());
            }
        });
        serverThread.start();
    }

    private void savePhoneRecord(String clientIp, String deviceName) {
        if (clientIp == null || clientIp.isEmpty()) return;
        SharedPreferences prefs = getSharedPreferences("notifybridge_tv_prefs", MODE_PRIVATE);
        prefs.edit()
                .putString("last_phone_ip", clientIp)
                .putString("last_phone_name", deviceName != null && !deviceName.isEmpty() ? deviceName : "Android Phone")
                .apply();
    }

    private void handleClient(Socket socket) {
        new Thread(() -> {
            try {
                String clientIp = socket.getInetAddress() != null ? socket.getInetAddress().getHostAddress() : "";
                BufferedReader reader = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
                OutputStream out = socket.getOutputStream();

                String line = reader.readLine();
                if (line == null) {
                    socket.close();
                    return;
                }

                String method = "";
                String path = "";
                String[] parts = line.split(" ");
                if (parts.length >= 2) {
                    method = parts[0];
                    path = parts[1];
                }

                int contentLength = 0;
                while ((line = reader.readLine()) != null && !line.isEmpty()) {
                    if (line.toLowerCase().startsWith("content-length:")) {
                        contentLength = Integer.parseInt(line.substring(15).trim());
                    }
                }

                String body = "";
                if (contentLength > 0) {
                    char[] bodyChars = new char[contentLength];
                    int totalRead = 0;
                    while (totalRead < contentLength) {
                        int read = reader.read(bodyChars, totalRead, contentLength - totalRead);
                        if (read == -1) break;
                        totalRead += read;
                    }
                    body = new String(bodyChars);
                }

                if ("POST".equalsIgnoreCase(method) && path.startsWith("/notify")) {
                    try {
                        JSONObject json = new JSONObject(body);
                        String type = json.optString("type", "notification");
                        String app = json.optString("app", "Phone");
                        String title = json.optString("title", "");
                        String message = json.optString("message", "");
                        int duration = json.optInt("duration", 6);
                        String deviceName = json.optString("device_name", "");

                        savePhoneRecord(clientIp, deviceName);

                        OverlayManager overlay = OverlayManager.getInstance(TvReceiverService.this);
                        if ("call_end".equalsIgnoreCase(type)) {
                            overlay.dismissCall();
                        } else {
                            boolean isCall = "call".equalsIgnoreCase(type);
                            overlay.showNotification(app, title, message, isCall, duration, deviceName);
                        }

                        sendResponse(out, 200, "{\"status\":\"ok\"}");
                    } catch (Exception e) {
                        sendResponse(out, 400, "{\"error\":\"Invalid JSON\"}");
                    }
                } else if ("POST".equalsIgnoreCase(method) && path.startsWith("/pair")) {
                    try {
                        JSONObject json = new JSONObject(body);
                        String token = json.optString("token", "");
                        String deviceName = json.optString("phone_name", "Android Phone");
                        boolean ok = PairingManager.verifyAndConsumeToken(TvReceiverService.this, token, clientIp, deviceName);
                        if (ok) {
                            OverlayManager.getInstance(TvReceiverService.this).showNotification(
                                    "TV Alerts", "Device Paired", "✓ Securely linked with " + deviceName, false, 4, deviceName
                            );
                            JSONObject res = new JSONObject();
                            res.put("status", "paired");
                            res.put("room_name", getRoomName());
                            sendResponse(out, 200, res.toString());
                        } else {
                            JSONObject res = new JSONObject();
                            res.put("status", "error");
                            res.put("error", "Pairing code expired or invalid. Please scan the current QR code on the TV.");
                            sendResponse(out, 403, res.toString());
                        }
                    } catch (Exception e) {
                        sendResponse(out, 400, "{\"error\":\"Invalid JSON\"}");
                    }
                } else if ("POST".equalsIgnoreCase(method) && path.startsWith("/register_phone")) {
                    try {
                        JSONObject json = new JSONObject(body);
                        String deviceName = json.optString("device_name", "Android Phone");
                        savePhoneRecord(clientIp, deviceName);
                        sendResponse(out, 200, "{\"status\":\"registered\"}");
                    } catch (Exception e) {
                        sendResponse(out, 400, "{\"error\":\"Invalid JSON\"}");
                    }
                } else if ("GET".equalsIgnoreCase(method) && (path.startsWith("/info") || path.startsWith("/ping"))) {
                    boolean awake = OverlayManager.getInstance(this).isTvOn();
                    SharedPreferences prefs = getSharedPreferences("notifybridge_tv_prefs", MODE_PRIVATE);
                    String lastPhone = prefs.getString("last_phone_name", "None");

                    JSONObject info = new JSONObject();
                    info.put("status", "online");
                    info.put("name", getRoomName());
                    info.put("model", Build.MODEL);
                    info.put("port", PORT);
                    info.put("awake", awake);
                    info.put("last_phone", lastPhone);
                    info.put("version", "2.1");
                    sendResponse(out, 200, info.toString());
                } else {
                    sendResponse(out, 404, "{\"error\":\"Not Found\"}");
                }

                out.flush();
                socket.close();
            } catch (Exception e) {
                Log.e(TAG, "Socket handler error: " + e.getMessage());
            }
        }).start();
    }

    private void sendResponse(OutputStream out, int statusCode, String jsonBody) throws Exception {
        byte[] bytes = jsonBody.getBytes(StandardCharsets.UTF_8);
        String header = "HTTP/1.1 " + statusCode + " OK\r\n" +
                "Content-Type: application/json; charset=utf-8\r\n" +
                "Content-Length: " + bytes.length + "\r\n" +
                "Connection: close\r\n\r\n";
        out.write(header.getBytes(StandardCharsets.UTF_8));
        out.write(bytes);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && "reload_nsd".equals(intent.getAction())) {
            unregisterNsdService();
            registerNsdService();
        }
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        releaseLocks();
        unregisterNsdService();
        isRunning = false;
        try {
            if (serverSocket != null) serverSocket.close();
        } catch (Exception ignored) {}
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
