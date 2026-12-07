package com.ssbm.focusslot;

import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.text.InputType;
import android.text.TextUtils;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;

import com.google.android.material.switchmaterial.SwitchMaterial;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

public class MainActivity extends AppCompatActivity {

    private SharedPreferences prefs;
    private SwitchMaterial switchMaster;
    private TextView tvServiceStatus, tvSelectedApps;
    private TextView tvSlotMorning, tvSlotAfternoon, tvSlotNight;
    private RadioGroup rgBlockMode;
    private RadioButton rbFakeCrash, rbAutoClose;

    private Set<String> selectedPackages = new HashSet<>();

    private final int[][] defaultSlots = {
            {7 * 60, 9 * 60, 30},
            {13 * 60, 15 * 60, 30},
            {20 * 60, 22 * 60, 45}
    };

    private final String[] slotNames = {"সকাল", "দুপুর", "রাত"};

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        prefs = getSharedPreferences(FocusMonitorService.PREFS_NAME, MODE_PRIVATE);

        switchMaster = findViewById(R.id.switchMaster);
        tvServiceStatus = findViewById(R.id.tvServiceStatus);
        tvSelectedApps = findViewById(R.id.tvSelectedApps);
        tvSlotMorning = findViewById(R.id.tvSlotMorning);
        tvSlotAfternoon = findViewById(R.id.tvSlotAfternoon);
        tvSlotNight = findViewById(R.id.tvSlotNight);
        rgBlockMode = findViewById(R.id.rgBlockMode);
        rbFakeCrash = findViewById(R.id.rbFakeCrash);
        rbAutoClose = findViewById(R.id.rbAutoClose);

        Button btnEnableAccessibility = findViewById(R.id.btnEnableAccessibility);
        Button btnEnableOverlay = findViewById(R.id.btnEnableOverlay);
        Button btnSelectApps = findViewById(R.id.btnSelectApps);
        Button btnEditMorning = findViewById(R.id.btnEditMorning);
        Button btnEditAfternoon = findViewById(R.id.btnEditAfternoon);
        Button btnEditNight = findViewById(R.id.btnEditNight);
        Button btnSaveRoutine = findViewById(R.id.btnSaveRoutine);

        loadSavedSettings();

