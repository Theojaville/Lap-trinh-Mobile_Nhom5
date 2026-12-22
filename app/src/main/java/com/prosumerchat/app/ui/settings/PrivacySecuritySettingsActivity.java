package com.prosumerchat.app.ui.settings;

import android.os.Bundle;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.prosumerchat.app.R;
import com.prosumerchat.app.data.remote.firebase.PublicProfileModel;
import com.prosumerchat.app.data.repository.PublicProfileRepository;
import com.prosumerchat.app.databinding.ActivityPrivacySecuritySettingsBinding;
import com.prosumerchat.app.security.BiometricLockHelper;
import com.prosumerchat.app.security.BiometricTimeoutPolicy;
import com.prosumerchat.app.security.SecureModeStore;
import com.prosumerchat.app.security.SecurePreferencesManager;
import com.prosumerchat.app.security.SecureScreenHelper;

/**
 * Màn hình Riêng tư & Bảo mật:
 * - Chế độ bảo mật màn hình toàn cục (FLAG_SECURE via SecureModeStore).
 * - Khóa sinh trắc học (Biometric Lock + chọn thời gian tự động khoá — Thẻ 3).
 * - Xóa dữ liệu cục bộ khi đăng xuất (Clear Data on Logout preference).
 */
public class PrivacySecuritySettingsActivity extends AppCompatActivity {

    private static final int[] TIMEOUT_OPTIONS = new int[]{
            BiometricTimeoutPolicy.TIMEOUT_IMMEDIATE,
            BiometricTimeoutPolicy.TIMEOUT_1_MIN,
            BiometricTimeoutPolicy.TIMEOUT_5_MIN,
            BiometricTimeoutPolicy.TIMEOUT_15_MIN
    };

