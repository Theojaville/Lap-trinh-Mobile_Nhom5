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
import java.util.Map;

/**
 * Màn hình thông tin Tài khoản:
 * - Đọc thông tin từ Firebase Authentication (UID, email, SĐT, displayName, photoUrl)
 *   kết hợp profile Firestore (/users/{uid}).
 * - Cho phép chỉnh sửa tên hiển thị, SĐT, tiểu sử, ảnh đại diện và đồng bộ lên
 *   Firestore + FirebaseAuth.currentUser.updateProfile + Room UserDao.
 */
public class AccountSettingsActivity extends AppCompatActivity {

    private ActivityAccountSettingsBinding binding;
    private AvatarUploadManager avatarUploadManager;
    @Nullable
    private String currentAvatarUrl;

    private final ActivityResultLauncher<android.content.Intent> cropAvatarLauncher =
            registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), result -> {
                if (result.getResultCode() == RESULT_OK && result.getData() != null) {
                    Uri cropped = result.getData().getParcelableExtra(
                            com.prosumerchat.app.ui.avatar.AvatarCropActivity.EXTRA_CROPPED_URI);
                    if (cropped != null) {
                        uploadSelectedAvatar(cropped);
                    }
                }
            });

    private final ActivityResultLauncher<PickVisualMediaRequest> pickAvatarLauncher =
            registerForActivityResult(new ActivityResultContracts.PickVisualMedia(), uri -> {
                if (uri != null) {
                    cropAvatarLauncher.launch(
                            com.prosumerchat.app.ui.avatar.AvatarCropActivity.createCropIntent(this, uri));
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
        binding.btnBackAccount.setOnClickListener(v -> finish());
        binding.btnCancelAccount.setOnClickListener(v -> finish());

        View.OnClickListener pickAvatarClick = v ->
                pickAvatarLauncher.launch(new PickVisualMediaRequest.Builder()
                        .setMediaType(ActivityResultContracts.PickVisualMedia.ImageOnly.INSTANCE)
                        .build());
        binding.btnChangeAvatar.setOnClickListener(pickAvatarClick);
        binding.btnCameraBadge.setOnClickListener(pickAvatarClick);
        binding.ivAccountAvatar.setOnClickListener(pickAvatarClick);

        binding.btnSaveAccount.setOnClickListener(v -> saveAccountProfile());
        binding.btnSaveHeader.setOnClickListener(v -> saveAccountProfile());

        binding.etAccountBio.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                updateBioCount(s != null ? s.length() : 0);
            }

            @Override
            public void afterTextChanged(Editable s) {
            }
        });
        updateBioCount(0);

        loadAccountProfile();
    }

    private void updateBioCount(int length) {
        if (binding != null) {
            binding.tvBioCount.setText(getString(R.string.otter_bio_counter_format, length));
        }
    }

    private void loadAccountProfile() {
        FirebaseUser user = FirebaseAuth.getInstance().getCurrentUser();
        if (user == null) {
            finish();
            return;
        }

        binding.etAccountUid.setText(user.getUid());
        binding.etAccountEmail.setText(user.getEmail() != null ? user.getEmail() : "");
        if (!TextUtils.isEmpty(user.getDisplayName())) {
            binding.etAccountDisplayName.setText(user.getDisplayName());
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
                        String phone = doc.getString("phoneNumber");
                        String bio = doc.getString("bio");
                        String avatarUrl = doc.getString("avatarUrl");
                        String email = doc.getString("email");

                        if (!TextUtils.isEmpty(name)) {
                            binding.etAccountDisplayName.setText(name);
                        }
                        if (!TextUtils.isEmpty(phone)) {
                            binding.etAccountPhone.setText(phone);
                        }
                        if (bio != null) {
                            binding.etAccountBio.setText(bio);
                        }
                        if (!TextUtils.isEmpty(email)) {
                            binding.etAccountEmail.setText(email);
                        }
                        if (!TextUtils.isEmpty(avatarUrl)) {
                            currentAvatarUrl = avatarUrl;
                            renderAvatar(avatarUrl);
                        } else if (user.getPhotoUrl() != null) {
                            String authAvatar = user.getPhotoUrl().toString();
                            currentAvatarUrl = authAvatar;
                            renderAvatar(authAvatar);
                            java.util.Map<String, Object> syncMap = new HashMap<>();
                            syncMap.put("avatarUrl", authAvatar);
                            FirebaseFirestore.getInstance()
                                    .collection(FirebaseAuthDataSource.COL_USERS)
                                    .document(user.getUid())
                                    .set(syncMap, SetOptions.merge());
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
            try {
                Bitmap square = com.prosumerchat.app.media.image.ImageCompressor
                        .decodeAndCropSquareAvatar(this, uri);

                avatarUploadManager.uploadCroppedAvatar(user.getUid(), square, new AvatarUploadManager.AvatarUploadCallback() {
                    @Override
                    public void onProgress(int percent) {
                        // Indeterminate bar hiển thị tiến trình
                    }

                    @Override
                    public void onSuccess(@NonNull String secureUrl, @NonNull String publicId) {
                        runOnUiThread(() -> {
                            if (isDestroyed()) {
                                // Đã rời màn trong lúc tải lên: vẫn lưu ảnh mới, không đụng giao diện
                                saveAvatarOnly(user, secureUrl);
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
        setLoading(true);

        Map<String, Object> updates = new HashMap<>();
        updates.put("displayName", displayName);
        updates.put("displayNameLower", displayName.toLowerCase(java.util.Locale.ROOT));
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
                                syncLocalUserEntity(user.getUid(), displayName, phone, bio, currentAvatarUrl);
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
                                     @NonNull String phone,
                                     @NonNull String bio,
                                     @Nullable String avatarUrl) {
        AppExecutors.getInstance().diskIO().execute(() -> {
            try {
                AppDatabase db = AppDatabase.getInstance(getApplicationContext());
                UserEntity existing = db.userDao().getUserByIdSync(uid);
                if (existing != null) {
                    existing.displayName = displayName;
                    existing.phoneNumber = phone;
                    existing.bio = bio;
                    if (avatarUrl != null) {
                        existing.avatarUrl = avatarUrl;
                    }
                    existing.updatedAt = System.currentTimeMillis();
                    db.userDao().insertOrUpdate(existing);
                }
            } catch (Exception ignored) {
                // Best-effort local sync
            }
        });
    }

    private static void saveAvatarOnly(@NonNull FirebaseUser user, @NonNull String avatarUrl) {
        java.util.Map<String, Object> updates = new HashMap<>();
        updates.put("avatarUrl", avatarUrl);
        updates.put("updatedAt", FieldValue.serverTimestamp());
        FirebaseFirestore.getInstance()
                .collection(FirebaseAuthDataSource.COL_USERS)
                .document(user.getUid())
                .set(updates, SetOptions.merge());
        user.updateProfile(new UserProfileChangeRequest.Builder().setPhotoUri(Uri.parse(avatarUrl)).build());
    }

    private void renderAvatar(@Nullable String avatarUrl) {
        if (binding == null || isDestroyed()) { // Glide ném lỗi nếu màn đã đóng
            return;
        }
        if (!TextUtils.isEmpty(avatarUrl)) {
            Glide.with(this)
                    .load(avatarUrl)
                    .placeholder(R.drawable.ic_person_placeholder)
                    .error(R.drawable.ic_person_placeholder)
                    .circleCrop()
                    .into(binding.ivAccountAvatar);
        } else {
            binding.ivAccountAvatar.setImageResource(R.drawable.ic_person_placeholder);
        }
    }

    private void setLoading(boolean loading) {
        if (binding == null) {
            return;
        }
        binding.progressAccount.setVisibility(loading ? View.VISIBLE : View.GONE);
        binding.btnSaveAccount.setEnabled(!loading);
        binding.btnSaveHeader.setEnabled(!loading);
        binding.btnChangeAvatar.setEnabled(!loading);
        binding.btnCameraBadge.setEnabled(!loading);
        binding.btnSaveAccount.setAlpha(loading ? 0.5f : 1.0f);
        binding.btnSaveHeader.setAlpha(loading ? 0.5f : 1.0f);
    }
}
