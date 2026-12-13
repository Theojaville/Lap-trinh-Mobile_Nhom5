package com.prosumerchat.app.ui.settings;

import android.os.Bundle;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.prosumerchat.app.databinding.ActivityPrivacySecuritySettingsBinding;
import com.prosumerchat.app.security.SecureModeStore;
import com.prosumerchat.app.security.SecurePreferencesManager;
import com.prosumerchat.app.security.SecureScreenHelper;

/**
 * Màn hình Riêng tư & Bảo mật:
 * - Chế độ bảo mật màn hình toàn cục (FLAG_SECURE via SecureModeStore).
 * - Khóa sinh trắc học (Biometric Lock preference).
 * - Xóa dữ liệu cục bộ khi đăng xuất (Clear Data on Logout preference).
 */
public class PrivacySecuritySettingsActivity extends AppCompatActivity {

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
            securePrefs.setBiometricEnabled(isChecked);
        });
        binding.cardBiometricLock.setOnClickListener(v -> binding.switchBiometricLock.toggle());

        binding.switchClearDataOnLogout.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (bindingSwitches) {
                return;
            }
            securePrefs.setClearDataOnLogout(isChecked);
        });
        binding.cardClearDataOnLogout.setOnClickListener(v -> binding.switchClearDataOnLogout.toggle());
    }

    @Override
    protected void onResume() {
        super.onResume();
        syncSwitchStates();
    }

    private void syncSwitchStates() {
        boolean isGlobalSecure = secureModeStore.isGlobalSecureMode();
        bindingSwitches = true;
        binding.switchSecureMode.setChecked(isGlobalSecure);
        binding.switchBiometricLock.setChecked(securePrefs.isBiometricEnabled());
        binding.switchClearDataOnLogout.setChecked(securePrefs.isClearDataOnLogout());
        bindingSwitches = false;
        SecureScreenHelper.applySecureMode(this, isGlobalSecure);
    }
}
