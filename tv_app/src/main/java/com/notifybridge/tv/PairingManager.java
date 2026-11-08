package com.notifybridge.tv;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import java.security.SecureRandom;
import java.util.HashSet;
import java.util.Set;

public class PairingManager {

    public static final long TOKEN_VALIDITY_MS = 120_000; // 2 minutes (120 seconds)
    private static String currentToken = null;
    private static String currentPin = null;
    private static long tokenExpiresAt = 0;
    private static final SecureRandom RANDOM = new SecureRandom();

    public interface PairingListener {
        void onTokenRotated(String newToken, String pinCode, long expiresAt);
        void onPhonePaired(String phoneName, String phoneIp);
    }

    private static PairingListener listener;

    public static void setListener(PairingListener l) {
        listener = l;
    }

    public static synchronized TokenInfo generateNewToken() {
        int pinInt = 100000 + RANDOM.nextInt(900000);
        currentPin = String.valueOf(pinInt);

        byte[] nonceBytes = new byte[4];
        RANDOM.nextBytes(nonceBytes);
        StringBuilder sb = new StringBuilder();
        for (byte b : nonceBytes) {
            sb.append(String.format("%02x", b));
        }
        currentToken = currentPin + "-" + sb.toString();
        tokenExpiresAt = System.currentTimeMillis() + TOKEN_VALIDITY_MS;
        Log.i("PairingManager", "Active Dynamic PIN: " + currentPin + " (token: " + currentToken + ")");

        if (listener != null) {
            listener.onTokenRotated(currentToken, currentPin, tokenExpiresAt);
        }
        return new TokenInfo(currentToken, currentPin, tokenExpiresAt);
    }

    public static synchronized TokenInfo getCurrentToken() {
        if (currentToken == null || System.currentTimeMillis() >= tokenExpiresAt) {
            return generateNewToken();
        }
        return new TokenInfo(currentToken, currentPin, tokenExpiresAt);
    }

    public static synchronized boolean verifyAndConsumeToken(Context context, String tokenOrPin, String clientIp, String phoneName) {
        if (tokenOrPin == null || tokenOrPin.trim().isEmpty()) {
            return false;
        }
        long now = System.currentTimeMillis();
        if (currentToken == null || now > tokenExpiresAt) {
            return false;
        }

        String cleanInput = tokenOrPin.trim().replace("-", "").replace(" ", "").toLowerCase();
        String cleanCurrent = currentToken.replace("-", "").toLowerCase();
        String cleanPin = (currentPin != null) ? currentPin.trim() : "";

        boolean matches = cleanInput.equalsIgnoreCase(cleanCurrent) || cleanInput.equalsIgnoreCase(cleanPin);

        if (matches) {
            Log.i("PairingManager", "✓ Token matched! Pair verified & consumed for " + phoneName + " (" + clientIp + ")");
            savePairedDevice(context, clientIp, phoneName);
            // Single-use: immediately rotate code so it cannot be reused
            generateNewToken();
            if (listener != null) {
                listener.onPhonePaired(phoneName, clientIp);
            }
            return true;
        }
        return false;
    }

    private static void savePairedDevice(Context context, String clientIp, String phoneName) {
        if (context == null) return;
        SharedPreferences prefs = context.getSharedPreferences("notifybridge_tv_prefs", Context.MODE_PRIVATE);
        Set<String> paired = new HashSet<>(prefs.getStringSet("paired_ips", new HashSet<>()));
        if (clientIp != null && !clientIp.isEmpty()) {
            paired.add(clientIp);
        }
        prefs.edit()
                .putStringSet("paired_ips", paired)
                .putString("last_phone_ip", clientIp)
                .putString("last_phone_name", phoneName != null && !phoneName.isEmpty() ? phoneName : "Paired Phone")
                .apply();
    }

    public static boolean isDevicePaired(Context context, String clientIp) {
        if (context == null || clientIp == null) return false;
        SharedPreferences prefs = context.getSharedPreferences("notifybridge_tv_prefs", Context.MODE_PRIVATE);
        Set<String> paired = prefs.getStringSet("paired_ips", new HashSet<>());
        if (paired.contains(clientIp)) return true;
        String lastIp = prefs.getString("last_phone_ip", null);
        return clientIp.equalsIgnoreCase(lastIp);
    }

    public static class TokenInfo {
        public final String token;
        public final String pin;
        public final long expiresAt;

        public TokenInfo(String token, String pin, long expiresAt) {
            this.token = token;
            this.pin = pin;
            this.expiresAt = expiresAt;
        }

        public long getSecondsRemaining() {
            long remaining = (expiresAt - System.currentTimeMillis()) / 1000;
            return Math.max(0, remaining);
        }

        public String getFormattedPin() {
            if (pin != null && pin.length() == 6) {
                return pin.substring(0, 3) + " " + pin.substring(3);
            }
            return pin != null ? pin : "------";
        }
    }
}
