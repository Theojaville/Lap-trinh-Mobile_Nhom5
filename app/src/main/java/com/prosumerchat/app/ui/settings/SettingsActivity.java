package com.prosumerchat.app.ui.settings;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.app.AppCompatDelegate;
import androidx.core.graphics.Insets;
import androidx.core.os.LocaleListCompat;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.bumptech.glide.Glide;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.snackbar.Snackbar;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.firestore.FirebaseFirestore;
import com.prosumerchat.app.R;
import com.prosumerchat.app.data.local.room.AppDatabase;
import com.prosumerchat.app.data.remote.firebase.FirebaseAuthDataSource;
import com.prosumerchat.app.data.repository.PresenceRepository;
import com.prosumerchat.app.data.repository.TypingIndicatorManager;
import com.prosumerchat.app.databinding.ActivitySettingsBinding;
import com.prosumerchat.app.security.SecureModeStore;
import com.prosumerchat.app.security.SecurePreferencesManager;
import com.prosumerchat.app.security.SecureScreenHelper;
import com.prosumerchat.app.security.SessionManager;
import com.prosumerchat.app.ui.auth.LoginActivity;
import com.prosumerchat.app.ui.friends.FriendsActivity;
import com.prosumerchat.app.ui.group.CreateGroupActivity;
import com.prosumerchat.app.ui.main.MainActivity;
import com.prosumerchat.app.util.AppExecutors;

import java.util.Locale;

/**
 * SettingsActivity — Tab Cài đặt & Hồ sơ cá nhân gộp chung theo thiết kế OTTER Flat
 * (interface/otter_profile & interface/otter_profile_dark_flat):
 * - Thẻ Định danh Cá nhân: Avatar + chấm Online realtime, Tên hiển thị, @username · SĐT, Bio,
 *   nút pill Deep Navy "Chỉnh sửa hồ sơ" (mở AccountSettingsActivity) + nút tròn QR.
 * - Nhóm Tài khoản: Riêng tư & Bảo mật, Thiết bị đã liên kết (kèm số phiên active),
 *   Thông báo, Cài đặt chat, Giao diện (Sáng / Tối / Theo hệ thống hoạt động tức thì), Ngôn ngữ.
 * - Nút pill phẳng Đăng xuất + Thanh Bottom Navigation 3 tab xuyên suốt.
 */
public class SettingsActivity extends AppCompatActivity {

    private static final String[] LANGUAGE_TAGS = {"vi", "en"};
    private static final String[] THEME_MODES = {
            SecurePreferencesManager.THEME_LIGHT,
            SecurePreferencesManager.THEME_DARK,
            SecurePreferencesManager.THEME_SYSTEM
    };

    private ActivitySettingsBinding binding;
    private SecurePreferencesManager securePrefs;
    private SecureModeStore secureModeStore;

    @Nullable
    private String currentUid;
    @NonNull
    private String currentDisplayName = "";
    @Nullable
    private String currentUsername;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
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

