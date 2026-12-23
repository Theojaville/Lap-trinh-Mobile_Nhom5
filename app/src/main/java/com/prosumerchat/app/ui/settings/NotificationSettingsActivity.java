package com.prosumerchat.app.ui.settings;

import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.util.Log;
import android.view.View;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.google.firebase.messaging.FirebaseMessaging;
import com.prosumerchat.app.call.CallNotificationHelper;
import com.prosumerchat.app.databinding.ActivityNotificationSettingsBinding;
import com.prosumerchat.app.security.SecurePreferencesManager;

/**
 * Màn hình Cài đặt thông báo:
 * - Bật/tắt thông báo đẩy (đồng bộ FCM auto-init & topic subscription + lưu preference local).
 * - Bật/tắt âm thanh và rung cho thông báo.
 */
public class NotificationSettingsActivity extends AppCompatActivity {

    private static final String TAG = "NotificationSettings";
    private static final String FCM_TOPIC_GENERAL = "prosumerchat_messages";

    private ActivityNotificationSettingsBinding binding;
    private SecurePreferencesManager securePrefs;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        binding = ActivityNotificationSettingsBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        ViewCompat.setOnApplyWindowInsetsListener(binding.rootNotificationSettings, (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom);
            return insets;
        });

        securePrefs = SecurePreferencesManager.getInstance(this);
        binding.toolbar.setNavigationOnClickListener(v -> finish());

        boolean enabled = securePrefs.isNotificationsEnabled();
        binding.switchNotificationsEnabled.setChecked(enabled);
        binding.switchNotificationSound.setChecked(securePrefs.isNotificationSoundEnabled());
        binding.switchNotificationVibration.setChecked(securePrefs.isNotificationVibrationEnabled());
        binding.switchCallNotificationsEnabled.setChecked(securePrefs.isCallNotificationsEnabled());
        updateSubControlsEnabled(enabled);

        binding.switchCallNotificationsEnabled.setOnCheckedChangeListener((btn, isChecked) -> {
            securePrefs.setCallNotificationsEnabled(isChecked);
            refreshBackgroundCallStatus();
        });
        binding.cardCallNotificationsEnabled.setOnClickListener(v ->
                binding.switchCallNotificationsEnabled.toggle()
        );
        binding.cardCallFullScreenPermission.setOnClickListener(v -> openFullScreenIntentSettings());

        binding.switchNotificationsEnabled.setOnCheckedChangeListener((btn, isChecked) -> {
            securePrefs.setNotificationsEnabled(isChecked);
            updateSubControlsEnabled(isChecked);
            applyFcmSubscription(isChecked);
        });
        binding.cardNotificationsEnabled.setOnClickListener(v -> binding.switchNotificationsEnabled.toggle());

        binding.switchNotificationSound.setOnCheckedChangeListener((btn, isChecked) ->
                securePrefs.setNotificationSoundEnabled(isChecked)
        );
        binding.cardNotificationSound.setOnClickListener(v -> {
            if (binding.switchNotificationSound.isEnabled()) {
                binding.switchNotificationSound.toggle();
            }
        });

        binding.switchNotificationVibration.setOnCheckedChangeListener((btn, isChecked) ->
                securePrefs.setNotificationVibrationEnabled(isChecked)
        );
        binding.cardNotificationVibration.setOnClickListener(v -> {
            if (binding.switchNotificationVibration.isEnabled()) {
                binding.switchNotificationVibration.toggle();
            }
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshFullScreenIntentCard();
        refreshBackgroundCallStatus();
    }

    private void refreshBackgroundCallStatus() {
        if (binding == null) {
            return;
        }
        String reason = null;
        if (!securePrefs.isCallNotificationsEnabled()) {
            reason = getString(com.prosumerchat.app.R.string.notif_call_bg_reason_disabled);
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                && androidx.core.content.ContextCompat.checkSelfPermission(
                this, android.Manifest.permission.POST_NOTIFICATIONS)
                != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            reason = getString(com.prosumerchat.app.R.string.notif_call_bg_reason_permission);
        } else if (!androidx.core.app.NotificationManagerCompat.from(this).areNotificationsEnabled()) {
            reason = getString(com.prosumerchat.app.R.string.notif_call_bg_reason_system);
        } else {
            String token = securePrefs.getFcmToken();
            if (token == null || token.trim().isEmpty() || securePrefs.isFcmTokenPendingSync()) {
                reason = getString(com.prosumerchat.app.R.string.notif_call_bg_reason_token);
            }
        }
        if (reason == null) {
            binding.tvCallBackgroundStatus.setText(com.prosumerchat.app.R.string.notif_call_bg_status_yes);
        } else {
            binding.tvCallBackgroundStatus.setText(
                    getString(com.prosumerchat.app.R.string.notif_call_bg_status_no_format, reason));
        }
    }

    private void refreshFullScreenIntentCard() {
        boolean needsPermission = Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE
                && !CallNotificationHelper.canUseFullScreenIntentCompat(this);
        binding.cardCallFullScreenPermission.setVisibility(needsPermission ? View.VISIBLE : View.GONE);
    }

    private void openFullScreenIntentSettings() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            Intent intent = new Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT);
            intent.setData(Uri.parse("package:" + getPackageName()));
            try {
                startActivity(intent);
            } catch (Exception ignored) {
            }
        }
    }

    private void updateSubControlsEnabled(boolean masterEnabled) {
        binding.switchNotificationSound.setEnabled(masterEnabled);
        binding.switchNotificationVibration.setEnabled(masterEnabled);
        binding.cardNotificationSound.setAlpha(masterEnabled ? 1.0f : 0.5f);
        binding.cardNotificationVibration.setAlpha(masterEnabled ? 1.0f : 0.5f);
    }

    private void applyFcmSubscription(boolean enabled) {
        try {
            FirebaseMessaging messaging = FirebaseMessaging.getInstance();
            messaging.setAutoInitEnabled(enabled);
            if (enabled) {
                messaging.subscribeToTopic(FCM_TOPIC_GENERAL);
            } else {
                messaging.unsubscribeFromTopic(FCM_TOPIC_GENERAL);
            }
        } catch (Exception e) {
            Log.w(TAG, "Unable to update FCM notification subscription", e);
        }
    }
}
