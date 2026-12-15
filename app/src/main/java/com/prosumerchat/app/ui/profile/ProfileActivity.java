package com.prosumerchat.app.ui.profile;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.View;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.PickVisualMediaRequest;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.app.AppCompatDelegate;
import androidx.appcompat.widget.PopupMenu;
import androidx.core.graphics.Insets;
import androidx.core.os.LocaleListCompat;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.bumptech.glide.Glide;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.snackbar.Snackbar;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.auth.UserProfileChangeRequest;
import com.google.firebase.firestore.FieldValue;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.SetOptions;
import com.prosumerchat.app.R;
import com.prosumerchat.app.data.local.room.AppDatabase;
import com.prosumerchat.app.data.local.room.entity.UserEntity;
import com.prosumerchat.app.data.remote.firebase.FirebaseAuthDataSource;
import com.prosumerchat.app.data.repository.PresenceRepository;
import com.prosumerchat.app.data.repository.TypingIndicatorManager;
import com.prosumerchat.app.databinding.ActivityProfileBinding;
import com.prosumerchat.app.media.image.AvatarUploadManager;
import com.prosumerchat.app.security.SecureModeStore;
import com.prosumerchat.app.security.SecurePreferencesManager;
import com.prosumerchat.app.security.SecureScreenHelper;
import com.prosumerchat.app.security.SessionManager;
import com.prosumerchat.app.ui.auth.LoginActivity;
import com.prosumerchat.app.ui.common.OtterBottomNavHelper;
import com.prosumerchat.app.ui.friends.FriendsActivity;
import com.prosumerchat.app.ui.group.CreateGroupActivity;
import com.prosumerchat.app.ui.settings.AccountSettingsActivity;
import com.prosumerchat.app.ui.settings.ChatSettingsActivity;
import com.prosumerchat.app.ui.settings.NotificationSettingsActivity;
import com.prosumerchat.app.ui.settings.PrivacySecuritySettingsActivity;
import com.prosumerchat.app.util.AppExecutors;

import java.io.InputStream;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * ProfileActivity — OTTER Profile & Settings hub (Tab 3 of the 3-tab bottom navigation):
 * - Personal Identity Card (Avatar + Online Dot, Name, @username · phone/email, Bio, Deep Navy Edit Profile pill + QR button).
 * - Account Settings flat card (Privacy & Security, Chat Settings, Notifications & Sounds, Appearance, Language).
 * - Sign Out flat pill button.
 */
public class ProfileActivity extends AppCompatActivity {

    private static final String[] THEME_KEYS = {
            SecurePreferencesManager.THEME_SYSTEM,
            SecurePreferencesManager.THEME_LIGHT,
            SecurePreferencesManager.THEME_DARK
    };

    private static final String[] LANGUAGE_TAGS = {"vi", "en"};

    private ActivityProfileBinding binding;
    private AvatarUploadManager avatarUploadManager;
    private SecurePreferencesManager securePrefs;

    @Nullable
    private String currentUid;
    @NonNull
    private String currentDisplayName = "";
    @Nullable
    private String currentUsername;
    @Nullable
    private String currentAvatarUrl;

