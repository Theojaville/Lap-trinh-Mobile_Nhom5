package com.prosumerchat.app.ui.avatar;

import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.PickVisualMediaRequest;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;

import com.prosumerchat.app.databinding.ActivityAvatarCropBinding;
import com.prosumerchat.app.media.image.AvatarUploadManager;
import com.prosumerchat.app.ui.hub.DevDHubActivity;

import java.io.InputStream;

/**
 * Màn hình cắt vuông 1:1 và Upload Avatar lên Cloudinary (avatars/{uid}) cung cấp cho Dev A (FR-01.03).
 * Khi thành công trả về Intent RESULT_OK kèm EXTRA_AVATAR_URL để MyProfileFragment của Dev A cập nhật Firestore.
 */
public class AvatarCropActivity extends AppCompatActivity {
    public static final String EXTRA_UID = "extra_uid";
    public static final String EXTRA_AVATAR_URL = "extra_avatar_url";

    private ActivityAvatarCropBinding binding;
    private AvatarUploadManager avatarUploadManager;
    private Bitmap loadedBitmap;
    private String uid;

    private final ActivityResultLauncher<PickVisualMediaRequest> pickAvatarLauncher =
            registerForActivityResult(
                    new ActivityResultContracts.PickVisualMedia(),
                    uri -> {
                        if (uri != null) {
                            loadSelectedBitmap(uri);
                        }
                    }
            );

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        binding = ActivityAvatarCropBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        uid = getIntent().getStringExtra(EXTRA_UID);
        if (uid == null || uid.isEmpty()) {
            uid = DevDHubActivity.DEMO_UID;
        }

        avatarUploadManager = new AvatarUploadManager(this);
        binding.toolbar.setNavigationOnClickListener(v -> finish());

        binding.btnPickAvatar.setOnClickListener(v ->
                pickAvatarLauncher.launch(new PickVisualMediaRequest.Builder()
                        .setMediaType(ActivityResultContracts.PickVisualMedia.ImageOnly.INSTANCE)
                        .build())
        );

        binding.btnCropAndUploadAvatar.setOnClickListener(v -> cropAndUpload());
    }

    private void loadSelectedBitmap(@NonNull Uri uri) {
        try (InputStream is = getContentResolver().openInputStream(uri)) {
            if (is == null) return;
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inSampleSize = 2;
            Bitmap bmp = BitmapFactory.decodeStream(is, null, opts);
            if (bmp != null) {
                loadedBitmap = bmp;
                binding.ivAvatarSource.setImageBitmap(bmp);
                binding.btnCropAndUploadAvatar.setEnabled(true);
            }
        } catch (Exception e) {
            Toast.makeText(this, "Không thể mở ảnh: " + e.getMessage(), Toast.LENGTH_SHORT).show();
        }
    }

    private void cropAndUpload() {
        if (loadedBitmap == null) {
            return;
        }
        Bitmap square = centerCropSquare(loadedBitmap);
        binding.progressAvatarUpload.setVisibility(View.VISIBLE);
        binding.progressAvatarUpload.setProgressCompat(0, false);
        binding.btnCropAndUploadAvatar.setEnabled(false);

        avatarUploadManager.uploadCroppedAvatar(uid, square, new AvatarUploadManager.AvatarUploadCallback() {
            @Override
            public void onProgress(int percent) {
                runOnUiThread(() -> binding.progressAvatarUpload.setProgressCompat(percent, true));
            }

            @Override
            public void onSuccess(@NonNull String secureUrl, @NonNull String publicId) {
                runOnUiThread(() -> {
                    binding.progressAvatarUpload.setVisibility(View.GONE);
                    binding.btnCropAndUploadAvatar.setEnabled(true);
                    binding.tvAvatarUploadResult.setText("Upload thành công:\n" + secureUrl);

                    Intent data = new Intent();
                    data.putExtra(EXTRA_AVATAR_URL, secureUrl);
                    setResult(RESULT_OK, data);
                    Toast.makeText(AvatarCropActivity.this, "Đã cập nhật Avatar Cloudinary", Toast.LENGTH_SHORT).show();
                });
            }

            @Override
            public void onError(@NonNull String errorMessage) {
                runOnUiThread(() -> {
                    binding.progressAvatarUpload.setVisibility(View.GONE);
                    binding.btnCropAndUploadAvatar.setEnabled(true);
                    binding.tvAvatarUploadResult.setText("Lỗi upload: " + errorMessage);
                });
            }
        });
    }

    @NonNull
    private static Bitmap centerCropSquare(@NonNull Bitmap src) {
        int size = Math.min(src.getWidth(), src.getHeight());
        int x = (src.getWidth() - size) / 2;
        int y = (src.getHeight() - size) / 2;
        return Bitmap.createBitmap(src, x, y, size, size);
    }
}
