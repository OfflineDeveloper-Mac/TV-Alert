package com.notifybridge.tv;

import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.CountDownTimer;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;

import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends AppCompatActivity {

    private TextView tvRoomName;
    private TextView tvIp;
    private TextView tvPhoneStatus;
    private Button btnFindPhone;
    private ImageView ivQr;
    private TextView tvPinCode;
    private TextView tvQrCountdown;
    private Button btnRefreshQr;
    private CountDownTimer qrTimer;
    private String currentIp;
    private String currentRoomName;

    private boolean isPhoneRinging = false;
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        // Start Foreground Service
        Intent serviceIntent = new Intent(this, TvReceiverService.class);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(serviceIntent);
        } else {
            startService(serviceIntent);
        }

        tvRoomName = findViewById(R.id.tv_room_name);
        tvIp = findViewById(R.id.tv_ip);
        tvPhoneStatus = findViewById(R.id.tv_phone_status);
        btnFindPhone = findViewById(R.id.btn_find_phone);
        ivQr = findViewById(R.id.iv_qr);
        tvPinCode = findViewById(R.id.tv_pin_code);
        tvQrCountdown = findViewById(R.id.tv_qr_countdown);
        btnRefreshQr = findViewById(R.id.btn_refresh_qr);

        currentIp = getIpAddress();
        if (currentIp == null) currentIp = "192.168.31.184";
        tvIp.setText("Local Address: " + currentIp + ":" + TvReceiverService.PORT);

        loadRoomName();
        updatePhoneStatus();

        PairingManager.setListener(new PairingManager.PairingListener() {
            @Override
            public void onTokenRotated(String newToken, String pinCode, long expiresAt) {
                mainHandler.post(() -> updateQrDisplay(new PairingManager.TokenInfo(newToken, pinCode, expiresAt)));
            }

            @Override
            public void onPhonePaired(String phoneName, String phoneIp) {
                mainHandler.post(() -> {
                    updatePhoneStatus();
                    Toast.makeText(MainActivity.this, "✓ Securely linked with " + phoneName, Toast.LENGTH_LONG).show();
                    rotateDynamicQr();
                });
            }
        });

        rotateDynamicQr();

        if (btnRefreshQr != null) {
            btnRefreshQr.setOnClickListener(v -> rotateDynamicQr());
        }

        btnFindPhone.setOnClickListener(v -> toggleFindMyPhone());

        Button btnTest = findViewById(R.id.btn_test);
        btnTest.setOnClickListener(v -> {
            if (!OverlayManager.getInstance(this).canDrawOverlays()) {
                requestOverlayPermission();
            } else {
                OverlayManager.getInstance(this).showNotification(
                        "WhatsApp",
                        "Sarah Jenkins",
                        "Auto-discovery & Find My Phone active 🚀",
                        false,
                        6,
                        "Demo Phone"
                );
            }
        });

        Button btnRename = findViewById(R.id.btn_rename);
        btnRename.setOnClickListener(v -> showRenameDialog());

        if (!OverlayManager.getInstance(this).canDrawOverlays()) {
            requestOverlayPermission();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        updatePhoneStatus();
    }

    private void updatePhoneStatus() {
        SharedPreferences prefs = getSharedPreferences("notifybridge_tv_prefs", MODE_PRIVATE);
        String lastPhoneName = prefs.getString("last_phone_name", null);
        String lastPhoneIp = prefs.getString("last_phone_ip", null);

        if (lastPhoneName != null && lastPhoneIp != null) {
            tvPhoneStatus.setText("Linked Phone: " + lastPhoneName + " (" + lastPhoneIp + ")");
            btnFindPhone.setEnabled(true);
        } else {
            tvPhoneStatus.setText("Open TV Alerts on your phone once to link Find My Phone.");
        }
    }

    private void toggleFindMyPhone() {
        SharedPreferences prefs = getSharedPreferences("notifybridge_tv_prefs", MODE_PRIVATE);
        String phoneIp = prefs.getString("last_phone_ip", null);
        String phoneName = prefs.getString("last_phone_name", "Phone");

        if (phoneIp == null || phoneIp.isEmpty()) {
            Toast.makeText(this, "No phone linked yet. Open the app on your phone once.", Toast.LENGTH_LONG).show();
            return;
        }

        if (!isPhoneRinging) {
            // Trigger Phone to Ring at max volume
            isPhoneRinging = true;
            btnFindPhone.setText("⏹️ Stop Ringing (" + phoneName + ")");
            btnFindPhone.setBackgroundColor(Color.parseColor("#E11D48"));
            tvPhoneStatus.setText("🔔 Ringing " + phoneName + " at max alarm volume...");

            executor.execute(() -> sendPhoneCommand(phoneIp, phoneName, "/ring"));
        } else {
            // Stop Ringing
            isPhoneRinging = false;
            btnFindPhone.setText("🔔 Ring My Phone");
            btnFindPhone.setBackgroundColor(Color.parseColor("#2563EB"));
            tvPhoneStatus.setText("Ringing stopped on " + phoneName + ".");

            executor.execute(() -> sendPhoneCommand(phoneIp, phoneName, "/stop"));
        }
    }

    private void sendPhoneCommand(String phoneIp, String phoneName, String endpoint) {
        try {
            URL url = new URL("http://" + phoneIp + ":8898" + endpoint);
            HttpURLConnection conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod("POST");
            conn.setConnectTimeout(4000);
            conn.setReadTimeout(4000);
            conn.setDoOutput(true);
            conn.getOutputStream().write("{}".getBytes(StandardCharsets.UTF_8));
            int code = conn.getResponseCode();
            if (code == 200) {
                mainHandler.post(() -> {
                    if ("/ring".equals(endpoint)) {
                        Toast.makeText(MainActivity.this, "🔔 Ringing " + phoneName + " now!", Toast.LENGTH_SHORT).show();
                    } else {
                        Toast.makeText(MainActivity.this, "✓ Ringing stopped", Toast.LENGTH_SHORT).show();
                    }
                });
            } else {
                mainHandler.post(() -> {
                    isPhoneRinging = false;
                    btnFindPhone.setText("🔔 Ring My Phone");
                    btnFindPhone.setBackgroundColor(Color.parseColor("#2563EB"));
                    tvPhoneStatus.setText("Linked Phone: " + phoneName + " (" + phoneIp + ")");
                    Toast.makeText(MainActivity.this, "Phone returned status " + code, Toast.LENGTH_SHORT).show();
                });
            }
        } catch (Exception e) {
            mainHandler.post(() -> {
                isPhoneRinging = false;
                btnFindPhone.setText("🔔 Ring My Phone");
                btnFindPhone.setBackgroundColor(Color.parseColor("#2563EB"));
                tvPhoneStatus.setText("Linked Phone: " + phoneName + " (" + phoneIp + ")");
                Toast.makeText(MainActivity.this, "Connection error: " + e.getMessage(), Toast.LENGTH_SHORT).show();
            });
        }
    }

    private void loadRoomName() {
        SharedPreferences prefs = getSharedPreferences("notifybridge_tv_prefs", MODE_PRIVATE);
        currentRoomName = prefs.getString("room_name", null);
        if (currentRoomName == null || currentRoomName.trim().isEmpty()) {
            try {
                String dName = Settings.Global.getString(getContentResolver(), "device_name");
                if (dName != null && !dName.isEmpty()) {
                    currentRoomName = dName;
                }
            } catch (Exception ignored) {}
            if (currentRoomName == null) currentRoomName = "Living Room TV";
        }
        tvRoomName.setText(currentRoomName);
    }

    private void showRenameDialog() {
        AlertDialog.Builder builder = new AlertDialog.Builder(this);
        builder.setTitle("Rename TV");
        builder.setMessage("Enter the room name for this TV (e.g. Living Room TV, Master Bedroom TV):");

        final EditText input = new EditText(this);
        input.setText(currentRoomName);
        input.setSelection(currentRoomName.length());
        builder.setView(input);

        builder.setPositiveButton("Save", (dialog, which) -> {
            String newName = input.getText().toString().trim();
            if (!newName.isEmpty()) {
                currentRoomName = newName;
                SharedPreferences prefs = getSharedPreferences("notifybridge_tv_prefs", MODE_PRIVATE);
                prefs.edit().putString("room_name", currentRoomName).apply();
                tvRoomName.setText(currentRoomName);
                rotateDynamicQr();

                Intent reloadIntent = new Intent(this, TvReceiverService.class);
                reloadIntent.setAction("reload_nsd");
                startService(reloadIntent);

                Toast.makeText(this, "TV renamed to: " + currentRoomName, Toast.LENGTH_SHORT).show();
            }
        });
        builder.setNegativeButton("Cancel", (dialog, which) -> dialog.cancel());
        builder.show();
    }

    private void rotateDynamicQr() {
        PairingManager.TokenInfo info = PairingManager.generateNewToken();
        updateQrDisplay(info);
    }

    private void updateQrDisplay(PairingManager.TokenInfo info) {
        if (info == null) return;
        if (tvPinCode != null) {
            tvPinCode.setText("PIN: " + info.getFormattedPin());
        }

        try {
            String encodedName = URLEncoder.encode(currentRoomName != null ? currentRoomName : "Android TV", StandardCharsets.UTF_8.name());
            String qrPayload = "notifybridge://pair?ip=" + currentIp +
                    "&port=" + TvReceiverService.PORT +
                    "&name=" + encodedName +
                    "&token=" + info.token +
                    "&pin=" + info.pin +
                    "&exp=" + info.expiresAt;

            QRCodeWriter writer = new QRCodeWriter();
            Map<EncodeHintType, Object> hints = new EnumMap<>(EncodeHintType.class);
            hints.put(EncodeHintType.MARGIN, 1);
            hints.put(EncodeHintType.CHARACTER_SET, "UTF-8");

            int size = 260;
            BitMatrix bitMatrix = writer.encode(qrPayload, BarcodeFormat.QR_CODE, size, size, hints);
            int width = bitMatrix.getWidth();
            int height = bitMatrix.getHeight();
            Bitmap bmp = Bitmap.createBitmap(width, height, Bitmap.Config.RGB_565);

            for (int x = 0; x < width; x++) {
                for (int y = 0; y < height; y++) {
                    bmp.setPixel(x, y, bitMatrix.get(x, y) ? Color.BLACK : Color.WHITE);
                }
            }

            if (ivQr != null) {
                ivQr.setImageBitmap(bmp);
            }
        } catch (Exception e) {
            e.printStackTrace();
        }

        if (qrTimer != null) {
            qrTimer.cancel();
        }

        long millisUntilExpire = Math.max(1000, info.expiresAt - System.currentTimeMillis());
        qrTimer = new CountDownTimer(millisUntilExpire, 1000) {
            @Override
            public void onTick(long millis) {
                long totalSec = millis / 1000;
                long m = totalSec / 60;
                long s = totalSec % 60;
                if (tvQrCountdown != null) {
                    tvQrCountdown.setText(String.format("⏱️ Dynamic • Expires in %d:%02d", m, s));
                }
            }

            @Override
            public void onFinish() {
                rotateDynamicQr();
            }
        }.start();
    }

    @Override
    protected void onDestroy() {
        if (qrTimer != null) {
            qrTimer.cancel();
            qrTimer = null;
        }
        PairingManager.setListener(null);
        super.onDestroy();
    }

    private void requestOverlayPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            Toast.makeText(this, "Please grant 'Display over other apps' permission", Toast.LENGTH_LONG).show();
            Intent intent = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:" + getPackageName()));
            startActivity(intent);
        }
    }

    private String getIpAddress() {
        try {
            List<NetworkInterface> interfaces = Collections.list(NetworkInterface.getNetworkInterfaces());
            for (NetworkInterface intf : interfaces) {
                List<InetAddress> addrs = Collections.list(intf.getInetAddresses());
                for (InetAddress addr : addrs) {
                    if (!addr.isLoopbackAddress()) {
                        String sAddr = addr.getHostAddress();
                        if (sAddr != null && sAddr.indexOf(':') < 0) {
                            return sAddr;
                        }
                    }
                }
            }
        } catch (Exception ignored) {}
        return null;
    }
}