    private ActivityPrivacySecuritySettingsBinding binding;
    private SecureModeStore secureModeStore;
    private SecurePreferencesManager securePrefs;
    private boolean bindingSwitches = false;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        binding = ActivityPrivacySecuritySettingsBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        ViewCompat.setOnApplyWindowInsetsListener(binding.rootPrivacySecurity, (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom);
            return insets;
        });

        secureModeStore = SecureModeStore.getInstance(this);
        securePrefs = SecurePreferencesManager.getInstance(this);

        binding.toolbar.setNavigationOnClickListener(v -> finish());

        syncSwitchStates();

        binding.switchSecureMode.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (bindingSwitches) {
                return;
            }
            secureModeStore.setGlobalSecureMode(isChecked);
            SecureScreenHelper.applySecureMode(this, isChecked);
        });
        binding.cardSecureMode.setOnClickListener(v -> binding.switchSecureMode.toggle());

        binding.switchBiometricLock.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (bindingSwitches) {
                return;
            }
            if (!isChecked) {
                securePrefs.setBiometricEnabled(false);
                updateBiometricTimeoutRowState();
                return;
            }
            if (!BiometricLockHelper.canAuthenticate(this)) {
                revertBiometricSwitch(false);
                return;
            }
            BiometricLockHelper.authenticate(
                    this,
                    getString(R.string.biometric_confirm_enable_title),
                    getString(R.string.app_lock_prompt_subtitle),
                    new BiometricLockHelper.AuthCallback() {
                        @Override
                        public void onSucceeded() {
                            securePrefs.setBiometricEnabled(true);
                            updateBiometricTimeoutRowState();
                        }

                        @Override
                        public void onCancelledOrFailed() {
                            revertBiometricSwitch(false);
                        }
                    }
            );
        });
        binding.cardBiometricLock.setOnClickListener(v -> {
            if (binding.switchBiometricLock.isEnabled()) {
                binding.switchBiometricLock.toggle();
            }
        });
        binding.cardBiometricTimeout.setOnClickListener(v -> showTimeoutPickerDialog());

        binding.switchClearDataOnLogout.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (bindingSwitches) {
                return;
            }
            securePrefs.setClearDataOnLogout(isChecked);
        });
        binding.cardClearDataOnLogout.setOnClickListener(v -> binding.switchClearDataOnLogout.toggle());
        binding.cardChangePassword.setOnClickListener(v ->
                startActivity(new android.content.Intent(this, ChangePasswordActivity.class)));

        binding.cardLastSeenPrivacy.setOnClickListener(v -> showLastSeenPrivacyDialog());
        PublicProfileRepository.getInstance(this).observeCurrentUserLastSeenPrivacy().observe(this, level -> {
            if (binding != null && level != null) {
                binding.tvLastSeenPrivacyValue.setText(formatPrivacyLabel(level));
            }
        });
    }

    private String formatPrivacyLabel(String level) {
        if (PublicProfileModel.PRIVACY_FRIENDS.equals(level)) {
            return getString(R.string.privacy_option_friends);
        }
        if (PublicProfileModel.PRIVACY_NOBODY.equals(level)) {
            return getString(R.string.privacy_option_nobody);
        }
        return getString(R.string.privacy_option_everyone);
    }

    private void showLastSeenPrivacyDialog() {
        final String[] keys = new String[]{
                PublicProfileModel.PRIVACY_EVERYONE,
                PublicProfileModel.PRIVACY_FRIENDS,
                PublicProfileModel.PRIVACY_NOBODY
        };
        final String[] labels = new String[]{
                getString(R.string.privacy_option_everyone),
                getString(R.string.privacy_option_friends),
                getString(R.string.privacy_option_nobody) + " (" + getString(R.string.privacy_last_seen_nobody_note) + ")"
        };
        String current = PublicProfileRepository.getInstance(this).observeCurrentUserLastSeenPrivacy().getValue();
        int checked = 0;
        for (int i = 0; i < keys.length; i++) {
            if (keys[i].equals(current)) {
                checked = i;
                break;
            }
        }
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.privacy_last_seen_title)
                .setSingleChoiceItems(labels, checked, (dialog, which) -> {
                    String selected = keys[which];
                    com.google.firebase.auth.FirebaseUser user =
                            com.google.firebase.auth.FirebaseAuth.getInstance().getCurrentUser();
                    if (user != null) {
                        java.util.Map<String, Object> privacyUpdate = new java.util.HashMap<>();
                        privacyUpdate.put("privacy.lastSeen", selected);
                        privacyUpdate.put("privacy.lastSeenVisibility", selected);
                        com.google.firebase.firestore.FirebaseFirestore.getInstance()
                                .collection(com.prosumerchat.app.data.remote.firebase.FriendshipMapper.COLLECTION_USERS)
                                .document(user.getUid())
                                .update(privacyUpdate);
                    }
                    binding.tvLastSeenPrivacyValue.setText(formatPrivacyLabel(selected));
                    dialog.dismiss();
                })
                .setNegativeButton(R.string.common_cancel, null)
                .show();
    }

    @Override
    protected void onResume() {
        super.onResume();
        syncSwitchStates();
    }

    private void syncSwitchStates() {
        boolean isGlobalSecure = secureModeStore.isGlobalSecureMode();
        boolean canAuth = BiometricLockHelper.canAuthenticate(this);
        if (!canAuth && securePrefs.isBiometricEnabled()) {
            securePrefs.setBiometricEnabled(false);
        }

        bindingSwitches = true;
        binding.switchSecureMode.setChecked(isGlobalSecure);
        binding.switchBiometricLock.setEnabled(canAuth);
        binding.switchBiometricLock.setChecked(canAuth && securePrefs.isBiometricEnabled());
        binding.tvBiometricLockDesc.setText(
                canAuth ? R.string.settings_biometric_lock_desc : R.string.biometric_not_enrolled_subtitle
        );
        binding.switchClearDataOnLogout.setChecked(securePrefs.isClearDataOnLogout());
        bindingSwitches = false;

        updateBiometricTimeoutRowState();
        SecureScreenHelper.applySecureMode(this, isGlobalSecure);
    }

    private void revertBiometricSwitch(boolean checked) {
        bindingSwitches = true;
        binding.switchBiometricLock.setChecked(checked);
        bindingSwitches = false;
        updateBiometricTimeoutRowState();
    }

    private void updateBiometricTimeoutRowState() {
        boolean canAuth = BiometricLockHelper.canAuthenticate(this);
        binding.cardBiometricTimeout.setEnabled(canAuth);
        binding.cardBiometricTimeout.setAlpha(canAuth ? 1.0f : 0.5f);
        binding.tvBiometricTimeoutValue.setText(
                formatTimeoutLabel(securePrefs.getBiometricTimeoutSeconds())
        );
    }

    private String formatTimeoutLabel(int seconds) {
        int normalized = BiometricTimeoutPolicy.normalizeTimeoutSeconds(seconds);
        if (normalized == BiometricTimeoutPolicy.TIMEOUT_IMMEDIATE) {
            return getString(R.string.biometric_timeout_immediate);
        }
        if (normalized == BiometricTimeoutPolicy.TIMEOUT_5_MIN) {
            return getString(R.string.biometric_timeout_5m);
        }
        if (normalized == BiometricTimeoutPolicy.TIMEOUT_15_MIN) {
            return getString(R.string.biometric_timeout_15m);
        }
        return getString(R.string.biometric_timeout_1m);
    }

    private void showTimeoutPickerDialog() {
        if (!BiometricLockHelper.canAuthenticate(this)) {
            return;
        }
        String[] labels = new String[TIMEOUT_OPTIONS.length];
        int current = BiometricTimeoutPolicy.normalizeTimeoutSeconds(securePrefs.getBiometricTimeoutSeconds());
        int checkedIndex = 1;
        for (int i = 0; i < TIMEOUT_OPTIONS.length; i++) {
            labels[i] = formatTimeoutLabel(TIMEOUT_OPTIONS[i]);
            if (TIMEOUT_OPTIONS[i] == current) {
                checkedIndex = i;
            }
        }
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.biometric_timeout_title)
                .setSingleChoiceItems(labels, checkedIndex, (dialog, which) -> {
                    securePrefs.setBiometricTimeoutSeconds(TIMEOUT_OPTIONS[which]);
                    updateBiometricTimeoutRowState();
                    dialog.dismiss();
                })
                .setNegativeButton(R.string.common_cancel, null)
                .show();
    }
}
