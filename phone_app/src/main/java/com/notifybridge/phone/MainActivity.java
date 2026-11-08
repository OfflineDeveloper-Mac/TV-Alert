package com.notifybridge.phone;

import android.app.AlertDialog;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.SwitchCompat;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.switchmaterial.SwitchMaterial;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class MainActivity extends AppCompatActivity {

    private SharedPreferences prefs;
    private TextView tvPermStatus;
    private Button btnGrantPerm;
    private View cardPermission;
    private EditText etPhoneName;
    private TextView tvPreviewPill;
    private TextView tvTopBadge;
    private TextView tvHeroStatusPill;
    private TextView tvActiveTvCount;
    private LinearLayout containerDiscoveredTvs;
    private LinearLayout containerConnectedTvs;
    private TextView tvNoDiscovered;
    private TextView tvNoConnected;

    private NsdHelper nsdHelper;
    private final Map<String, TvDevice> discoveredMap = new HashMap<>();

    private int dpToPx(int dp) {
        return Math.round(dp * getResources().getDisplayMetrics().density);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        prefs = getSharedPreferences("notifybridge_prefs", Context.MODE_PRIVATE);

        tvTopBadge = findViewById(R.id.tv_top_badge);
        tvHeroStatusPill = findViewById(R.id.tv_hero_status_pill);
        tvActiveTvCount = findViewById(R.id.tv_active_tv_count);
        tvPreviewPill = findViewById(R.id.tv_preview_pill);
        cardPermission = findViewById(R.id.card_permission);

        etPhoneName = findViewById(R.id.et_phone_name);
        String currentPhoneName = prefs.getString("phone_name", Build.MODEL);
        etPhoneName.setText(currentPhoneName);
        updatePreviewPill(currentPhoneName);

        etPhoneName.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                updatePreviewPill(s.toString());
            }
            @Override public void afterTextChanged(Editable s) {}
        });

        findViewById(R.id.btn_save_name).setOnClickListener(v -> {
            String name = etPhoneName.getText().toString().trim();
            if (!name.isEmpty()) {
                prefs.edit().putString("phone_name", name).apply();
                updatePreviewPill(name);
                TvSender.registerPhoneWithTvs(this);
                Toast.makeText(this, "Identity saved: " + name, Toast.LENGTH_SHORT).show();
            }
        });

        containerDiscoveredTvs = findViewById(R.id.container_discovered_tvs);
        containerConnectedTvs = findViewById(R.id.container_connected_tvs);
        tvNoDiscovered = findViewById(R.id.tv_no_discovered);
        tvNoConnected = findViewById(R.id.tv_no_connected);

        findViewById(R.id.btn_add_manual_tv).setOnClickListener(v -> showManualAddTvDialog());

        MaterialButton btnTestAll = findViewById(R.id.btn_test_all);
        btnTestAll.setOnClickListener(v -> {
            List<TvDevice> targets = TvManager.getEnabledTvs(this);
            if (targets.isEmpty()) {
                Toast.makeText(this, "No active TVs enabled. Add or enable a TV below.", Toast.LENGTH_SHORT).show();
                return;
            }
            btnTestAll.setEnabled(false);
            btnTestAll.setText("Sending Alert...");
            Toast.makeText(this, "Sending test alert to " + targets.size() + " TV(s)...", Toast.LENGTH_SHORT).show();
            TvSender.send(this, "notification", "TV Alerts", "Test Alert",
                    "Everything is connected and working beautifully! 🚀", 6, new TvSender.Callback() {
                        @Override
                        public void onSuccess() {
                            btnTestAll.setEnabled(true);
                            btnTestAll.setText("⚡ Send Test Alert to TV");
                            Toast.makeText(MainActivity.this, "✓ Displayed on TV!", Toast.LENGTH_SHORT).show();
                        }

                        @Override
                        public void onError(String error) {
                            btnTestAll.setEnabled(true);
                            btnTestAll.setText("⚡ Send Test Alert to TV");
                            Toast.makeText(MainActivity.this, error, Toast.LENGTH_LONG).show();
                        }
                    });
        });

        tvPermStatus = findViewById(R.id.tv_perm_status);
        btnGrantPerm = findViewById(R.id.btn_grant_perm);
        btnGrantPerm.setOnClickListener(v -> showNotificationAccessDisclosure());

        SwitchMaterial switchCalls = findViewById(R.id.switch_calls);
        SwitchMaterial switchMessages = findViewById(R.id.switch_messages);
        SwitchMaterial switchMask = findViewById(R.id.switch_mask_sensitive);

        switchCalls.setChecked(prefs.getBoolean("forward_calls", true));
        switchMessages.setChecked(prefs.getBoolean("forward_messages", true));
        switchMask.setChecked(prefs.getBoolean("mask_sensitive", true));

        switchCalls.setOnCheckedChangeListener((b, isChecked) -> prefs.edit().putBoolean("forward_calls", isChecked).apply());
        switchMessages.setOnCheckedChangeListener((b, isChecked) -> prefs.edit().putBoolean("forward_messages", isChecked).apply());
        switchMask.setOnCheckedChangeListener((b, isChecked) -> prefs.edit().putBoolean("mask_sensitive", isChecked).apply());

        handleIntent(getIntent());
        refreshConnectedTvs();
        startDiscovery();
    }

    private void updatePreviewPill(String name) {
        String clean = (name != null && !name.trim().isEmpty()) ? name.trim().toUpperCase() : Build.MODEL.toUpperCase();
        if (tvPreviewPill != null) {
            tvPreviewPill.setText("CALL • " + clean);
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleIntent(intent);
    }

    private void handleIntent(Intent intent) {
        if (intent == null) return;
        Uri data = intent.getData();
        if (data != null && "notifybridge".equalsIgnoreCase(data.getScheme()) && "pair".equalsIgnoreCase(data.getHost())) {
            String ip = data.getQueryParameter("ip");
            String portStr = data.getQueryParameter("port");
            String name = data.getQueryParameter("name");
            String token = data.getQueryParameter("token");
            String expStr = data.getQueryParameter("exp");

            if (ip != null && !ip.trim().isEmpty()) {
                int port = 8899;
                try {
                    if (portStr != null) port = Integer.parseInt(portStr);
                } catch (Exception ignored) {}

                if (name != null) {
                    try {
                        name = URLDecoder.decode(name, StandardCharsets.UTF_8.name());
                    } catch (Exception ignored) {}
                }
                if (name == null || name.isEmpty()) name = "Android TV";

                // Check client-side expiration timestamp if present
                if (expStr != null) {
                    try {
                        long exp = Long.parseLong(expStr);
                        if (System.currentTimeMillis() > exp) {
                            Toast.makeText(this, "⚠️ Pairing code expired! Please scan the active QR on the TV screen.", Toast.LENGTH_LONG).show();
                            return;
                        }
                    } catch (Exception ignored) {}
                }

                final String finalName = name;
                final String finalIp = ip;
                final int finalPort = port;

                if (token != null && !token.trim().isEmpty()) {
                    Toast.makeText(this, "🔐 Verifying pairing with " + finalName + "...", Toast.LENGTH_SHORT).show();
                    TvSender.pairWithTv(this, finalIp, finalPort, token, new TvSender.PairCallback() {
                        @Override
                        public void onSuccess(String roomName) {
                            String resolvedName = (roomName != null && !roomName.isEmpty()) ? roomName : finalName;
                            TvDevice newTv = new TvDevice(resolvedName, finalIp, finalPort);
                            TvManager.addOrUpdateTv(MainActivity.this, newTv);
                            Toast.makeText(MainActivity.this, "✓ Securely paired with " + resolvedName + "!", Toast.LENGTH_LONG).show();
                            refreshConnectedTvs();
                            refreshDiscoveredTvs();
                        }

                        @Override
                        public void onError(String message) {
                            new AlertDialog.Builder(MainActivity.this)
                                    .setTitle("Pairing Rejected")
                                    .setMessage(message)
                                    .setPositiveButton("OK", null)
                                    .show();
                        }
                    });
                } else {
                    TvDevice newTv = new TvDevice(finalName, finalIp, finalPort);
                    TvManager.addOrUpdateTv(this, newTv);
                    Toast.makeText(this, "✓ Paired with " + newTv.getName() + "!", Toast.LENGTH_LONG).show();
                    refreshConnectedTvs();
                    refreshDiscoveredTvs();
                }
            }
        }
    }

    private void startDiscovery() {
        if (nsdHelper != null) {
            nsdHelper.stopDiscovery();
        }
        nsdHelper = new NsdHelper(this, (name, ip, port) -> {
            String id = ip + ":" + port;
            if (!discoveredMap.containsKey(id)) {
                TvDevice tv = new TvDevice(name, ip, port);
                discoveredMap.put(id, tv);
                refreshDiscoveredTvs();
            }
        });
        nsdHelper.startDiscovery();
    }

    private void refreshDiscoveredTvs() {
        containerDiscoveredTvs.removeAllViews();
        List<TvDevice> connected = TvManager.getTvs(this);

        List<TvDevice> newTvs = new ArrayList<>();
        List<TvDevice> syncedTvs = new ArrayList<>();

        for (TvDevice d : discoveredMap.values()) {
            boolean alreadyConnected = false;
            for (TvDevice c : connected) {
                if (c.getIp().equalsIgnoreCase(d.getIp())) {
                    alreadyConnected = true;
                    break;
                }
            }
            if (alreadyConnected) {
                syncedTvs.add(d);
            } else {
                newTvs.add(d);
            }
        }

        if (newTvs.isEmpty() && syncedTvs.isEmpty()) {
            tvNoDiscovered.setText("Searching local Wi-Fi... Any TV running TV Alerts will appear here automatically.");
            tvNoDiscovered.setVisibility(View.VISIBLE);
        } else {
            tvNoDiscovered.setVisibility(View.GONE);

            // Unpaired TVs
            for (TvDevice dev : newTvs) {
                View itemView = buildDiscoveredTvView(dev, false);
                containerDiscoveredTvs.addView(itemView);
            }

            // Already Paired & Active on Wi-Fi
            for (TvDevice dev : syncedTvs) {
                View itemView = buildDiscoveredTvView(dev, true);
                containerDiscoveredTvs.addView(itemView);
            }
        }
    }

    private View buildDiscoveredTvView(TvDevice tv, boolean isSynced) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dpToPx(8), 0, dpToPx(8));

        // Squircle Icon Box
        FrameLayout iconBox = new FrameLayout(this);
        int boxSize = dpToPx(40);
        LinearLayout.LayoutParams boxParams = new LinearLayout.LayoutParams(boxSize, boxSize);
        boxParams.setMarginEnd(dpToPx(12));
        iconBox.setLayoutParams(boxParams);

        GradientDrawable iconBg = new GradientDrawable();
        iconBg.setCornerRadius(dpToPx(12));
        iconBg.setColor(Color.parseColor(isSynced ? "#EFF6FF" : "#ECFDF5"));
        iconBox.setBackground(iconBg);

        ImageView iv = new ImageView(this);
        iv.setImageResource(R.drawable.ic_tv);
        iv.setColorFilter(Color.parseColor(isSynced ? "#2563EB" : "#10B981"));
        int ivSize = dpToPx(20);
        FrameLayout.LayoutParams ivParams = new FrameLayout.LayoutParams(ivSize, ivSize, Gravity.CENTER);
        iconBox.addView(iv, ivParams);
        row.addView(iconBox);

        LinearLayout textCol = new LinearLayout(this);
        textCol.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams colParams = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        textCol.setLayoutParams(colParams);

        TextView tvName = new TextView(this);
        tvName.setText(tv.getName());
        tvName.setTextSize(14.5f);
        tvName.setTextColor(Color.parseColor("#0F172A"));
        tvName.setTypeface(null, android.graphics.Typeface.BOLD);
        textCol.addView(tvName);

        TextView tvSub = new TextView(this);
        tvSub.setText(isSynced ? "● Active on Wi-Fi (" + tv.getIp() + ")" : "● Discovered (" + tv.getIp() + ")");
        tvSub.setTextSize(12f);
        tvSub.setTextColor(Color.parseColor(isSynced ? "#10B981" : "#2563EB"));
        textCol.addView(tvSub);

        row.addView(textCol);

        if (!isSynced) {
            MaterialButton btnAdd = new MaterialButton(this);
            btnAdd.setText("+ Connect");
            btnAdd.setTextSize(12f);
            btnAdd.setCornerRadius(dpToPx(10));
            btnAdd.setElevation(0f);
            btnAdd.setBackgroundColor(Color.parseColor("#2563EB"));
            btnAdd.setTextColor(Color.WHITE);
            btnAdd.setOnClickListener(v -> {
                TvManager.addOrUpdateTv(this, tv);
                Toast.makeText(this, "Added " + tv.getName(), Toast.LENGTH_SHORT).show();
                refreshConnectedTvs();
                refreshDiscoveredTvs();
            });
            row.addView(btnAdd);
        } else {
            TextView tvSynced = new TextView(this);
            tvSynced.setText("✓ Connected");
            tvSynced.setTextColor(Color.parseColor("#10B981"));
            tvSynced.setTextSize(12.5f);
            tvSynced.setTypeface(null, android.graphics.Typeface.BOLD);
            row.addView(tvSynced);
        }

        return row;
    }

    private void refreshConnectedTvs() {
        containerConnectedTvs.removeAllViews();
        List<TvDevice> tvs = TvManager.getTvs(this);

        int enabledCount = 0;
        for (TvDevice t : tvs) {
            if (t.isEnabled()) enabledCount++;
        }

        if (tvActiveTvCount != null) {
            if (enabledCount == 0) {
                tvActiveTvCount.setText("No TVs Active");
            } else if (enabledCount == 1) {
                tvActiveTvCount.setText("1 TV Active");
            } else {
                tvActiveTvCount.setText(enabledCount + " TVs Active (Multi-Room)");
            }
        }

        if (tvs.isEmpty()) {
            tvNoConnected.setVisibility(View.VISIBLE);
        } else {
            tvNoConnected.setVisibility(View.GONE);
            for (TvDevice tv : tvs) {
                View itemView = buildConnectedTvView(tv);
                containerConnectedTvs.addView(itemView);
            }
        }
    }

    private View buildConnectedTvView(TvDevice tv) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dpToPx(14), dpToPx(14), dpToPx(14), dpToPx(14));

        GradientDrawable cardBg = new GradientDrawable();
        cardBg.setCornerRadius(dpToPx(16));
        cardBg.setColor(Color.parseColor("#F8FAFC"));
        cardBg.setStroke(dpToPx(1), Color.parseColor("#E2E8F0"));
        card.setBackground(cardBg);

        LinearLayout.LayoutParams cardParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        cardParams.setMargins(0, 0, 0, dpToPx(10));
        card.setLayoutParams(cardParams);

        // Top Row: Icon + Name + Switch
        LinearLayout topRow = new LinearLayout(this);
        topRow.setOrientation(LinearLayout.HORIZONTAL);
        topRow.setGravity(Gravity.CENTER_VERTICAL);

        // Squircle Icon Box
        FrameLayout iconBox = new FrameLayout(this);
        int boxSize = dpToPx(42);
        LinearLayout.LayoutParams boxParams = new LinearLayout.LayoutParams(boxSize, boxSize);
        boxParams.setMarginEnd(dpToPx(12));
        iconBox.setLayoutParams(boxParams);

        GradientDrawable iconBg = new GradientDrawable();
        iconBg.setCornerRadius(dpToPx(12));
        iconBg.setColor(Color.parseColor("#EFF6FF"));
        iconBox.setBackground(iconBg);

        ImageView iv = new ImageView(this);
        iv.setImageResource(R.drawable.ic_tv);
        iv.setColorFilter(Color.parseColor("#2563EB"));
        int ivSize = dpToPx(22);
        FrameLayout.LayoutParams ivParams = new FrameLayout.LayoutParams(ivSize, ivSize, Gravity.CENTER);
        iconBox.addView(iv, ivParams);
        topRow.addView(iconBox);

        LinearLayout textCol = new LinearLayout(this);
        textCol.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams tParams = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        textCol.setLayoutParams(tParams);

        TextView tvName = new TextView(this);
        tvName.setText(tv.getName());
        tvName.setTextSize(15f);
        tvName.setTextColor(Color.parseColor("#0F172A"));
        tvName.setTypeface(null, android.graphics.Typeface.BOLD);
        textCol.addView(tvName);

        TextView tvIp = new TextView(this);
        tvIp.setText("● " + tv.getIp() + ":" + tv.getPort());
        tvIp.setTextSize(12.5f);
        tvIp.setTextColor(tv.isEnabled() ? Color.parseColor("#10B981") : Color.parseColor("#94A3B8"));
        textCol.addView(tvIp);

        topRow.addView(textCol);

        SwitchMaterial toggle = new SwitchMaterial(this);
        toggle.setChecked(tv.isEnabled());
        toggle.setOnCheckedChangeListener((b, isChecked) -> {
            TvManager.setTvEnabled(this, tv.getId(), isChecked);
            tv.setEnabled(isChecked);
            tvIp.setTextColor(isChecked ? Color.parseColor("#10B981") : Color.parseColor("#94A3B8"));
            refreshConnectedTvs();
        });
        topRow.addView(toggle);

        card.addView(topRow);

        // Divider
        View divider = new View(this);
        divider.setBackgroundColor(Color.parseColor("#E2E8F0"));
        LinearLayout.LayoutParams dParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dpToPx(1));
        dParams.setMargins(0, dpToPx(10), 0, dpToPx(6));
        card.addView(divider, dParams);

        // Action Buttons Row
        LinearLayout actionsRow = new LinearLayout(this);
        actionsRow.setOrientation(LinearLayout.HORIZONTAL);
        actionsRow.setGravity(Gravity.END);

        MaterialButton btnTest = new MaterialButton(this, null, com.google.android.material.R.attr.borderlessButtonStyle);
        btnTest.setText("⚡ Test Alert");
        btnTest.setTextSize(12f);
        btnTest.setTextColor(Color.parseColor("#2563EB"));
        btnTest.setOnClickListener(v -> {
            btnTest.setEnabled(false);
            btnTest.setText("Sending...");
            Toast.makeText(this, "Sending test alert to " + tv.getName() + "...", Toast.LENGTH_SHORT).show();

            TvSender.sendTestToTv(this, tv, new TvSender.Callback() {
                @Override
                public void onSuccess() {
                    btnTest.setEnabled(true);
                    btnTest.setText("⚡ Test Alert");
                    Toast.makeText(MainActivity.this, "✓ Displayed on " + tv.getName() + "!", Toast.LENGTH_SHORT).show();
                }

                @Override
                public void onError(String message) {
                    btnTest.setEnabled(true);
                    btnTest.setText("⚡ Test Alert");
                    Toast.makeText(MainActivity.this, message, Toast.LENGTH_LONG).show();
                }
            });
        });
        actionsRow.addView(btnTest);

        MaterialButton btnDelete = new MaterialButton(this, null, com.google.android.material.R.attr.borderlessButtonStyle);
        btnDelete.setText("Remove");
        btnDelete.setTextSize(12f);
        btnDelete.setTextColor(Color.parseColor("#E11D48"));
        btnDelete.setOnClickListener(v -> {
            TvManager.removeTv(this, tv.getId());
            refreshConnectedTvs();
            refreshDiscoveredTvs();
        });
        actionsRow.addView(btnDelete);

        card.addView(actionsRow);

        return card;
    }

    private void showManualAddTvDialog() {
        AlertDialog.Builder builder = new AlertDialog.Builder(this);
        builder.setTitle("Add TV by IP Address");

        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(dpToPx(24), dpToPx(16), dpToPx(24), dpToPx(16));

        final EditText etName = new EditText(this);
        etName.setHint("TV Name (e.g. Master Bedroom TV)");
        etName.setBackground(getResources().getDrawable(R.drawable.bg_edit_text));
        LinearLayout.LayoutParams p1 = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dpToPx(44));
        layout.addView(etName, p1);

        final EditText etIp = new EditText(this);
        etIp.setHint("TV IP Address (e.g. 192.168.31.184)");
        etIp.setInputType(android.text.InputType.TYPE_CLASS_PHONE);
        etIp.setBackground(getResources().getDrawable(R.drawable.bg_edit_text));
        LinearLayout.LayoutParams p2 = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dpToPx(44));
        p2.setMargins(0, dpToPx(12), 0, 0);
        layout.addView(etIp, p2);

        final EditText etPin = new EditText(this);
        etPin.setHint("TV PIN (Optional - Shown on TV Screen)");
        etPin.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        etPin.setBackground(getResources().getDrawable(R.drawable.bg_edit_text));
        LinearLayout.LayoutParams p3 = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dpToPx(44));
        p3.setMargins(0, dpToPx(12), 0, 0);
        layout.addView(etPin, p3);

        builder.setView(layout);

        builder.setPositiveButton("Add TV", (dialog, which) -> {
            String ip = etIp.getText().toString().replaceAll("[^0-9.]", "").trim();
            String name = etName.getText().toString().trim();
            String pin = etPin.getText().toString().trim();

            if (!ip.isEmpty()) {
                final String finalName = name.isEmpty() ? "TV (" + ip + ")" : name;
                if (!pin.isEmpty()) {
                    Toast.makeText(this, "🔐 Verifying PIN with " + finalName + "...", Toast.LENGTH_SHORT).show();
                    TvSender.pairWithTv(this, ip, 8899, pin, new TvSender.PairCallback() {
                        @Override
                        public void onSuccess(String roomName) {
                            String resolved = (roomName != null && !roomName.isEmpty()) ? roomName : finalName;
                            TvDevice dev = new TvDevice(resolved, ip, 8899);
                            TvManager.addOrUpdateTv(MainActivity.this, dev);
                            Toast.makeText(MainActivity.this, "✓ Securely paired with " + resolved + "!", Toast.LENGTH_LONG).show();
                            refreshConnectedTvs();
                            refreshDiscoveredTvs();
                        }

                        @Override
                        public void onError(String message) {
                            new AlertDialog.Builder(MainActivity.this)
                                    .setTitle("Pairing Rejected")
                                    .setMessage(message)
                                    .setPositiveButton("OK", null)
                                    .show();
                        }
                    });
                } else {
                    TvDevice dev = new TvDevice(finalName, ip, 8899);
                    TvManager.addOrUpdateTv(this, dev);
                    Toast.makeText(this, "Added " + finalName, Toast.LENGTH_SHORT).show();
                    refreshConnectedTvs();
                    refreshDiscoveredTvs();
                }
            }
        });
        builder.setNegativeButton("Cancel", (dialog, which) -> dialog.cancel());
        builder.show();
    }

    @Override
    protected void onResume() {
        super.onResume();
        checkPermission();
        refreshConnectedTvs();
        TvSender.registerPhoneWithTvs(this);
    }

    @Override
    protected void onDestroy() {
        if (nsdHelper != null) {
            nsdHelper.stopDiscovery();
        }
        super.onDestroy();
    }

    /**
     * Play Store REQUIRED: Prominent Disclosure dialog for NotificationListenerService.
     * Must be shown before directing the user to grant notification access.
     * Per Google Play policy (Section 4.1 — Sensitive & Restricted Permissions):
     * Apps must clearly explain what data is accessed and why, before the permission screen.
     */
    private void showNotificationAccessDisclosure() {
        new AlertDialog.Builder(this)
                .setTitle("📱 Notification Access")
                .setMessage(
                        "TV Alerts needs permission to read your phone's notifications so they " +
                        "can be displayed on your TV screen.\n\n" +
                        "• What we read: notification title, text, and app icon\n" +
                        "• What we do: forward it over your local Wi-Fi to your TV\n" +
                        "• What we don't do: store, upload, or share any notification data\n\n" +
                        "All data stays on your home network. Nothing is sent to the internet.\n\n" +
                        "Tap \"Allow Access\" to open Android's notification settings."
                )
                .setPositiveButton("Allow Access", (dialog, which) -> {
                    Intent intent = new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS);
                    startActivity(intent);
                })
                .setNegativeButton("Not Now", null)
                .show();
    }

    private void checkPermission() {
        boolean hasPermission = false;
        String pkgName = getPackageName();
        String flat = Settings.Secure.getString(getContentResolver(), "enabled_notification_listeners");
        if (flat != null && !flat.isEmpty()) {
            String[] names = flat.split(":");
            for (String name : names) {
                ComponentName cn = ComponentName.unflattenFromString(name);
                if (cn != null && TextUtils.equals(pkgName, cn.getPackageName())) {
                    hasPermission = true;
                    break;
                }
            }
        }

        if (hasPermission) {
            tvTopBadge.setText("● Ready");
            tvTopBadge.setTextColor(Color.parseColor("#10B981"));
            tvHeroStatusPill.setText("🟢 BRIDGE ACTIVE");
            if (cardPermission != null) cardPermission.setVisibility(View.GONE);
        } else {
            tvTopBadge.setText("⚠️ Setup Needed");
            tvTopBadge.setTextColor(Color.parseColor("#E11D48"));
            tvHeroStatusPill.setText("⚠️ ACCESS REQUIRED");
            if (cardPermission != null) cardPermission.setVisibility(View.VISIBLE);
        }
    }
}
