package com.notifybridge.phone;

import android.content.Context;
import android.content.Intent;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Build;
import android.os.PowerManager;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.util.Log;

public class PhoneRinger {

    private static final String TAG = "PhoneRinger";
    private static MediaPlayer mediaPlayer;
    private static Vibrator vibrator;
    private static int previousAlarmVolume = -1;
    private static boolean isRinging = false;
    private static PowerManager.WakeLock wakeLock;

    public static synchronized void startRinging(Context context) {
        if (isRinging) return;
        isRinging = true;

        Context appCtx = context.getApplicationContext();

        // 1. Acquire WakeLock to turn on the screen
        try {
            PowerManager pm = (PowerManager) appCtx.getSystemService(Context.POWER_SERVICE);
            if (pm != null) {
                wakeLock = pm.newWakeLock(
                        PowerManager.SCREEN_BRIGHT_WAKE_LOCK | PowerManager.ACQUIRE_CAUSES_WAKEUP,
                        "TVAlerts:FindMyPhoneWakeLock"
                );
                wakeLock.acquire(60 * 1000L); // Max 60 seconds
            }
        } catch (Exception e) {
            Log.e(TAG, "WakeLock error: " + e.getMessage());
        }

        // 2. Set STREAM_ALARM to maximum volume (Alarms bypass Silent / DND mode)
        AudioManager am = (AudioManager) appCtx.getSystemService(Context.AUDIO_SERVICE);
        if (am != null) {
            try {
                previousAlarmVolume = am.getStreamVolume(AudioManager.STREAM_ALARM);
                int maxVol = am.getStreamMaxVolume(AudioManager.STREAM_ALARM);
                am.setStreamVolume(AudioManager.STREAM_ALARM, maxVol, 0);
            } catch (Exception e) {
                Log.e(TAG, "Failed to set volume: " + e.getMessage());
            }
        }

        // 3. Play loud alarm sound
        try {
            Uri alertUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM);
            if (alertUri == null) {
                alertUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE);
            }

            mediaPlayer = new MediaPlayer();
            mediaPlayer.setDataSource(appCtx, alertUri);
            mediaPlayer.setAudioAttributes(new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build());
            mediaPlayer.setLooping(true);
            mediaPlayer.prepare();
            mediaPlayer.start();
        } catch (Exception e) {
            Log.e(TAG, "MediaPlayer start error: " + e.getMessage());
        }

        // 4. Vibrate in a strong pulsing pattern
        try {
            vibrator = (Vibrator) appCtx.getSystemService(Context.VIBRATOR_SERVICE);
            if (vibrator != null && vibrator.hasVibrator()) {
                long[] pattern = {0, 600, 300, 600, 300, 800};
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    vibrator.vibrate(VibrationEffect.createWaveform(pattern, 0));
                } else {
                    vibrator.vibrate(pattern, 0);
                }
            }
        } catch (Exception e) {
            Log.e(TAG, "Vibration error: " + e.getMessage());
        }

        // 5. Launch Fullscreen FindPhoneActivity
        try {
            Intent intent = new Intent(appCtx, FindPhoneActivity.class);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK |
                    Intent.FLAG_ACTIVITY_CLEAR_TOP |
                    Intent.FLAG_ACTIVITY_SINGLE_TOP);
            appCtx.startActivity(intent);
        } catch (Exception e) {
            Log.e(TAG, "Failed to launch FindPhoneActivity: " + e.getMessage());
        }
    }

    public static synchronized void stopRinging(Context context) {
        if (!isRinging) return;
        isRinging = false;

        Context appCtx = context.getApplicationContext();

        // Stop sound
        try {
            if (mediaPlayer != null) {
                if (mediaPlayer.isPlaying()) mediaPlayer.stop();
                mediaPlayer.release();
                mediaPlayer = null;
            }
        } catch (Exception ignored) {}

        // Stop vibration
        try {
            if (vibrator != null) {
                vibrator.cancel();
                vibrator = null;
            }
        } catch (Exception ignored) {}

        // Restore previous alarm volume
        if (previousAlarmVolume >= 0) {
            try {
                AudioManager am = (AudioManager) appCtx.getSystemService(Context.AUDIO_SERVICE);
                if (am != null) {
                    am.setStreamVolume(AudioManager.STREAM_ALARM, previousAlarmVolume, 0);
                }
            } catch (Exception ignored) {}
            previousAlarmVolume = -1;
        }

        // Release WakeLock
        try {
            if (wakeLock != null && wakeLock.isHeld()) {
                wakeLock.release();
                wakeLock = null;
            }
        } catch (Exception ignored) {}
    }

    public static synchronized boolean isRinging() {
        return isRinging;
    }
}
