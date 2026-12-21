package com.prosumerchat.app.ui.settings;

import android.content.Intent;
import android.os.Bundle;

import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.app.AppCompatDelegate;
import androidx.core.graphics.Insets;
import androidx.core.os.LocaleListCompat;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.firestore.FirebaseFirestore;
import com.prosumerchat.app.R;
import com.prosumerchat.app.data.local.room.AppDatabase;
import com.prosumerchat.app.data.remote.firebase.FirebaseAuthDataSource;
import com.prosumerchat.app.data.repository.TypingIndicatorManager;
import com.prosumerchat.app.databinding.ActivitySettingsBinding;
import com.prosumerchat.app.security.SecureModeStore;
import com.prosumerchat.app.security.SecurePreferencesManager;
import com.prosumerchat.app.security.SecureScreenHelper;
import com.prosumerchat.app.security.SessionManager;
import com.prosumerchat.app.ui.auth.LoginActivity;
import com.prosumerchat.app.util.AppExecutors;

/**
 * Màn hình Cài đặt ứng dụng (danh sách dọc liền mạch, mỗi dòng dùng SettingsMenuItemView):
 * 1. Tài khoản (AccountSettingsActivity)
 * 2. Cài đặt chat (ChatSettingsActivity)
 * 3. Riêng tư & Bảo mật (PrivacySecuritySettingsActivity)
 * 4. Thông báo (NotificationSettingsActivity)
 * 5. Ngôn ngữ ứng dụng (Dialog chọn vi / en, áp dụng tức thì)
 * 6. Đăng xuất (tách riêng cuối danh sách, xác nhận + signOut + xóa Room & session local)
 */
public class SettingsActivity extends AppCompatActivity {

    private static final String[] LANGUAGE_TAGS = {"vi", "en"};

    private ActivitySettingsBinding binding;
    private SecurePreferencesManager securePrefs;
    private boolean loggingOut = false;
    private SecureModeStore secureModeStore;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        binding = ActivitySettingsBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        ViewCompat.setOnApplyWindowInsetsListener(binding.rootSettings, (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom);
            return insets;
        });

        securePrefs = SecurePreferencesManager.getInstance(this);
        secureModeStore = SecureModeStore.getInstance(this);

        binding.toolbar.setNavigationOnClickListener(v -> finish());

        setupMenuItems();
    }

    @Override
    protected void onResume() {
        super.onResume();
        updateLanguageSummary();
        SecureScreenHelper.applySecureMode(this, secureModeStore.isGlobalSecureMode());
    }

    private void setupMenuItems() {
        binding.itemAccount.setOnClickListener(v ->
                startActivity(new Intent(this, AccountSettingsActivity.class))
        );
        binding.itemChatSettings.setOnClickListener(v ->
                startActivity(new Intent(this, ChatSettingsActivity.class))
        );
        binding.itemPrivacySecurity.setOnClickListener(v ->
                startActivity(new Intent(this, PrivacySecuritySettingsActivity.class))
        );
        binding.itemNotifications.setOnClickListener(v ->
                startActivity(new Intent(this, NotificationSettingsActivity.class))
        );
        binding.itemLanguage.setOnClickListener(v -> showLanguagePickerDialog());
        binding.itemLogout.setOnClickListener(v -> confirmAndLogout());
        updateLanguageSummary();
    }

    private void updateLanguageSummary() {
        String currentTag = securePrefs.getPreferredLanguage();
        String langLabel = getString(
                "en".equalsIgnoreCase(currentTag) ? R.string.language_english : R.string.language_vietnamese
        );
        binding.itemLanguage.setSubtitle(getString(R.string.settings_language_current_format, langLabel));
    }

    private void showLanguagePickerDialog() {
        String[] labels = new String[]{
                getString(R.string.language_vietnamese),
                getString(R.string.language_english)
        };
        String currentTag = securePrefs.getPreferredLanguage();
        int checkedIndex = "en".equalsIgnoreCase(currentTag) ? 1 : 0;

        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.settings_language_dialog_title)
                .setSingleChoiceItems(labels, checkedIndex, (dialog, which) -> {
                    String selectedTag = LANGUAGE_TAGS[which];
                    securePrefs.setPreferredLanguage(selectedTag);
                    updateLanguageSummary();
                    AppCompatDelegate.setApplicationLocales(
                            LocaleListCompat.forLanguageTags(selectedTag)
                    );
                    dialog.dismiss();
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void confirmAndLogout() {
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.settings_logout_confirm_title)
                .setMessage(R.string.settings_logout_confirm_message)
                .setNegativeButton(R.string.common_cancel, null)
                .setPositiveButton(R.string.settings_logout, (dialog, which) -> performLogout())
                .show();
    }

    private void performLogout() {
        if (loggingOut) {
            return;
        }
        loggingOut = true;
        SessionManager.getInstance(this).stopListening();
        TypingIndicatorManager.getInstance().clearAllActiveTyping();

        FirebaseUser user = FirebaseAuth.getInstance().getCurrentUser();
        String sessionId = securePrefs.getCurrentSessionId();
        if (user != null && sessionId != null && !sessionId.isEmpty()) {
            FirebaseFirestore.getInstance()
                    .collection(FirebaseAuthDataSource.COL_USERS)
                    .document(user.getUid())
                    .collection(FirebaseAuthDataSource.COL_SESSIONS)
                    .document(sessionId)
                    .delete();
        }

        com.prosumerchat.app.data.repository.PresenceRepository.getInstance().goOfflineBeforeSignOut(() -> {
            FirebaseAuth.getInstance().signOut();
            securePrefs.clearSession();
            securePrefs.clearSessionState();
            com.prosumerchat.app.security.AppLockManager.getInstance().clearSessionLocks();

            AppExecutors.getInstance().diskIO().execute(() -> {
                try {
                    AppDatabase.getInstance(getApplicationContext()).clearAllTables();
                } catch (Exception ignored) {
                    // Best-effort clear local Room DB
                }
                AppExecutors.getInstance().mainThread().execute(() -> {
                    Intent intent = new Intent(this, LoginActivity.class);
                    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
                    startActivity(intent);
                    finish();
                });
            });
        });
    }
}
