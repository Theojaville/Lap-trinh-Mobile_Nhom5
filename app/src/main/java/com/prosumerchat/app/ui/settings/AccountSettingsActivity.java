package com.prosumerchat.app.ui.settings;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.View;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.PickVisualMediaRequest;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.bumptech.glide.Glide;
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
import com.prosumerchat.app.databinding.ActivityAccountSettingsBinding;
import com.prosumerchat.app.media.image.AvatarUploadManager;
import com.prosumerchat.app.util.AppExecutors;

import java.io.InputStream;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * AccountSettingsActivity — Màn hình Chỉnh sửa Hồ sơ OTTER Flat
 * (interface/otter_edit_profile_light_flat & interface/otter_edit_profile_dark_flat):
 * - Header phẳng: Back tròn 40dp + "Chỉnh sửa hồ sơ" + Nút pill Deep Navy "Lưu".
 * - Thẻ Ảnh đại diện: Avatar 80dp + badge máy ảnh Accent Blue + nút pill "Đổi ảnh đại diện".
 * - Thẻ Chi tiết: Tên hiển thị, @username, Số điện thoại, Giới thiệu (Bio kèm bộ đếm X / 120).
 * - Thanh đáy 2 cột: Hủy / Lưu thay đổi.
 */
public class AccountSettingsActivity extends AppCompatActivity {

    private static final int MAX_BIO_LENGTH = 120;
    private static final Pattern USERNAME_PATTERN = Pattern.compile("^[a-z0-9_]{4,30}$");

    private ActivityAccountSettingsBinding binding;
    private AvatarUploadManager avatarUploadManager;
    @Nullable
    private String currentAvatarUrl;