        setupHeaderAndIdentityActions();
        setupMenuItems();
        setupBottomNavigation();
        observeUserPresence();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (binding != null) {
            binding.bottomNavSettings.setSelectedItemId(R.id.nav_settings);
        }
        updateLanguageSummary();
        updateAppearanceSummary();
        loadIdentityAndSessionCount();
        SecureScreenHelper.applySecureMode(this, secureModeStore.isGlobalSecureMode());
    }

    private void setupHeaderAndIdentityActions() {
        View.OnClickListener openEditProfile = v ->
                startActivity(new Intent(this, AccountSettingsActivity.class));
        binding.btnEditProfile.setOnClickListener(openEditProfile);
        binding.containerSettingsAvatar.setOnClickListener(openEditProfile);
        binding.btnShowQr.setOnClickListener(v -> showQuickQrDialog());
        binding.btnSettingsCompose.setOnClickListener(v -> showQuickComposeDialog());
    }

    private void setupBottomNavigation() {
        binding.bottomNavSettings.setSelectedItemId(R.id.nav_settings);
        binding.bottomNavSettings.setOnItemSelectedListener(item -> {
            int id = item.getItemId();
            if (id == R.id.nav_chats) {
                Intent intent = new Intent(this, MainActivity.class);
                intent.addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
                startActivity(intent);
                overridePendingTransition(0, 0);
                return false;
            }
            if (id == R.id.nav_contacts) {
                Intent intent = new Intent(this, FriendsActivity.class);
                intent.addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
                startActivity(intent);
                overridePendingTransition(0, 0);
                return false;
            }
            return id == R.id.nav_settings;
        });
        binding.bottomNavSettings.setOnItemReselectedListener(item -> {
            // Đang ở tab Cài đặt
        });
    }

    private void setupMenuItems() {
        binding.itemPrivacySecurity.setOnClickListener(v ->
                startActivity(new Intent(this, PrivacySecuritySettingsActivity.class))
        );
        binding.itemLinkedDevices.setOnClickListener(v ->
                startActivity(new Intent(this, PrivacySecuritySettingsActivity.class))
        );
        binding.itemNotifications.setOnClickListener(v ->
                startActivity(new Intent(this, NotificationSettingsActivity.class))
        );
        binding.itemChatSettings.setOnClickListener(v ->
                startActivity(new Intent(this, ChatSettingsActivity.class))
        );
        binding.itemAppearance.setOnClickListener(v -> showAppearancePickerDialog());
        binding.itemLanguage.setOnClickListener(v -> showLanguagePickerDialog());
        binding.itemLogout.setOnClickListener(v -> confirmAndLogout());
    }

    private void observeUserPresence() {
        FirebaseUser user = FirebaseAuth.getInstance().getCurrentUser();
        if (user == null) {
            return;
        }
        currentUid = user.getUid();
        PresenceRepository.getInstance().observeUserPresence(user.getUid()).observe(this, presence -> {
            if (binding == null) {
                return;
            }
            boolean online = presence == null || presence.isOnline();
            binding.viewSettingsOnlineDot.setVisibility(online ? View.VISIBLE : View.GONE);
        });
    }

    private void loadIdentityAndSessionCount() {
        FirebaseUser user = FirebaseAuth.getInstance().getCurrentUser();
        if (user == null) {
            return;
        }
        currentUid = user.getUid();

        String fallbackName = !TextUtils.isEmpty(user.getDisplayName())
                ? user.getDisplayName()
                : (!TextUtils.isEmpty(user.getEmail()) ? user.getEmail() : getString(R.string.brand_name));
        String fallbackPhone = user.getPhoneNumber();
        String fallbackEmail = user.getEmail();
        String fallbackAvatar = user.getPhotoUrl() != null ? user.getPhotoUrl().toString() : null;

        bindIdentityCard(fallbackName, currentUsername, fallbackPhone, fallbackEmail, null, fallbackAvatar);

        FirebaseFirestore.getInstance()
                .collection(FirebaseAuthDataSource.COL_USERS)
                .document(user.getUid())
                .get()
                .addOnSuccessListener(doc -> {
                    if (binding == null || doc == null || !doc.exists()) {
                        return;
                    }
                    String name = doc.getString("displayName");
                    String username = doc.getString("username");
                    String phone = doc.getString("phoneNumber");
                    String email = doc.getString("email");
                    String bio = doc.getString("bio");
                    String avatarUrl = doc.getString("avatarUrl");

                    bindIdentityCard(
                            !TextUtils.isEmpty(name) ? name : fallbackName,
                            username,
                            !TextUtils.isEmpty(phone) ? phone : fallbackPhone,
                            !TextUtils.isEmpty(email) ? email : fallbackEmail,
                            bio,
                            !TextUtils.isEmpty(avatarUrl) ? avatarUrl : fallbackAvatar
                    );
                });

        FirebaseFirestore.getInstance()
                .collection(FirebaseAuthDataSource.COL_USERS)
                .document(user.getUid())
                .collection(FirebaseAuthDataSource.COL_SESSIONS)
                .get()
                .addOnSuccessListener(snapshot -> {
                    if (binding != null && snapshot != null) {
                        int count = Math.max(1, snapshot.size());
                        binding.tvLinkedDevicesCount.setText(String.valueOf(count));
                    }
                });
    }

    private void bindIdentityCard(@NonNull String displayName,
                                  @Nullable String username,
                                  @Nullable String phone,
                                  @Nullable String email,
                                  @Nullable String bio,
                                  @Nullable String avatarUrl) {
        if (binding == null) {
            return;
        }
        currentDisplayName = displayName;
        currentUsername = username;

        binding.tvSettingsDisplayName.setText(displayName);
        binding.tvSettingsAvatarInitials.setText(extractInitials(displayName));

        if (!TextUtils.isEmpty(avatarUrl)) {
            binding.ivSettingsAvatar.setVisibility(View.VISIBLE);
            Glide.with(this)
                    .load(avatarUrl)
                    .circleCrop()
                    .into(binding.ivSettingsAvatar);
        } else {
            binding.ivSettingsAvatar.setVisibility(View.GONE);
        }

        String formattedHandle = !TextUtils.isEmpty(username)
                ? (username.startsWith("@") ? username : "@" + username)
                : "";
        String secondaryContact = !TextUtils.isEmpty(phone) ? phone : (!TextUtils.isEmpty(email) ? email : "");
        String handleLine;
        if (!TextUtils.isEmpty(formattedHandle) && !TextUtils.isEmpty(secondaryContact)) {
            handleLine = formattedHandle + " · " + secondaryContact;
        } else if (!TextUtils.isEmpty(formattedHandle)) {
            handleLine = formattedHandle;
        } else {
            handleLine = secondaryContact;
        }
        binding.tvSettingsHandlePhone.setText(handleLine);
        binding.tvSettingsHandlePhone.setVisibility(TextUtils.isEmpty(handleLine) ? View.GONE : View.VISIBLE);

        if (!TextUtils.isEmpty(bio)) {
            binding.tvSettingsBio.setText(bio.trim());
            binding.tvSettingsBio.setVisibility(View.VISIBLE);
        } else {
            binding.tvSettingsBio.setVisibility(View.GONE);
        }
    }

    @NonNull
    private static String extractInitials(@Nullable String name) {
        if (TextUtils.isEmpty(name)) {
            return "?";
        }
        String[] parts = name.trim().split("\\s+");
        if (parts.length == 1) {
            return parts[0].substring(0, Math.min(2, parts[0].length())).toUpperCase(Locale.getDefault());
        }
        String first = parts[0].isEmpty() ? "" : parts[0].substring(0, 1);
        String last = parts[parts.length - 1].isEmpty() ? "" : parts[parts.length - 1].substring(0, 1);
        return (first + last).toUpperCase(Locale.getDefault());
    }

    private void showQuickComposeDialog() {
        String[] options = {
                getString(R.string.inbox_new_direct_chat),
                getString(R.string.group_create_title)
        };
        new MaterialAlertDialogBuilder(this)
                .setItems(options, (d, which) -> {
                    if (which == 0) {
                        Intent intent = new Intent(this, FriendsActivity.class);
                        intent.addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
                        startActivity(intent);
                        overridePendingTransition(0, 0);
                    } else {
                        startActivity(new Intent(this, CreateGroupActivity.class));
                    }
                })
                .show();
    }

    private void showQuickQrDialog() {
        String uid = currentUid != null ? currentUid : "";
        String handle = !TextUtils.isEmpty(currentUsername)
                ? (currentUsername.startsWith("@") ? currentUsername : "@" + currentUsername)
                : currentDisplayName;
        String message = handle + "\nUID: " + uid;

        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.profile_qr_dialog_title)
                .setMessage(message)
                .setPositiveButton(R.string.profile_menu_copy_uid, (d, w) -> copyUidToClipboard())
                .setNeutralButton(R.string.profile_menu_share, (d, w) -> shareProfile())
                .setNegativeButton(R.string.common_cancel, null)
                .show();
    }

    private void shareProfile() {
        String uid = currentUid != null ? currentUid : "";
        String shareBody = getString(R.string.profile_share_text_format, currentDisplayName, uid);
        Intent intent = new Intent(Intent.ACTION_SEND);
        intent.setType("text/plain");
        intent.putExtra(Intent.EXTRA_TEXT, shareBody);
        startActivity(Intent.createChooser(intent, getString(R.string.profile_menu_share)));
    }

    private void copyUidToClipboard() {
        if (TextUtils.isEmpty(currentUid) || binding == null) {
            return;
        }
        ClipboardManager clipboard = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (clipboard != null) {
            clipboard.setPrimaryClip(ClipData.newPlainText("OTTER UID", currentUid));
            Snackbar.make(binding.getRoot(), R.string.profile_uid_copied, Snackbar.LENGTH_SHORT).show();
        }
    }

    private void updateAppearanceSummary() {
        if (binding == null) {
            return;
        }
        String mode = securePrefs.getThemeMode();
        int labelRes;
        if (SecurePreferencesManager.THEME_LIGHT.equals(mode)) {
            labelRes = R.string.chat_settings_theme_light;
        } else if (SecurePreferencesManager.THEME_DARK.equals(mode)) {
            labelRes = R.string.chat_settings_theme_dark;
        } else {
            labelRes = R.string.chat_settings_theme_system;
        }
        binding.tvAppearanceValue.setText(labelRes);
    }

    private void showAppearancePickerDialog() {
        String[] labels = new String[]{
                getString(R.string.chat_settings_theme_light),
                getString(R.string.chat_settings_theme_dark),
                getString(R.string.chat_settings_theme_system)
        };
        String current = securePrefs.getThemeMode();
        int checkedIndex = 2;
        if (SecurePreferencesManager.THEME_LIGHT.equals(current)) {
            checkedIndex = 0;
        } else if (SecurePreferencesManager.THEME_DARK.equals(current)) {
            checkedIndex = 1;
        }

        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.settings_appearance)
                .setSingleChoiceItems(labels, checkedIndex, (dialog, which) -> {
                    String selectedMode = THEME_MODES[which];
                    securePrefs.setThemeMode(selectedMode);
                    updateAppearanceSummary();
                    int nightMode;
                    if (SecurePreferencesManager.THEME_LIGHT.equals(selectedMode)) {
                        nightMode = AppCompatDelegate.MODE_NIGHT_NO;
                    } else if (SecurePreferencesManager.THEME_DARK.equals(selectedMode)) {
                        nightMode = AppCompatDelegate.MODE_NIGHT_YES;
                    } else {
                        nightMode = AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM;
                    }
                    dialog.dismiss();
                    AppCompatDelegate.setDefaultNightMode(nightMode);
                })
                .setNegativeButton(R.string.action_cancel, null)
                .show();
    }

    private void updateLanguageSummary() {
        if (binding == null) {
            return;
        }
        String currentTag = securePrefs.getPreferredLanguage();
        String langLabel = getString(
                "en".equalsIgnoreCase(currentTag) ? R.string.language_english : R.string.language_vietnamese
        );
        binding.tvLanguageValue.setText(langLabel);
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
                    dialog.dismiss();
                    AppCompatDelegate.setApplicationLocales(
                            LocaleListCompat.forLanguageTags(selectedTag)
                    );
                })
                .setNegativeButton(R.string.action_cancel, null)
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

        FirebaseAuth.getInstance().signOut();
        securePrefs.clearSession();
        securePrefs.clearSessionState();

        AppExecutors.getInstance().diskIO().execute(() -> {
            try {
                AppDatabase.getInstance(getApplicationContext()).clearAllTables();
            } catch (Exception ignored) {
            }
            AppExecutors.getInstance().mainThread().execute(() -> {
                Intent intent = new Intent(this, LoginActivity.class);
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
                startActivity(intent);
                finish();
            });
        });
    }
}
