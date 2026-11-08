package com.notifybridge.phone;

import android.app.Notification;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;
import android.telephony.PhoneStateListener;
import android.telephony.TelephonyCallback;
import android.telephony.TelephonyManager;
import android.util.Log;

import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.regex.Pattern;

public class BridgeNotificationListener extends NotificationListenerService {

    private static final String TAG = "BridgeNotifListener";
    private static final Pattern SENSITIVE_PATTERN = Pattern.compile("(?i)(otp|code|verification|password|pin|cvv|bank|debit|credit|account balance)");

    private TelephonyManager telephonyManager;
    private Object telephonyCallback;
    private PhoneStateListener phoneStateListener;
    private final Executor callExecutor = Executors.newSingleThreadExecutor();
    private PhoneCommandServer commandServer;

    @Override
    public void onCreate() {
        super.onCreate();
        initTelephonyListener();
        try {
            commandServer = new PhoneCommandServer(this);
            commandServer.start();
        } catch (Exception e) {
            Log.e(TAG, "Failed to start PhoneCommandServer: " + e.getMessage());
        }
    }

    private void initTelephonyListener() {
        try {
            telephonyManager = (TelephonyManager) getSystemService(Context.TELEPHONY_SERVICE);
            if (telephonyManager == null) return;

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                telephonyCallback = new CallCallback();
                telephonyManager.registerTelephonyCallback(callExecutor, (TelephonyCallback) telephonyCallback);
            } else {
                phoneStateListener = new PhoneStateListener() {
                    @Override
                    public void onCallStateChanged(int state, String phoneNumber) {
                        handleCallState(state);
                    }
                };
                telephonyManager.listen(phoneStateListener, PhoneStateListener.LISTEN_CALL_STATE);
            }
        } catch (Exception e) {
            Log.e(TAG, "Failed to register telephony listener: " + e.getMessage());
        }
    }

    private class CallCallback extends TelephonyCallback implements TelephonyCallback.CallStateListener {
        @Override
        public void onCallStateChanged(int state) {
            handleCallState(state);
        }
    }

    private void handleCallState(int state) {
        // CALL_STATE_IDLE = 0 (Hung up or declined)
        // CALL_STATE_RINGING = 1 (Phone ringing)
        // CALL_STATE_OFFHOOK = 2 (Call picked up / answered)
        if (state == TelephonyManager.CALL_STATE_OFFHOOK || state == TelephonyManager.CALL_STATE_IDLE) {
            Log.i(TAG, "Call answered or ended (state=" + state + "). Stopping TV ringer.");
            TvSender.send(this, "call_end", "Phone", "", "", 0, null);
        }
    }

    @Override
    public void onDestroy() {
        if (commandServer != null) {
            commandServer.stop();
            commandServer = null;
        }
        try {
            if (telephonyManager != null) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && telephonyCallback != null) {
                    telephonyManager.unregisterTelephonyCallback((TelephonyCallback) telephonyCallback);
                } else if (phoneStateListener != null) {
                    telephonyManager.listen(phoneStateListener, PhoneStateListener.LISTEN_NONE);
                }
            }
        } catch (Exception ignored) {}
        super.onDestroy();
    }

    @Override
    public void onNotificationPosted(StatusBarNotification sbn) {
        if (sbn == null) return;

        SharedPreferences prefs = getSharedPreferences("notifybridge_prefs", Context.MODE_PRIVATE);
        boolean forwardCalls = prefs.getBoolean("forward_calls", true);
        boolean forwardMessages = prefs.getBoolean("forward_messages", true);
        boolean maskSensitive = prefs.getBoolean("mask_sensitive", true);

        Notification notification = sbn.getNotification();
        if (notification == null) return;

        Bundle extras = notification.extras;
        if (extras == null) return;

        String category = notification.category;
        String packageName = sbn.getPackageName() != null ? sbn.getPackageName() : "";
        String pkgLower = packageName.toLowerCase();

        boolean isDialer = pkgLower.contains("dialer")
                || pkgLower.contains("telecom")
                || pkgLower.contains("incall")
                || pkgLower.contains("phone");
        boolean isCall = Notification.CATEGORY_CALL.equals(category) || isDialer;

        // Check if call was already answered
        if (isCall) {
            boolean hasAnswerAction = false;
            if (notification.actions != null) {
                for (Notification.Action action : notification.actions) {
                    if (action.title != null) {
                        String aTitle = action.title.toString().toLowerCase();
                        if (aTitle.contains("answer") || aTitle.contains("accept")) {
                            hasAnswerAction = true;
                            break;
                        }
                    }
                }
            }

            CharSequence titleChar = extras.getCharSequence(Notification.EXTRA_TITLE);
            String title = titleChar != null ? titleChar.toString().trim() : "";
            CharSequence textChar = extras.getCharSequence(Notification.EXTRA_TEXT);
            String message = textChar != null ? textChar.toString().trim() : "";
            String combined = (title + " " + message).toLowerCase();

            // If the call notification no longer has an "Answer" button (it only has "Hang up" or "Mute")
            // or if it says "Ongoing call" / "In call", the call has been answered!
            if ((notification.actions != null && notification.actions.length > 0 && !hasAnswerAction)
                    || combined.contains("ongoing") || combined.contains("in call") || combined.contains("call in progress")) {
                Log.i(TAG, "Call is ongoing/answered. Dismissing TV alert.");
                TvSender.send(this, "call_end", "Phone", "", "", 0, null);
                return;
            }
        }

        // =========================================================================
        // FILTER OUT MEDIA PLAYBACK & ONGOING STATUS (YouTube, Spotify, Players)
        // =========================================================================

        // 1. Any notification with an active MediaSession (YouTube, Spotify, Netflix player, Podcasts)
        if (extras.containsKey(Notification.EXTRA_MEDIA_SESSION)
                || Notification.CATEGORY_TRANSPORT.equals(category)) {
            return;
        }

        // 2. Ongoing, non-clearable, or foreground service notifications
        boolean isOngoing = sbn.isOngoing()
                || (notification.flags & Notification.FLAG_ONGOING_EVENT) != 0
                || (notification.flags & Notification.FLAG_NO_CLEAR) != 0
                || (notification.flags & Notification.FLAG_FOREGROUND_SERVICE) != 0;

        if (isOngoing && !isCall) {
            return;
        }

        // 3. System download progress / service status
        if (Notification.CATEGORY_PROGRESS.equals(category)
                || Notification.CATEGORY_SERVICE.equals(category)
                || Notification.CATEGORY_SYSTEM.equals(category)) {
            return;
        }

        // 4. Specifically check for media playback actions (Play / Pause / Next / Replay)
        if (notification.actions != null) {
            for (Notification.Action act : notification.actions) {
                if (act.title != null) {
                    String aTitle = act.title.toString().toLowerCase();
                    if (aTitle.contains("pause") || aTitle.contains("play")
                            || aTitle.contains("replay") || aTitle.contains("next track")
                            || aTitle.contains("previous track") || aTitle.contains("rewind")
                            || aTitle.contains("fast forward")) {
                        return; // Media controller, do not forward
                    }
                }
            }
        }

        // 5. Ignore YouTube background playback specifically
        if (pkgLower.contains("youtube") || pkgLower.contains("music.playback") || pkgLower.contains("spotify")) {
            if ((notification.flags & Notification.FLAG_LOCAL_ONLY) != 0 || isOngoing) {
                return;
            }
        }

        // Check user preferences
        if (isCall && !forwardCalls) return;
        if (!isCall && !forwardMessages) return;

        CharSequence titleChar = extras.getCharSequence(Notification.EXTRA_TITLE);
        String title = titleChar != null ? titleChar.toString().trim() : "";

        CharSequence textChar = extras.getCharSequence(Notification.EXTRA_TEXT);
        String message = textChar != null ? textChar.toString().trim() : "";

        if (message.isEmpty()) {
            CharSequence bigText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT);
            if (bigText != null) message = bigText.toString().trim();
        }
        if (title.isEmpty()) {
            CharSequence subText = extras.getCharSequence(Notification.EXTRA_SUB_TEXT);
            if (subText != null) title = subText.toString().trim();
        }

        if (isCall) {
            if (title.isEmpty()) title = "Incoming Call";
            if (message.isEmpty()) message = "Ringing...";
        } else if (title.isEmpty() && message.isEmpty()) {
            return;
        }

        // Get readable App Name
        String appName = isCall ? "Incoming Call" : packageName;
        try {
            PackageManager pm = getPackageManager();
            ApplicationInfo ai = pm.getApplicationInfo(packageName, 0);
            appName = pm.getApplicationLabel(ai).toString();
        } catch (Exception ignored) {}

        // Mask sensitive OTP / Bank alerts
        if (maskSensitive && SENSITIVE_PATTERN.matcher(title + " " + message).find()) {
            message = "•••• Sensitive Code / Alert Protected ••••";
        }

        String type = isCall ? "call" : "notification";
        TvSender.send(this, type, appName, title, message, isCall ? 0 : 6, null);
    }

    @Override
    public void onNotificationRemoved(StatusBarNotification sbn) {
        if (sbn == null) return;
        Notification notification = sbn.getNotification();
        if (notification == null) return;

        String category = notification.category;
        String packageName = sbn.getPackageName() != null ? sbn.getPackageName() : "";
        String pkgLower = packageName.toLowerCase();

        boolean isDialer = pkgLower.contains("dialer")
                || pkgLower.contains("telecom")
                || pkgLower.contains("incall")
                || pkgLower.contains("phone");
        boolean isCall = Notification.CATEGORY_CALL.equals(category) || isDialer;

        if (isCall) {
            TvSender.send(this, "call_end", "Phone", "", "", 0, null);
        }
    }
}