    private final ActivityResultLauncher<PickVisualMediaRequest> pickAvatarLauncher =
            registerForActivityResult(new ActivityResultContracts.PickVisualMedia(), uri -> {
                if (uri != null) {
                    uploadSelectedAvatar(uri);
                }
            });

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        binding = ActivityAccountSettingsBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        ViewCompat.setOnApplyWindowInsetsListener(binding.rootAccountSettings, (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            Insets ime = insets.getInsets(WindowInsetsCompat.Type.ime());
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, Math.max(systemBars.bottom, ime.bottom));
            return insets;
        });

        avatarUploadManager = new AvatarUploadManager(this);

        binding.btnBackEditProfile.setOnClickListener(v -> finish());
        binding.btnCancelEditProfile.setOnClickListener(v -> finish());

        View.OnClickListener pickAvatarClick = v ->
                pickAvatarLauncher.launch(new PickVisualMediaRequest.Builder()
                        .setMediaType(ActivityResultContracts.PickVisualMedia.ImageOnly.INSTANCE)
                        .build());
        binding.btnChangeAvatar.setOnClickListener(pickAvatarClick);
        binding.btnAvatarCameraBadge.setOnClickListener(pickAvatarClick);
        binding.containerEditAvatar.setOnClickListener(pickAvatarClick);

        View.OnClickListener saveClick = v -> saveAccountProfile();
        binding.btnTopSave.setOnClickListener(saveClick);
        binding.btnSaveAccount.setOnClickListener(saveClick);

        setupLiveWatchers();
        updateBioCounter(0);
        loadAccountProfile();
    }

    private void setupLiveWatchers() {
        binding.etAccountBio.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                updateBioCounter(s != null ? s.length() : 0);
            }

            @Override
            public void afterTextChanged(Editable s) {
            }
        });

        binding.etAccountDisplayName.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                if (binding != null) {
                    binding.tvEditAvatarInitials.setText(extractInitials(s != null ? s.toString() : ""));
                }
            }

            @Override
            public void afterTextChanged(Editable s) {
            }
        });
    }

    private void updateBioCounter(int length) {
        if (binding != null) {
            int clamped = Math.max(0, Math.min(MAX_BIO_LENGTH, length));
            binding.tvBioCounter.setText(getString(R.string.account_bio_counter_format, clamped));
        }
    }

    private void loadAccountProfile() {
        FirebaseUser user = FirebaseAuth.getInstance().getCurrentUser();
        if (user == null) {
            finish();
            return;
        }

        if (!TextUtils.isEmpty(user.getDisplayName())) {
            binding.etAccountDisplayName.setText(user.getDisplayName());
            binding.tvEditAvatarInitials.setText(extractInitials(user.getDisplayName()));
        } else {
            binding.tvEditAvatarInitials.setText(extractInitials(user.getEmail()));
        }
        if (!TextUtils.isEmpty(user.getPhoneNumber())) {
            binding.etAccountPhone.setText(user.getPhoneNumber());
        }
        if (user.getPhotoUrl() != null) {
            currentAvatarUrl = user.getPhotoUrl().toString();
            renderAvatar(currentAvatarUrl);
        }

        setLoading(true);
        FirebaseFirestore.getInstance()
                .collection(FirebaseAuthDataSource.COL_USERS)
                .document(user.getUid())
                .get()
                .addOnSuccessListener(doc -> {
                    if (binding == null) {
                        return;
                    }
                    setLoading(false);
                    if (doc != null && doc.exists()) {
                        String name = doc.getString("displayName");
                        String username = doc.getString("username");
                        String phone = doc.getString("phoneNumber");
                        String bio = doc.getString("bio");
                        String avatarUrl = doc.getString("avatarUrl");

                        if (!TextUtils.isEmpty(name)) {
                            binding.etAccountDisplayName.setText(name);
                            binding.tvEditAvatarInitials.setText(extractInitials(name));
                        }
                        if (!TextUtils.isEmpty(username)) {
                            String cleanHandle = username.startsWith("@") ? username.substring(1) : username;
                            binding.etAccountUsername.setText(cleanHandle);
                        }
                        if (!TextUtils.isEmpty(phone)) {
                            binding.etAccountPhone.setText(phone);
                        }
                        if (bio != null) {
                            String trimmedBio = bio.length() > MAX_BIO_LENGTH
                                    ? bio.substring(0, MAX_BIO_LENGTH)
                                    : bio;
                            binding.etAccountBio.setText(trimmedBio);
                            updateBioCounter(trimmedBio.length());
                        }
                        if (!TextUtils.isEmpty(avatarUrl)) {
                            currentAvatarUrl = avatarUrl;
                            renderAvatar(avatarUrl);
                        }
                    }
                })
                .addOnFailureListener(e -> {
                    if (binding != null) {
                        setLoading(false);
                    }
                });
    }

    private void uploadSelectedAvatar(@NonNull Uri uri) {
        FirebaseUser user = FirebaseAuth.getInstance().getCurrentUser();
        if (user == null) {
            return;
        }
        setLoading(true);
        AppExecutors.getInstance().networkIO().execute(() -> {
            try (InputStream is = getContentResolver().openInputStream(uri)) {
                if (is == null) {
                    throw new IllegalStateException("Cannot open image");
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
                        runOnUiThread(() -> {
                            if (binding == null) {
                                return;
                            }
                            currentAvatarUrl = secureUrl;
                            renderAvatar(secureUrl);
                            setLoading(false);
                            saveAccountProfile();
                        });
                    }

                    @Override
                    public void onError(@NonNull String errorMessage) {
                        runOnUiThread(() -> {
                            if (binding != null) {
                                setLoading(false);
                                Snackbar.make(binding.getRoot(), errorMessage, Snackbar.LENGTH_LONG).show();
                            }
                        });
                    }
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    if (binding != null) {
                        setLoading(false);
                        Snackbar.make(binding.getRoot(), R.string.error_generic, Snackbar.LENGTH_SHORT).show();
                    }
                });
            }
        });
    }

    private void saveAccountProfile() {
        FirebaseUser user = FirebaseAuth.getInstance().getCurrentUser();
        if (user == null || binding == null) {
            return;
        }
        String displayName = binding.etAccountDisplayName.getText() != null
                ? binding.etAccountDisplayName.getText().toString().trim()
                : "";
        String rawUsername = binding.etAccountUsername.getText() != null
                ? binding.etAccountUsername.getText().toString().trim().toLowerCase(Locale.ROOT)
                : "";
        if (rawUsername.startsWith("@")) {
            rawUsername = rawUsername.substring(1);
        }
        String phone = binding.etAccountPhone.getText() != null
                ? binding.etAccountPhone.getText().toString().trim()
                : "";
        String bio = binding.etAccountBio.getText() != null
                ? binding.etAccountBio.getText().toString().trim()
                : "";

        if (displayName.length() < 2 || displayName.length() > 50) {
            binding.etAccountDisplayName.setError(getString(R.string.account_name_invalid));
            return;
        }
        binding.etAccountDisplayName.setError(null);

        if (!TextUtils.isEmpty(rawUsername) && !USERNAME_PATTERN.matcher(rawUsername).matches()) {
            binding.etAccountUsername.setError(getString(R.string.error_invalid_username));
            return;
        }
        binding.etAccountUsername.setError(null);

        setLoading(true);

        final String finalUsername = rawUsername;
        Map<String, Object> updates = new HashMap<>();
        updates.put("displayName", displayName);
        updates.put("displayNameLower", displayName.toLowerCase(Locale.ROOT));
        if (!TextUtils.isEmpty(finalUsername)) {
            updates.put("username", finalUsername);
        }
        updates.put("phoneNumber", phone);
        updates.put("bio", bio);
        if (currentAvatarUrl != null) {
            updates.put("avatarUrl", currentAvatarUrl);
        }
        updates.put("updatedAt", FieldValue.serverTimestamp());

        FirebaseFirestore.getInstance()
                .collection(FirebaseAuthDataSource.COL_USERS)
                .document(user.getUid())
                .set(updates, SetOptions.merge())
                .addOnSuccessListener(unused -> {
                    UserProfileChangeRequest.Builder reqBuilder =
                            new UserProfileChangeRequest.Builder().setDisplayName(displayName);
                    if (!TextUtils.isEmpty(currentAvatarUrl)) {
                        reqBuilder.setPhotoUri(Uri.parse(currentAvatarUrl));
                    }
                    user.updateProfile(reqBuilder.build())
                            .addOnCompleteListener(task -> {
                                syncLocalUserEntity(user.getUid(), displayName, finalUsername, phone, bio, currentAvatarUrl);
                                if (binding != null) {
                                    setLoading(false);
                                    Snackbar.make(binding.getRoot(), R.string.account_saved_success, Snackbar.LENGTH_SHORT).show();
                                }
                            });
                })
                .addOnFailureListener(e -> {
                    if (binding != null) {
                        setLoading(false);
                        Snackbar.make(binding.getRoot(), R.string.error_generic, Snackbar.LENGTH_LONG).show();
                    }
                });
    }

    private void syncLocalUserEntity(@NonNull String uid,
                                     @NonNull String displayName,
                                     @NonNull String username,
                                     @NonNull String phone,
                                     @NonNull String bio,
                                     @Nullable String avatarUrl) {
        AppExecutors.getInstance().diskIO().execute(() -> {
            try {
                AppDatabase db = AppDatabase.getInstance(getApplicationContext());
                UserEntity existing = db.userDao().getUserByIdSync(uid);
                if (existing != null) {
                    existing.displayName = displayName;
                    if (!TextUtils.isEmpty(username)) {
                        existing.username = username;
                    }
                    existing.phoneNumber = phone;
                    existing.bio = bio;
                    if (avatarUrl != null) {
                        existing.avatarUrl = avatarUrl;
                    }
                    existing.updatedAt = System.currentTimeMillis();
                    db.userDao().insertOrUpdate(existing);
                }
            } catch (Exception ignored) {
            }
        });
    }

    private void renderAvatar(@Nullable String avatarUrl) {
        if (binding == null) {
            return;
        }
        if (!TextUtils.isEmpty(avatarUrl)) {
            binding.ivAccountAvatar.setVisibility(View.VISIBLE);
            Glide.with(this)
                    .load(avatarUrl)
                    .circleCrop()
                    .into(binding.ivAccountAvatar);
        } else {
            binding.ivAccountAvatar.setVisibility(View.GONE);
        }
    }

    @NonNull
    private static String extractInitials(@Nullable String name) {
        if (TextUtils.isEmpty(name)) {
            return "?";
        }
        String trimmed = name.trim();
        if (trimmed.isEmpty()) {
            return "?";
        }
        String[] parts = trimmed.split("\\s+");
        if (parts.length == 1) {
            return parts[0].substring(0, Math.min(2, parts[0].length())).toUpperCase(Locale.getDefault());
        }
        String first = parts[0].isEmpty() ? "" : parts[0].substring(0, 1);
        String last = parts[parts.length - 1].isEmpty() ? "" : parts[parts.length - 1].substring(0, 1);
        return (first + last).toUpperCase(Locale.getDefault());
    }

    private void setLoading(boolean loading) {
        if (binding == null) {
            return;
        }
        binding.progressAccount.setVisibility(loading ? View.VISIBLE : View.GONE);
        binding.btnTopSave.setEnabled(!loading);
        binding.btnSaveAccount.setEnabled(!loading);
        binding.btnChangeAvatar.setEnabled(!loading);
        binding.btnAvatarCameraBadge.setEnabled(!loading);
    }
}
