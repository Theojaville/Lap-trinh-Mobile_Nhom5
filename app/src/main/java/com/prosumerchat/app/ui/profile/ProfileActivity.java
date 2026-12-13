package com.prosumerchat.app.ui.profile;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.View;
import android.view.ViewGroup;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.PickVisualMediaRequest;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.ColorInt;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.PopupMenu;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.bumptech.glide.Glide;
import com.google.android.material.color.MaterialColors;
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
import com.prosumerchat.app.databinding.ActivityProfileBinding;
import com.prosumerchat.app.media.image.AvatarUploadManager;
import com.prosumerchat.app.security.SecureModeStore;
import com.prosumerchat.app.security.SecureScreenHelper;
import com.prosumerchat.app.ui.friends.FriendsActivity;
import com.prosumerchat.app.ui.settings.AccountSettingsActivity;
import com.prosumerchat.app.ui.settings.SettingsActivity;
import com.prosumerchat.app.util.AppExecutors;
import com.prosumerchat.app.util.PresenceUiFormatter;

import java.io.InputStream;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * ProfileActivity — Màn hình Hồ sơ cá nhân của người dùng hiện tại:
 * - Header: icon QR/menu nhanh (trái), icon "..." (phải), Avatar tròn lớn (chữ cái đầu trên nền gradient nếu chưa có ảnh),
 *   tên hiển thị, và trạng thái Online / Last seen realtime từ PresenceRepository.
 * - Hàng 3 nút thao tác nhanh: Đặt ảnh, Sửa thông tin, Cài đặt.
 * - Khối thông tin liên hệ (Di động / Email / @username).
 * - Tab pill chuyển đổi Bài đăng / Bài đã lưu trữ kèm empty state.
 * - Nút nổi dạng pill "Thêm tin" ở đáy màn hình.
 */
public class ProfileActivity extends AppCompatActivity {

    private static final int TAB_POSTS = 0;
    private static final int TAB_ARCHIVED = 1;

    private static final int[][] AVATAR_GRADIENT_PAIRS = {
            {R.color.profile_grad_0_start, R.color.profile_grad_0_end},
            {R.color.profile_grad_1_start, R.color.profile_grad_1_end},
            {R.color.profile_grad_2_start, R.color.profile_grad_2_end},
            {R.color.profile_grad_3_start, R.color.profile_grad_3_end},
            {R.color.profile_grad_4_start, R.color.profile_grad_4_end}
    };

    private ActivityProfileBinding binding;
    private AvatarUploadManager avatarUploadManager;
    private int selectedTab = TAB_POSTS;
    private int baseFabBottomMargin = 0;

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

    private final ActivityResultLauncher<PickVisualMediaRequest> pickStoryMediaLauncher =
            registerForActivityResult(new ActivityResultContracts.PickVisualMedia(), uri -> {
                if (uri != null && binding != null) {
                    Snackbar.make(binding.getRoot(), R.string.profile_story_placeholder_toast, Snackbar.LENGTH_SHORT).show();
                }
            });

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        binding = ActivityProfileBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        ViewGroup.MarginLayoutParams fabLp = (ViewGroup.MarginLayoutParams) binding.fabAddStory.getLayoutParams();
        baseFabBottomMargin = fabLp.bottomMargin;

        ViewCompat.setOnApplyWindowInsetsListener(binding.rootProfile, (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            binding.scrollProfile.setPadding(
                    systemBars.left,
                    systemBars.top,
                    systemBars.right,
                    systemBars.bottom + Math.round(96 * getResources().getDisplayMetrics().density)
            );
            ViewGroup.MarginLayoutParams lp = (ViewGroup.MarginLayoutParams) binding.fabAddStory.getLayoutParams();
            lp.bottomMargin = baseFabBottomMargin + systemBars.bottom;
            binding.fabAddStory.setLayoutParams(lp);
            return insets;
        });

        avatarUploadManager = new AvatarUploadManager(this);