    private final ActivityResultLauncher<PickVisualMediaRequest> pickAvatarLauncher =
            registerForActivityResult(new ActivityResultContracts.PickVisualMedia(), uri -> {
                if (uri != null) {
                    uploadNewAvatar(uri);
                }
            });

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        binding = ActivityProfileBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        ViewCompat.setOnApplyWindowInsetsListener(binding.rootProfile, (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom);
            return insets;
        });

        avatarUploadManager = new AvatarUploadManager(this);
        securePrefs = SecurePreferencesManager.getInstance(this);

        OtterBottomNavHelper.bind(this, binding.includeBottomNav.getRoot(), OtterBottomNavHelper.TAB_SETTINGS);
        setupHeaderActions();
        setupSettingsRows();
        observeUserPresence();
    }

    @Override
    protected void onResume() {
        super.onResume();
        SecureScreenHelper.applySecureMode(this, SecureModeStore.getInstance(this).isGlobalSecureMode());
        loadProfileData();
        updateAppearanceSummary();
        updateLanguageSummary();
    }

    private void setupHeaderActions() {
        binding.btnQuickMenu.setOnClickListener(v -> showQuickQrDialog());
        binding.btnMoreOptions.setOnClickListener(this::showMoreOptionsMenu);
        binding.containerAvatar.setOnClickListener(v -> openAvatarPicker());
        binding.actionEditInfo.setOnClickListener(v ->
                startActivity(new Intent(this, AccountSettingsActivity.class))
        );
    }

    private void setupSettingsRows() {
        binding.rowPrivacySecurity.setOnClickListener(v ->
                startActivity(new Intent(this, PrivacySecuritySettingsActivity.class))
        );
        binding.rowChatSettings.setOnClickListener(v ->
                startActivity(new Intent(this, ChatSettingsActivity.class))
        );
        binding.rowNotifications.setOnClickListener(v ->
                startActivity(new Intent(this, NotificationSettingsActivity.class))
        );
        binding.rowAppearance.setOnClickListener(v -> showThemeDialog());
        binding.rowLanguage.setOnClickListener(v -> showLanguagePickerDialog());
        binding.btnSignOut.setOnClickListener(v -> confirmAndLogout());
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
            binding.viewProfileOnlineDot.setVisibility(online ? View.VISIBLE : View.GONE);
        });
    }

    private void loadProfileData() {
        FirebaseUser user = FirebaseAuth.getInstance().getCurrentUser();
        if (user == null) {
            finish();
            return;
        }
        currentUid = user.getUid();

        String fallbackName = !TextUtils.isEmpty(user.getDisplayName())
                ? user.getDisplayName()
                : (!TextUtils.isEmpty(user.getEmail()) ? user.getEmail() : getString(R.string.profile_title));
        String fallbackPhone = user.getPhoneNumber();
        String fallbackEmail = user.getEmail();
        String fallbackAvatar = user.getPhotoUrl() != null ? user.getPhotoUrl().toString() : null;

        bindProfileUi(fallbackName, fallbackPhone, fallbackEmail, currentUsername, null, fallbackAvatar);

        FirebaseFirestore.getInstance()
                .collection(FirebaseAuthDataSource.COL_USERS)
                .document(user.getUid())
                .get()
                .addOnSuccessListener(doc -> {
                    if (binding == null || doc == null || !doc.exists()) {
                        return;
                    }
                    String name = doc.getString("displayName");
                    String phone = doc.getString("phoneNumber");
                    String email = doc.getString("email");
                    String username = doc.getString("username");
                    String bio = doc.getString("bio");
                    String avatarUrl = doc.getString("avatarUrl");

                    bindProfileUi(
                            !TextUtils.isEmpty(name) ? name : fallbackName,
                            !TextUtils.isEmpty(phone) ? phone : fallbackPhone,
                            !TextUtils.isEmpty(email) ? email : fallbackEmail,
                            username,
                            bio,
                            !TextUtils.isEmpty(avatarUrl) ? avatarUrl : fallbackAvatar
                    );
                });
    }

    private void bindProfileUi(@NonNull String displayName,
                               @Nullable String phone,
                               @Nullable String email,
                               @Nullable String username,
                               @Nullable String bio,
                               @Nullable String avatarUrl) {
        if (binding == null) {
            return;
        }
        currentDisplayName = displayName;
        currentUsername = username;
        currentAvatarUrl = avatarUrl;

        binding.tvProfileName.setText(displayName);
        renderAvatar(displayName, avatarUrl);

        StringBuilder meta = new StringBuilder();
        if (!TextUtils.isEmpty(username)) {
            meta.append(username.startsWith("@") ? username : ("@" + username));
        }
        String secondary = !TextUtils.isEmpty(phone) ? phone : email;
        if (!TextUtils.isEmpty(secondary)) {
            if (meta.length() > 0) {
                meta.append(" · ");
            }
            meta.append(secondary);
        }
        if (meta.length() > 0) {
            binding.tvProfileHandleMeta.setVisibility(View.VISIBLE);
            binding.tvProfileHandleMeta.setText(meta.toString());
        } else {
            binding.tvProfileHandleMeta.setVisibility(View.GONE);
        }

        if (!TextUtils.isEmpty(bio)) {
            binding.tvProfileBio.setVisibility(View.VISIBLE);
            binding.tvProfileBio.setText(bio.trim());
        } else {
            binding.tvProfileBio.setVisibility(View.GONE);
        }
    }

    private void renderAvatar(@NonNull String displayName, @Nullable String avatarUrl) {
        if (binding == null) {
            return;
        }
        binding.tvAvatarInitials.setText(extractInitials(displayName));

        if (!TextUtils.isEmpty(avatarUrl)) {
            binding.ivProfileAvatar.setVisibility(View.VISIBLE);
            Glide.with(this)
                    .load(avatarUrl)
                    .circleCrop()
                    .into(binding.ivProfileAvatar);
        } else {
            binding.ivProfileAvatar.setVisibility(View.GONE);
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

    private void updateAppearanceSummary() {
        String current = securePrefs.getThemeMode();
        int resId = R.string.chat_settings_theme_system;
        if (SecurePreferencesManager.THEME_LIGHT.equals(current)) {
            resId = R.string.chat_settings_theme_light;
        } else if (SecurePreferencesManager.THEME_DARK.equals(current)) {
            resId = R.string.chat_settings_theme_dark;
        }
        binding.tvAppearanceValue.setText(resId);
    }

    private void showThemeDialog() {
        String[] labels = new String[]{
                getString(R.string.chat_settings_theme_system),
                getString(R.string.chat_settings_theme_light),
                getString(R.string.chat_settings_theme_dark)
        };
        String current = securePrefs.getThemeMode();
        int checked = 0;
        if (SecurePreferencesManager.THEME_LIGHT.equals(current)) {
            checked = 1;
        } else if (SecurePreferencesManager.THEME_DARK.equals(current)) {
            checked = 2;
        }

        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.otter_appearance)
                .setSingleChoiceItems(labels, checked, (dialog, which) -> {
                    String chosen = THEME_KEYS[which];
                    securePrefs.setThemeMode(chosen);
                    updateAppearanceSummary();
                    int nightMode;
                    if (SecurePreferencesManager.THEME_LIGHT.equals(chosen)) {
                        nightMode = AppCompatDelegate.MODE_NIGHT_NO;
                    } else if (SecurePreferencesManager.THEME_DARK.equals(chosen)) {
                        nightMode = AppCompatDelegate.MODE_NIGHT_YES;
                    } else {
                        nightMode = AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM;
                    }
                    AppCompatDelegate.setDefaultNightMode(nightMode);
                    dialog.dismiss();
                })
                .setNegativeButton(R.string.common_cancel, null)
                .show();
    }

    private void updateLanguageSummary() {
        String currentTag = securePrefs.getPreferredLanguage();
        binding.tvLanguageValue.setText(
                "en".equalsIgnoreCase(currentTag) ? R.string.language_english : R.string.language_vietnamese
        );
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

    private void openAvatarPicker() {
        pickAvatarLauncher.launch(new PickVisualMediaRequest.Builder()
                .setMediaType(ActivityResultContracts.PickVisualMedia.ImageOnly.INSTANCE)
                .build());
    }

    private void uploadNewAvatar(@NonNull Uri uri) {
        FirebaseUser user = FirebaseAuth.getInstance().getCurrentUser();
        if (user == null || binding == null) {
            return;
        }
        binding.progressProfile.setVisibility(View.VISIBLE);
        AppExecutors.getInstance().networkIO().execute(() -> {
            try (InputStream is = getContentResolver().openInputStream(uri)) {
                if (is == null) {
                    throw new IllegalStateException("Cannot open selected image");
                }
                BitmapFactory.Options opts = new BitmapFactory.Options();
                opts.inSampleSize = 2;
                Bitmap decoded = BitmapFactory.decodeStream(is, null, opts);
                if (decoded == null) {
                    throw new IllegalStateException("Cannot decode image");
                }
                int size = Math.min(decoded.getWidth(), decoded.getHeight());
                int x = (decoded.getWidth() - size) / 2;
                int y = (decoded.getHeight() - size) / 2;
                Bitmap square = Bitmap.createBitmap(decoded, x, y, size, size);
                if (square != decoded) {
                    decoded.recycle();
                }

                avatarUploadManager.uploadCroppedAvatar(user.getUid(), square, new AvatarUploadManager.AvatarUploadCallback() {
                    @Override
                    public void onProgress(int percent) {
                    }

                    @Override
                    public void onSuccess(@NonNull String secureUrl, @NonNull String publicId) {
                        persistUpdatedAvatar(user, secureUrl);
                    }

                    @Override
                    public void onError(@NonNull String errorMessage) {
                        runOnUiThread(() -> {
                            if (binding != null) {
                                binding.progressProfile.setVisibility(View.GONE);
                                Snackbar.make(binding.getRoot(), errorMessage, Snackbar.LENGTH_LONG).show();
                            }
                        });
                    }
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    if (binding != null) {
                        binding.progressProfile.setVisibility(View.GONE);
                        Snackbar.make(binding.getRoot(), R.string.error_generic, Snackbar.LENGTH_SHORT).show();
                    }
                });
            }
        });
    }

    private void persistUpdatedAvatar(@NonNull FirebaseUser user, @NonNull String secureUrl) {
        Map<String, Object> updates = new HashMap<>();
        updates.put("avatarUrl", secureUrl);
        updates.put("updatedAt", FieldValue.serverTimestamp());

        FirebaseFirestore.getInstance()
                .collection(FirebaseAuthDataSource.COL_USERS)
                .document(user.getUid())
                .set(updates, SetOptions.merge())
                .addOnCompleteListener(firestoreTask -> {
                    UserProfileChangeRequest req = new UserProfileChangeRequest.Builder()
                            .setPhotoUri(Uri.parse(secureUrl))
                            .build();
                    user.updateProfile(req).addOnCompleteListener(authTask -> {
                        AppExecutors.getInstance().diskIO().execute(() -> {
                            try {
                                AppDatabase db = AppDatabase.getInstance(getApplicationContext());
                                UserEntity local = db.userDao().getUserByIdSync(user.getUid());
                                if (local != null) {
                                    local.avatarUrl = secureUrl;
                                    local.updatedAt = System.currentTimeMillis();
                                    db.userDao().insertOrUpdate(local);
                                }
                            } catch (Exception ignored) {
                            }
                        });
                        runOnUiThread(() -> {
                            if (binding != null) {
                                binding.progressProfile.setVisibility(View.GONE);
                                currentAvatarUrl = secureUrl;
                                renderAvatar(currentDisplayName, secureUrl);
                                Snackbar.make(binding.getRoot(), R.string.profile_avatar_updated, Snackbar.LENGTH_SHORT).show();
                            }
                        });
                    });
                });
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

    private void showMoreOptionsMenu(@NonNull View anchor) {
        PopupMenu popup = new PopupMenu(this, anchor);
        popup.getMenu().add(0, 1, 0, R.string.group_create_title);
        popup.getMenu().add(0, 2, 1, R.string.profile_menu_share);
        popup.getMenu().add(0, 3, 2, R.string.profile_menu_copy_uid);
        popup.getMenu().add(0, 4, 3, R.string.profile_menu_block_list);
        popup.setOnMenuItemClickListener(item -> {
            int id = item.getItemId();
            if (id == 1) {
                startActivity(new Intent(this, CreateGroupActivity.class));
                return true;
            }
            if (id == 2) {
                shareProfile();
                return true;
            }
            if (id == 3) {
                copyUidToClipboard();
                return true;
            }
            if (id == 4) {
                Intent intent = new Intent(this, FriendsActivity.class);
                intent.putExtra(FriendsActivity.EXTRA_INITIAL_TAB, FriendsActivity.TAB_BLOCKED);
                startActivity(intent);
                return true;
            }
            return false;
        });
        popup.show();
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
            clipboard.setPrimaryClip(ClipData.newPlainText("ProsumerChat UID", currentUid));
            Snackbar.make(binding.getRoot(), R.string.profile_uid_copied, Snackbar.LENGTH_SHORT).show();
        }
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
