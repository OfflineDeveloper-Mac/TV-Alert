package com.notifybridge.tv;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ObjectAnimator;
import android.animation.PropertyValuesHolder;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.provider.Settings;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.WindowManager;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;

public class OverlayManager {

    private static OverlayManager instance;
    private final Context context;
    private final WindowManager windowManager;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final PowerManager powerManager;

    private View currentOverlayView = null;
    private Runnable dismissRunnable = null;
    private boolean isCallActive = false;
    private MediaPlayer mediaPlayer = null;
    private ObjectAnimator pulseAnimator = null;

    private OverlayManager(Context context) {
        this.context = context.getApplicationContext();
        this.windowManager = (WindowManager) this.context.getSystemService(Context.WINDOW_SERVICE);
        this.powerManager = (PowerManager) this.context.getSystemService(Context.POWER_SERVICE);
    }

    public static synchronized OverlayManager getInstance(Context context) {
        if (instance == null) {
            instance = new OverlayManager(context);
        }
        return instance;
    }

    public boolean canDrawOverlays() {
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(context);
    }

    public boolean isTvOn() {
        return powerManager == null || powerManager.isInteractive();
    }

    private int dpToPx(float dp) {
        return Math.round(dp * context.getResources().getDisplayMetrics().density);
    }

    public void showNotification(final String appName, final String title, final String message,
                                 final boolean isCall, final int durationSeconds) {
        showNotification(appName, title, message, isCall, durationSeconds, null);
    }

    public void showNotification(final String appName, final String title, final String message,
                                 final boolean isCall, final int durationSeconds, final String deviceName) {
        if (!isTvOn() || !canDrawOverlays()) {
            return;
        }

        mainHandler.post(() -> {
            removeCurrentOverlay(false);

            LayoutInflater inflater = LayoutInflater.from(context);
            final View overlayView = inflater.inflate(R.layout.overlay_notification, null);

            FrameLayout iconWrapper = overlayView.findViewById(R.id.icon_wrapper);
            ImageView ivIcon = overlayView.findViewById(R.id.iv_icon);
            TextView tvAppPill = overlayView.findViewById(R.id.tv_app_pill);
            View viewDot = overlayView.findViewById(R.id.view_dot);
            TextView tvBadge = overlayView.findViewById(R.id.tv_badge);
            TextView tvTitle = overlayView.findViewById(R.id.tv_title);
            TextView tvMessage = overlayView.findViewById(R.id.tv_message);

            tvTitle.setText(title != null && !title.isEmpty() ? title : (isCall ? "Incoming Call" : ""));
            tvMessage.setText(message != null ? message : "");

            int accentColor = getAccentColorForApp(appName, isCall);
            applyThemeColors(iconWrapper, tvAppPill, ivIcon, viewDot, tvBadge, appName, isCall, accentColor, deviceName);

            if (isCall) {
                isCallActive = true;
                playRingtone();
                startPulseAnimation(iconWrapper, viewDot);
            } else {
                isCallActive = false;
                stopRingtone();
            }

            int layoutType = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                    ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                    : WindowManager.LayoutParams.TYPE_PHONE;

            // Constrain card width cleanly to 370dp so it never stretches across the TV screen
            int cardWidthPx = dpToPx(370);
            int marginPx = dpToPx(28);

            WindowManager.LayoutParams params = new WindowManager.LayoutParams(
                    cardWidthPx,
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    layoutType,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE |
                            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL |
                            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                    PixelFormat.TRANSLUCENT
            );

            params.gravity = Gravity.TOP | Gravity.END;
            params.x = marginPx;
            params.y = marginPx;

            try {
                windowManager.addView(overlayView, params);
                currentOverlayView = overlayView;

                // tvOS-style smooth snap-in animation from top-right
                overlayView.setTranslationX(dpToPx(120));
                overlayView.setAlpha(0f);
                overlayView.setScaleX(0.94f);
                overlayView.setScaleY(0.94f);

                overlayView.animate()
                        .translationX(0f)
                        .alpha(1f)
                        .scaleX(1f)
                        .scaleY(1f)
                        .setDuration(320)
                        .setInterpolator(new DecelerateInterpolator(1.8f))
                        .start();

                // If not an incoming call, auto dismiss after timeout
                if (!isCall) {
                    int sec = durationSeconds > 0 ? durationSeconds : 6;
                    dismissRunnable = () -> removeCurrentOverlay(true);
                    mainHandler.postDelayed(dismissRunnable, sec * 1000L);
                }
            } catch (Exception e) {
                e.printStackTrace();
            }
        });
    }

    private int getAccentColorForApp(String appName, boolean isCall) {
        if (isCall) return Color.parseColor("#10B981"); // Vibrant emerald for incoming calls
        if (appName == null) return Color.parseColor("#38BDF8");

        String lower = appName.toLowerCase();
        if (lower.contains("whatsapp")) return Color.parseColor("#25D366");
        if (lower.contains("telegram")) return Color.parseColor("#229ED9");
        if (lower.contains("instagram")) return Color.parseColor("#E1306C");
        if (lower.contains("message") || lower.contains("sms")) return Color.parseColor("#3B82F6");
        if (lower.contains("mail") || lower.contains("gmail")) return Color.parseColor("#EA4335");
        if (lower.contains("youtube")) return Color.parseColor("#FF0000");
        if (lower.contains("twitter") || lower.contains("x")) return Color.parseColor("#F8FAFC");
        if (lower.contains("slack")) return Color.parseColor("#ECB22E");
        if (lower.contains("discord")) return Color.parseColor("#5865F2");

        return Color.parseColor("#38BDF8"); // Default modern cyan
    }

