package protect.card_locker;

import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.widget.Toast;

import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;

import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import protect.card_locker.databinding.FloatingIconSettingsActivityBinding;

public class FloatingIconSettingsActivity extends CatimaAppCompatActivity {
    private FloatingIconSettingsActivityBinding binding;
    private SharedPreferences prefs;
    private AppListAdapter appAdapter;
    private boolean pendingEnable;
    private boolean suppressSwitch;
    private boolean destroyed;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        binding = FloatingIconSettingsActivityBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());
        Utils.applyWindowInsets(binding.getRoot());
        setSupportActionBar(binding.toolbar);
        enableToolbarBackButton();
        setTitle(R.string.floating_icon_title);

        prefs = getSharedPreferences(FloatingBubbleService.PREFS_NAME, MODE_PRIVATE);
        binding.openOverlaySettingsButton.setOnClickListener(v -> requestOverlayPermission());
        binding.openUsageAccessSettingsButton.setOnClickListener(v -> requestUsageAccessPermission());
        binding.floatingIconSwitch.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (suppressSwitch) {
                return;
            }
            if (isChecked) {
                if (!Settings.canDrawOverlays(this)) {
                    pendingEnable = true;
                    setSwitchChecked(false);
                    requestOverlayPermission();
                    return;
                }
                if (!FloatingBubblePolicy.hasUsageAccess(this)) {
                    pendingEnable = true;
                    setSwitchChecked(false);
                    requestUsageAccessPermission();
                    return;
                }
                prefs.edit().putBoolean(FloatingBubbleService.KEY_ENABLED, true).apply();
                startBubbleService();
                updateState();
            } else {
                pendingEnable = false;
                prefs.edit().putBoolean(FloatingBubbleService.KEY_ENABLED, false).apply();
                stopService(new Intent(this, FloatingBubbleService.class));
                updateState();
            }
        });

        Set<String> selectedPackages = new HashSet<>(
                prefs.getStringSet(FloatingBubbleService.KEY_PACKAGES, Collections.emptySet()));
        appAdapter = new AppListAdapter(this, true, selectedPackages, new AppListAdapter.Listener() {
            @Override
            public void onAppClicked(LaunchableApps.Entry entry) {
            }

            @Override
            public void onAppCheckedChanged(LaunchableApps.Entry entry, boolean checked) {
                Set<String> packages = new HashSet<>(prefs.getStringSet(
                        FloatingBubbleService.KEY_PACKAGES, Collections.emptySet()));
                if (checked) {
                    packages.add(entry.packageName);
                } else {
                    packages.remove(entry.packageName);
                }
                prefs.edit().putStringSet(FloatingBubbleService.KEY_PACKAGES, packages).apply();
            }
        });
        binding.appSearchEdit.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                appAdapter.filter(s != null ? s.toString() : "");
                renderAppList();
            }
        });

        new Thread(() -> {
            List<LaunchableApps.Entry> entries = LaunchableApps.load(getApplicationContext());
            runOnUiThread(() -> {
                if (destroyed) {
                    return;
                }
                appAdapter.setEntries(entries);
                appAdapter.filter(binding.appSearchEdit.getText().toString());
                renderAppList();
            });
        }).start();
    }

    private void renderAppList() {
        binding.appList.removeAllViews();
        for (int i = 0; i < appAdapter.getCount(); i++) {
            View row = appAdapter.getView(i, null, binding.appList);
            binding.appList.addView(row);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        boolean canDraw = Settings.canDrawOverlays(this);
        boolean usageAccess = FloatingBubblePolicy.hasUsageAccess(this);
        if (pendingEnable && canDraw && usageAccess) {
            pendingEnable = false;
            prefs.edit().putBoolean(FloatingBubbleService.KEY_ENABLED, true).apply();
            startBubbleService();
        } else if ((!canDraw || !usageAccess)
                && prefs.getBoolean(FloatingBubbleService.KEY_ENABLED, false)) {
            prefs.edit().putBoolean(FloatingBubbleService.KEY_ENABLED, false).apply();
            stopService(new Intent(this, FloatingBubbleService.class));
        }
        updateState();
    }

    @Override
    protected void onDestroy() {
        destroyed = true;
        super.onDestroy();
    }

    private void updateState() {
        boolean canDraw = Settings.canDrawOverlays(this);
        boolean usageAccess = FloatingBubblePolicy.hasUsageAccess(this);
        binding.overlayPermissionStatusText.setText(canDraw
                ? R.string.floating_icon_permission_granted
                : R.string.floating_icon_permission_missing);
        binding.usageAccessStatusText.setText(usageAccess
                ? R.string.floating_icon_usage_granted
                : R.string.floating_icon_usage_missing);
        boolean enabled = canDraw && usageAccess
                && prefs.getBoolean(FloatingBubbleService.KEY_ENABLED, false);
        setSwitchChecked(enabled);
    }

    private void setSwitchChecked(boolean checked) {
        if (binding.floatingIconSwitch.isChecked() == checked) {
            return;
        }
        suppressSwitch = true;
        binding.floatingIconSwitch.setChecked(checked);
        suppressSwitch = false;
    }

    private void startBubbleService() {
        Intent intent = new Intent(this, FloatingBubbleService.class);
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                ContextCompat.startForegroundService(this, intent);
            } else {
                startService(intent);
            }
        } catch (RuntimeException e) {
            prefs.edit().putBoolean(FloatingBubbleService.KEY_ENABLED, false).apply();
            Toast.makeText(this, R.string.floating_icon_open_settings_failed,
                    Toast.LENGTH_LONG).show();
            updateState();
        }
    }

    private void requestOverlayPermission() {
        try {
            startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:" + getPackageName())));
        } catch (RuntimeException e) {
            openAppDetailsOrToast(R.string.floating_icon_open_settings_failed);
        }
    }

    private void requestUsageAccessPermission() {
        try {
            startActivity(new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS));
        } catch (RuntimeException e) {
            openAppDetailsOrToast(R.string.floating_icon_open_usage_settings_failed);
        }
    }

    private void openAppDetailsOrToast(int failureMessage) {
        try {
            startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:" + getPackageName())));
        } catch (RuntimeException second) {
            Toast.makeText(this, failureMessage, Toast.LENGTH_LONG).show();
        }
    }
}
