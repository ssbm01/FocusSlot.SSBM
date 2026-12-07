package com.ssbm.focusslot;

import android.accessibilityservice.AccessibilityService;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.util.Arrays;
import java.util.Calendar;
import java.util.HashSet;
import java.util.Set;

public class FocusMonitorService extends AccessibilityService {

    public static final String PREFS_NAME = "focus_slot_prefs";
    private final Handler handler = new Handler(Looper.getMainLooper());
    private WindowManager windowManager;
    private View overlayView;

    private String activeBlockedPkg = null;
    private long sessionStartTime = 0L;
    private int activeSlotIndex = -1;
    private Runnable limitCheckRunnable;

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        windowManager = (WindowManager) getSystemService(WINDOW_SERVICE);
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event == null || event.getEventType() != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            return;
        }
        CharSequence pkgChar = event.getPackageName();
        if (pkgChar == null) return;

        String pkg = pkgChar.toString();
        if (pkg.equals(getPackageName()) || pkg.equals("com.android.systemui")) {
            return;
        }

        SharedPreferences prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
        if (!prefs.getBoolean("master_enabled", true)) {
            stopSessionTracking(prefs);
            return;
        }

        Set<String> targets = getTargetApps(prefs);
        if (!targets.contains(pkg)) {
            stopSessionTracking(prefs);
            return;
        }

        int currentSlot = getActiveSlotIndex(prefs);
        if (currentSlot == -1) {
            triggerBlock(pkg, prefs);
            return;
        }

        long usedMs = getUsedMsForTodaySlot(prefs, currentSlot);
        long limitMs = getSlotLimitMinutes(prefs, currentSlot) * 60_000L;

        if (usedMs >= limitMs) {
            triggerBlock(pkg, prefs);
            return;
        }

        if (!pkg.equals(activeBlockedPkg) || activeSlotIndex != currentSlot) {
            stopSessionTracking(prefs);
            activeBlockedPkg = pkg;
            activeSlotIndex = currentSlot;
            sessionStartTime = System.currentTimeMillis();
            scheduleLimitCheck(pkg, currentSlot, limitMs - usedMs);
        }
    }

    private void scheduleLimitCheck(String pkg, int slotIndex, long remainingMs) {
        if (limitCheckRunnable != null) {
            handler.removeCallbacks(limitCheckRunnable);
        }
        limitCheckRunnable = () -> {
            SharedPreferences prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
            stopSessionTracking(prefs);
            triggerBlock(pkg, prefs);
        };
        handler.postDelayed(limitCheckRunnable, Math.max(1000L, remainingMs));
    }

    private void stopSessionTracking(SharedPreferences prefs) {
        if (limitCheckRunnable != null) {
            handler.removeCallbacks(limitCheckRunnable);
            limitCheckRunnable = null;
        }
        if (activeBlockedPkg != null && activeSlotIndex != -1 && sessionStartTime > 0L) {
            long elapsed = System.currentTimeMillis() - sessionStartTime;
            if (elapsed > 0) {
                addUsedMsForTodaySlot(prefs, activeSlotIndex, elapsed);
            }
        }
        activeBlockedPkg = null;
        activeSlotIndex = -1;
        sessionStartTime = 0L;
    }

    private void triggerBlock(String pkg, SharedPreferences prefs) {
        String mode = prefs.getString("block_mode", "fake_crash");
        if ("auto_close".equals(mode) || !Settings.canDrawOverlays(this)) {
            performGlobalAction(GLOBAL_ACTION_HOME);
            if ("fake_crash".equals(mode)) {
                Toast.makeText(this, getAppLabel(pkg) + " keeps stopping", Toast.LENGTH_SHORT).show();
            }
            return;
        }
        showFakeCrashDialog(getAppLabel(pkg));
    }

    private void showFakeCrashDialog(String appName) {
        if (overlayView != null || windowManager == null) return;

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER);
        root.setBackgroundColor(Color.parseColor("#88000000"));
        root.setPadding(64, 64, 64, 64);

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(56, 48, 56, 36);

        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.WHITE);
        bg.setCornerRadius(42f);
        card.setBackground(bg);

        TextView title = new TextView(this);
        title.setText(appName + " keeps stopping");
        title.setTextColor(Color.parseColor("#0F172A"));
        title.setTextSize(18f);
        title.setPadding(0, 0, 0, 28);

        Button btnClose = new Button(this);
        btnClose.setText("Close app");
        btnClose.setAllCaps(false);
        btnClose.setTextColor(Color.parseColor("#2563EB"));
        btnClose.setBackgroundColor(Color.TRANSPARENT);
        btnClose.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        btnClose.setOnClickListener(v -> {
            removeOverlay();
            performGlobalAction(GLOBAL_ACTION_HOME);
        });

        card.addView(title);
        card.addView(btnClose);
        root.addView(card);

        int type = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;

        WindowManager.LayoutParams params = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                type,
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
        );

        overlayView = root;
        try {
            windowManager.addView(overlayView, params);
        } catch (Exception e) {
            overlayView = null;
            performGlobalAction(GLOBAL_ACTION_HOME);
        }
    }

    private void removeOverlay() {
        if (overlayView != null && windowManager != null) {
            try {
                windowManager.removeView(overlayView);
            } catch (Exception ignored) {
            }
            overlayView = null;
        }
    }

    private Set<String> getTargetApps(SharedPreferences prefs) {
        Set<String> saved = prefs.getStringSet("target_apps", null);
        if (saved == null) {
            return new HashSet<>(Arrays.asList(
                    "com.instagram.android",
                    "com.dts.freefireth",
                    "com.dts.freefiremax"
            ));
        }
        return new HashSet<>(saved);
    }

    private int getActiveSlotIndex(SharedPreferences prefs) {
        Calendar cal = Calendar.getInstance();
        int nowMin = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE);

        int[][] defaults = {
                {7 * 60, 9 * 60},
                {13 * 60, 15 * 60},
                {20 * 60, 22 * 60}
        };

        for (int i = 0; i < 3; i++) {
            int start = prefs.getInt("slot_" + i + "_start", defaults[i][0]);
            int end = prefs.getInt("slot_" + i + "_end", defaults[i][1]);
            if (nowMin >= start && nowMin < end) {
                return i;
            }
        }
        return -1;
    }

    private int getSlotLimitMinutes(SharedPreferences prefs, int slotIndex) {
        int[] defaultLimits = {30, 30, 45};
        return prefs.getInt("slot_" + slotIndex + "_limit", defaultLimits[slotIndex]);
    }

    private String getTodayKey() {
        Calendar cal = Calendar.getInstance();
        return cal.get(Calendar.YEAR) + "_" + cal.get(Calendar.DAY_OF_YEAR);
    }

    private long getUsedMsForTodaySlot(SharedPreferences prefs, int slotIndex) {
        String key = "used_" + getTodayKey() + "_slot_" + slotIndex;
        return prefs.getLong(key, 0L);
    }

    private void addUsedMsForTodaySlot(SharedPreferences prefs, int slotIndex, long deltaMs) {
        String key = "used_" + getTodayKey() + "_slot_" + slotIndex;
        long current = prefs.getLong(key, 0L);
        prefs.edit().putLong(key, current + deltaMs).apply();
    }

    private String getAppLabel(String pkg) {
        try {
            PackageManager pm = getPackageManager();
            ApplicationInfo info = pm.getApplicationInfo(pkg, 0);
            return pm.getApplicationLabel(info).toString();
        } catch (Exception e) {
            return "App";
        }
    }

    @Override
    public void onInterrupt() {
        removeOverlay();
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        removeOverlay();
    }
          }