    private void applyThemeColors(FrameLayout iconWrapper, TextView tvAppPill, ImageView ivIcon,
                                  View viewDot, TextView tvBadge, String appName, boolean isCall,
                                  int accentColor, String deviceName) {
        // App Pill Badge
        String pillText;
        if (isCall) {
            if (deviceName != null && !deviceName.trim().isEmpty()) {
                pillText = "CALL • " + deviceName.trim().toUpperCase();
            } else {
                pillText = "INCOMING CALL";
            }
        } else {
            String baseApp = appName != null ? appName.toUpperCase() : "ALERT";
            if (deviceName != null && !deviceName.trim().isEmpty()) {
                pillText = baseApp + " • " + deviceName.trim().toUpperCase();
            } else {
                pillText = baseApp;
            }
        }
        tvAppPill.setText(pillText);
        tvAppPill.setTextColor(accentColor);

        GradientDrawable pillBg = new GradientDrawable();
        pillBg.setCornerRadius(dpToPx(100));
        pillBg.setColor(Color.argb(45, Color.red(accentColor), Color.green(accentColor), Color.blue(accentColor)));
        tvAppPill.setBackground(pillBg);
        int hPad = dpToPx(8);
        int vPad = dpToPx(3);
        tvAppPill.setPadding(hPad, vPad, hPad, vPad);

        // Icon Container Squircle with subtle stroke
        GradientDrawable iconBg = new GradientDrawable();
        iconBg.setCornerRadius(dpToPx(14));
        iconBg.setColor(Color.argb(35, Color.red(accentColor), Color.green(accentColor), Color.blue(accentColor)));
        iconBg.setStroke(dpToPx(1.5f), Color.argb(85, Color.red(accentColor), Color.green(accentColor), Color.blue(accentColor)));
        iconWrapper.setBackground(iconBg);

        if (isCall) {
            ivIcon.setImageResource(R.drawable.ic_call);
            ivIcon.setColorFilter(accentColor);
            viewDot.setVisibility(View.VISIBLE);
            tvBadge.setText("Ringing...");
            tvBadge.setTextColor(accentColor);
        } else {
            ivIcon.setImageResource(R.drawable.ic_bell);
            ivIcon.setColorFilter(accentColor);
            viewDot.setVisibility(View.GONE);
            tvBadge.setText("Just now");
            tvBadge.setTextColor(Color.parseColor("#94A3B8"));
        }
    }

    private void startPulseAnimation(View iconWrapper, View viewDot) {
        stopPulseAnimation();
        pulseAnimator = ObjectAnimator.ofPropertyValuesHolder(
                iconWrapper,
                PropertyValuesHolder.ofFloat("scaleX", 1f, 1.10f),
                PropertyValuesHolder.ofFloat("scaleY", 1f, 1.10f)
        );
        pulseAnimator.setDuration(650);
        pulseAnimator.setRepeatCount(ValueAnimator.INFINITE);
        pulseAnimator.setRepeatMode(ValueAnimator.REVERSE);
        pulseAnimator.start();
    }

    private void stopPulseAnimation() {
        if (pulseAnimator != null) {
            pulseAnimator.cancel();
            pulseAnimator = null;
        }
    }

    public void dismissCall() {
        mainHandler.post(() -> {
            stopRingtone();
            stopPulseAnimation();
            if (isCallActive) {
                removeCurrentOverlay(true);
                isCallActive = false;
            }
        });
    }

    private void playRingtone() {
        stopRingtone();
        try {
            mediaPlayer = MediaPlayer.create(context, R.raw.phone_ring);
            if (mediaPlayer != null) {
                mediaPlayer.setAudioAttributes(new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build());
                mediaPlayer.setLooping(true);
                mediaPlayer.start();
            }
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    private void stopRingtone() {
        try {
            if (mediaPlayer != null) {
                if (mediaPlayer.isPlaying()) {
                    mediaPlayer.stop();
                }
                mediaPlayer.release();
                mediaPlayer = null;
            }
        } catch (Exception ignored) {}
    }

    private void removeCurrentOverlay(boolean animate) {
        stopRingtone();
        stopPulseAnimation();
        if (dismissRunnable != null) {
            mainHandler.removeCallbacks(dismissRunnable);
            dismissRunnable = null;
        }

        if (currentOverlayView != null) {
            final View viewToRemove = currentOverlayView;
            currentOverlayView = null;

            if (animate) {
                viewToRemove.animate()
                        .translationX(dpToPx(120))
                        .scaleX(0.92f)
                        .scaleY(0.92f)
                        .alpha(0f)
                        .setDuration(240)
                        .setListener(new AnimatorListenerAdapter() {
                            @Override
                            public void onAnimationEnd(Animator animation) {
                                try {
                                    windowManager.removeViewImmediate(viewToRemove);
                                } catch (Exception ignored) {}
                            }
                        })
                        .start();
            } else {
                try {
                    windowManager.removeViewImmediate(viewToRemove);
                } catch (Exception ignored) {}
            }
        }
    }
}