        setupHeaderActions();
        setupQuickActions();
        setupSegmentedTabs();
        setupStoryFab();
        observeUserPresence();
    }

    @Override
    protected void onResume() {
        super.onResume();
        SecureScreenHelper.applySecureMode(this, SecureModeStore.getInstance(this).isGlobalSecureMode());
        loadProfileData();
    }

    private void setupHeaderActions() {
        binding.btnQuickMenu.setOnClickListener(v -> showQuickQrDialog());
        binding.btnMoreOptions.setOnClickListener(this::showMoreOptionsMenu);
        binding.containerAvatar.setOnClickListener(v -> openAvatarPicker());
    }

    private void setupQuickActions() {
        binding.actionSetPhoto.setOnClickListener(v -> openAvatarPicker());
        binding.actionEditInfo.setOnClickListener(v ->
                startActivity(new Intent(this, AccountSettingsActivity.class))
        );
        binding.actionOpenSettings.setOnClickListener(v ->
                startActivity(new Intent(this, SettingsActivity.class))
        );
    }

    private void setupSegmentedTabs() {
        binding.tabPosts.setOnClickListener(v -> selectTab(TAB_POSTS));
        binding.tabArchived.setOnClickListener(v -> selectTab(TAB_ARCHIVED));
        selectTab(TAB_POSTS);
    }

    private void setupStoryFab() {
        binding.fabAddStory.setOnClickListener(v ->
                pickStoryMediaLauncher.launch(new PickVisualMediaRequest.Builder()
                        .setMediaType(ActivityResultContracts.PickVisualMedia.ImageAndVideo.INSTANCE)
                        .build())
        );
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
            String formatted = PresenceUiFormatter.formatPresenceText(this, presence);
            boolean online = presence == null || presence.isOnline();
            binding.tvProfileStatus.setText(
                    !TextUtils.isEmpty(formatted) ? formatted : getString(R.string.presence_online)
            );
            @ColorInt int statusColor = MaterialColors.getColor(
                    binding.tvProfileStatus,
                    online
                            ? androidx.appcompat.R.attr.colorPrimary
                            : com.google.android.material.R.attr.colorOnSurfaceVariant
            );
            binding.tvProfileStatus.setTextColor(statusColor);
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

        bindProfileUi(fallbackName, fallbackPhone, fallbackEmail, currentUsername, fallbackAvatar);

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
                    String avatarUrl = doc.getString("avatarUrl");

                    bindProfileUi(
                            !TextUtils.isEmpty(name) ? name : fallbackName,
                            !TextUtils.isEmpty(phone) ? phone : fallbackPhone,
                            !TextUtils.isEmpty(email) ? email : fallbackEmail,
                            username,
                            !TextUtils.isEmpty(avatarUrl) ? avatarUrl : fallbackAvatar
                    );
                });
    }

    private void bindProfileUi(@NonNull String displayName,
                               @Nullable String phone,
                               @Nullable String email,
                               @Nullable String username,
                               @Nullable String avatarUrl) {
        if (binding == null) {
            return;
        }
        currentDisplayName = displayName;
        currentUsername = username;
        currentAvatarUrl = avatarUrl;

        binding.tvProfileName.setText(displayName);
        renderAvatar(displayName, avatarUrl);

        boolean hasPhone = !TextUtils.isEmpty(phone);
        boolean hasEmail = !TextUtils.isEmpty(email);

        if (hasPhone) {
            binding.rowContactPhone.setVisibility(View.VISIBLE);
            binding.tvContactPhone.setText(phone);
        } else {
            binding.rowContactPhone.setVisibility(hasEmail ? View.GONE : View.VISIBLE);
            binding.tvContactPhone.setText(R.string.profile_contact_not_set);
        }

        if (hasEmail) {
            binding.rowContactEmail.setVisibility(View.VISIBLE);
            binding.tvContactEmail.setText(email);
        } else {
            binding.rowContactEmail.setVisibility(View.GONE);
        }
        binding.dividerPhoneEmail.setVisibility(
                binding.rowContactPhone.getVisibility() == View.VISIBLE
                        && binding.rowContactEmail.getVisibility() == View.VISIBLE
                        ? View.VISIBLE : View.GONE
        );

        if (!TextUtils.isEmpty(username)) {
            binding.dividerEmailUsername.setVisibility(View.VISIBLE);
            binding.rowContactUsername.setVisibility(View.VISIBLE);
            binding.tvContactUsername.setText(username.startsWith("@") ? username : ("@" + username));
        } else {
            binding.dividerEmailUsername.setVisibility(View.GONE);
            binding.rowContactUsername.setVisibility(View.GONE);
        }
    }

    private void renderAvatar(@NonNull String displayName, @Nullable String avatarUrl) {
        if (binding == null) {
            return;
        }
        // Luôn chuẩn bị nền gradient theo user để hiển thị tức thì hoặc fallback
        String seed = !TextUtils.isEmpty(currentUid) ? currentUid : displayName;
        int paletteIndex = Math.abs(seed.hashCode()) % AVATAR_GRADIENT_PAIRS.length;
        int startColor = ContextCompat.getColor(this, AVATAR_GRADIENT_PAIRS[paletteIndex][0]);
        int endColor = ContextCompat.getColor(this, AVATAR_GRADIENT_PAIRS[paletteIndex][1]);

        GradientDrawable gradient = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                new int[]{startColor, endColor}
        );
        gradient.setShape(GradientDrawable.OVAL);
        binding.tvAvatarInitials.setBackground(gradient);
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

    private void selectTab(int tab) {
        selectedTab = tab;
        boolean postsActive = tab == TAB_POSTS;

        @ColorInt int activeBg = MaterialColors.getColor(
                binding.rootProfile, com.google.android.material.R.attr.colorPrimaryContainer);
        @ColorInt int activeFg = MaterialColors.getColor(
                binding.rootProfile, com.google.android.material.R.attr.colorOnPrimaryContainer);
        @ColorInt int inactiveFg = MaterialColors.getColor(
                binding.rootProfile, com.google.android.material.R.attr.colorOnSurfaceVariant);

        if (postsActive) {
            binding.tabPosts.setBackgroundResource(R.drawable.bg_profile_pill);
            ViewCompat.setBackgroundTintList(binding.tabPosts, ColorStateList.valueOf(activeBg));
            binding.tabPosts.setTextColor(activeFg);
            binding.tabPosts.setTypeface(null, Typeface.BOLD);

            binding.tabArchived.setBackground(null);
            binding.tabArchived.setTextColor(inactiveFg);
            binding.tabArchived.setTypeface(null, Typeface.NORMAL);

            binding.ivEmptyTabIcon.setImageResource(R.drawable.ic_photo_library);
            binding.tvEmptyTabTitle.setText(R.string.profile_empty_posts_title);
            binding.tvEmptyTabSubtitle.setText(R.string.profile_empty_posts_subtitle);
        } else {
            binding.tabArchived.setBackgroundResource(R.drawable.bg_profile_pill);
            ViewCompat.setBackgroundTintList(binding.tabArchived, ColorStateList.valueOf(activeBg));
            binding.tabArchived.setTextColor(activeFg);
            binding.tabArchived.setTypeface(null, Typeface.BOLD);

            binding.tabPosts.setBackground(null);
            binding.tabPosts.setTextColor(inactiveFg);
            binding.tabPosts.setTypeface(null, Typeface.NORMAL);

            binding.ivEmptyTabIcon.setImageResource(R.drawable.ic_archive);
            binding.tvEmptyTabTitle.setText(R.string.profile_empty_archived_title);
            binding.tvEmptyTabSubtitle.setText(R.string.profile_empty_archived_subtitle);
        }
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
                        // Hiển thị progress indeterminate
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
        popup.getMenu().add(0, 1, 0, R.string.profile_menu_share);
        popup.getMenu().add(0, 2, 1, R.string.profile_menu_copy_uid);
        popup.getMenu().add(0, 3, 2, R.string.profile_menu_block_list);
        popup.getMenu().add(0, 4, 3, R.string.profile_menu_report);
        popup.setOnMenuItemClickListener(item -> {
            int id = item.getItemId();
            if (id == 1) {
                shareProfile();
                return true;
            }
            if (id == 2) {
                copyUidToClipboard();
                return true;
            }
            if (id == 3) {
                Intent intent = new Intent(this, FriendsActivity.class);
                intent.putExtra(FriendsActivity.EXTRA_INITIAL_TAB, FriendsActivity.TAB_BLOCKED);
                startActivity(intent);
                return true;
            }
            if (id == 4) {
                Snackbar.make(binding.getRoot(), R.string.profile_report_placeholder_toast, Snackbar.LENGTH_SHORT).show();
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
}