        btnEnableAccessibility.setOnClickListener(v ->
                startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));

        btnEnableOverlay.setOnClickListener(v -> {
            Intent intent = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:" + getPackageName()));
            startActivity(intent);
        });

        btnSelectApps.setOnClickListener(v -> showAppPickerDialog());
        btnEditMorning.setOnClickListener(v -> showEditSlotDialog(0));
        btnEditAfternoon.setOnClickListener(v -> showEditSlotDialog(1));
        btnEditNight.setOnClickListener(v -> showEditSlotDialog(2));

        btnSaveRoutine.setOnClickListener(v -> {
            saveSettings();
            Toast.makeText(this, "রুটিন সেভ হয়েছে!", Toast.LENGTH_SHORT).show();
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        updateServiceStatus();
    }

    private void loadSavedSettings() {
        switchMaster.setChecked(prefs.getBoolean("master_enabled", true));

        Set<String> saved = prefs.getStringSet("target_apps", null);
        if (saved == null) {
            selectedPackages = new HashSet<>(Arrays.asList(
                    "com.instagram.android",
                    "com.dts.freefireth",
                    "com.dts.freefiremax"
            ));
        } else {
            selectedPackages = new HashSet<>(saved);
        }

        String mode = prefs.getString("block_mode", "fake_crash");
        if ("auto_close".equals(mode)) {
            rbAutoClose.setChecked(true);
        } else {
            rbFakeCrash.setChecked(true);
        }

        updateSelectedAppsText();
        updateSlotTexts();
    }

    private void saveSettings() {
        String mode = rgBlockMode.getCheckedRadioButtonId() == R.id.rbAutoClose
                ? "auto_close" : "fake_crash";

        prefs.edit()
                .putBoolean("master_enabled", switchMaster.isChecked())
                .putStringSet("target_apps", new HashSet<>(selectedPackages))
                .putString("block_mode", mode)
                .apply();
    }

    private void updateServiceStatus() {
        boolean accEnabled = isAccessibilityEnabled();
        boolean overlayEnabled = Settings.canDrawOverlays(this);

        if (accEnabled && overlayEnabled) {
            tvServiceStatus.setText("সার্ভিস স্ট্যাটাস: চালু আছে (সব ঠিক আছে)");
            tvServiceStatus.setTextColor(ContextCompat.getColor(this, R.color.success_green));
        } else if (accEnabled) {
            tvServiceStatus.setText("সার্ভিস চালু, তবে Fake Crash-এর জন্য Overlay অন করুন");
            tvServiceStatus.setTextColor(ContextCompat.getColor(this, R.color.accent_blue));
        } else {
            tvServiceStatus.setText("সার্ভিস স্ট্যাটাস: বন্ধ আছে (Accessibility অন করুন)");
            tvServiceStatus.setTextColor(ContextCompat.getColor(this, R.color.danger_red));
        }
    }

    private boolean isAccessibilityEnabled() {
        String service = getPackageName() + "/" + FocusMonitorService.class.getCanonicalName();
        String enabledServices = Settings.Secure.getString(
                getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        if (TextUtils.isEmpty(enabledServices)) return false;
        return enabledServices.contains(service) ||
                enabledServices.contains(getPackageName() + "/.FocusMonitorService");
    }

    private void updateSelectedAppsText() {
        if (selectedPackages.isEmpty()) {
            tvSelectedApps.setText("কোনো অ্যাপ সিলেক্ট করা নেই");
            return;
        }
        PackageManager pm = getPackageManager();
        List<String> names = new ArrayList<>();
        for (String pkg : selectedPackages) {
            try {
                ApplicationInfo info = pm.getApplicationInfo(pkg, 0);
                names.add(pm.getApplicationLabel(info).toString());
            } catch (Exception e) {
                if (pkg.equals("com.instagram.android")) names.add("Instagram");
                else if (pkg.equals("com.dts.freefireth")) names.add("Free Fire");
                else if (pkg.equals("com.dts.freefiremax")) names.add("Free Fire MAX");
                else names.add(pkg);
            }
        }
        Collections.sort(names);
        tvSelectedApps.setText(TextUtils.join(", ", names));
    }

    private void showAppPickerDialog() {
        PackageManager pm = getPackageManager();
        List<ApplicationInfo> installed = pm.getInstalledApplications(PackageManager.GET_META_DATA);

        List<String> appNames = new ArrayList<>();
        List<String> appPkgs = new ArrayList<>();

        List<ApplicationInfo> userApps = new ArrayList<>();
        for (ApplicationInfo info : installed) {
            if (pm.getLaunchIntentForPackage(info.packageName) != null
                    && !info.packageName.equals(getPackageName())) {
                userApps.add(info);
            }
        }

        Collections.sort(userApps, (a, b) ->
                pm.getApplicationLabel(a).toString()
                        .compareToIgnoreCase(pm.getApplicationLabel(b).toString()));

        boolean[] checked = new boolean[userApps.size()];
        for (int i = 0; i < userApps.size(); i++) {
            ApplicationInfo info = userApps.get(i);
            appNames.add(pm.getApplicationLabel(info).toString());
            appPkgs.add(info.packageName);
            checked[i] = selectedPackages.contains(info.packageName);
        }

        new AlertDialog.Builder(this)
                .setTitle("টার্গেট অ্যাপ সিলেক্ট করুন")
                .setMultiChoiceItems(appNames.toArray(new String[0]), checked, (dialog, which, isChecked) -> {
                    String pkg = appPkgs.get(which);
                    if (isChecked) {
                        selectedPackages.add(pkg);
                    } else {
                        selectedPackages.remove(pkg);
                    }
                })
                .setPositiveButton("ঠিক আছে", (dialog, which) -> {
                    updateSelectedAppsText();
                    saveSettings();
                })
                .setNegativeButton("বাতিল", null)
                .show();
    }

    private void showEditSlotDialog(int slotIndex) {
        int start = prefs.getInt("slot_" + slotIndex + "_start", defaultSlots[slotIndex][0]);
        int end = prefs.getInt("slot_" + slotIndex + "_end", defaultSlots[slotIndex][1]);
        int limit = prefs.getInt("slot_" + slotIndex + "_limit", defaultSlots[slotIndex][2]);

        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(56, 32, 56, 16);

        EditText etStart = new EditText(this);
        etStart.setHint("শুরু (যেমন 07:00)");
        etStart.setText(formatMinutes(start));

        EditText etEnd = new EditText(this);
        etEnd.setHint("শেষ (যেমন 09:00)");
        etEnd.setText(formatMinutes(end));

        EditText etLimit = new EditText(this);
        etLimit.setHint("সর্বোচ্চ মিনিট (যেমন 30)");
        etLimit.setInputType(InputType.TYPE_CLASS_NUMBER);
        etLimit.setText(String.valueOf(limit));

        layout.addView(etStart);
        layout.addView(etEnd);
        layout.addView(etLimit);

        new AlertDialog.Builder(this)
                .setTitle(slotNames[slotIndex] + " স্লট এডিট করুন")
                .setView(layout)
                .setPositiveButton("সেভ", (dialog, which) -> {
                    int newStart = parseTimeToMinutes(etStart.getText().toString().trim(), start);
                    int newEnd = parseTimeToMinutes(etEnd.getText().toString().trim(), end);
                    int newLimit = limit;
                    try {
                        newLimit = Math.max(1, Integer.parseInt(etLimit.getText().toString().trim()));
                    } catch (Exception ignored) {
                    }

                    prefs.edit()
                            .putInt("slot_" + slotIndex + "_start", newStart)
                            .putInt("slot_" + slotIndex + "_end", newEnd)
                            .putInt("slot_" + slotIndex + "_limit", newLimit)
                            .apply();

                    updateSlotTexts();
                })
                .setNegativeButton("বাতিল", null)
                .show();
    }

    private void updateSlotTexts() {
        TextView[] views = {tvSlotMorning, tvSlotAfternoon, tvSlotNight};
        for (int i = 0; i < 3; i++) {
            int start = prefs.getInt("slot_" + i + "_start", defaultSlots[i][0]);
            int end = prefs.getInt("slot_" + i + "_end", defaultSlots[i][1]);
            int limit = prefs.getInt("slot_" + i + "_limit", defaultSlots[i][2]);
            views[i].setText(slotNames[i] + ": " + formatMinutes(start) + " - "
                    + formatMinutes(end) + " (" + limit + " মিনিট)");
        }
    }

    private String formatMinutes(int totalMin) {
        int h = (totalMin / 60) % 24;
        int m = totalMin % 60;
        return String.format(Locale.US, "%02d:%02d", h, m);
    }

    private int parseTimeToMinutes(String text, int fallback) {
        try {
            String[] parts = text.split(":");
            int h = Integer.parseInt(parts[0].trim());
            int m = parts.length > 1 ? Integer.parseInt(parts[1].trim()) : 0;
            if (h >= 0 && h <= 23 && m >= 0 && m <= 59) {
                return h * 60 + m;
            }
        } catch (Exception ignored) {
        }
        return fallback;
    }
              }
