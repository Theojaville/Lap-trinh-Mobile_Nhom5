package com.prosumerchat.app.media.image;

import android.content.Context;
import android.graphics.Bitmap;

import androidx.annotation.NonNull;

import com.prosumerchat.app.data.remote.CloudinaryConfig;
import com.prosumerchat.app.data.remote.CloudinaryUploadService;

import java.io.File;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Contract Upload Avatar do Dev D cung cấp cho Dev A (FR-01.03 & Tuần 2):
 * Chọn/cắt vuông Bitmap -> Nén WebP (512x512) -> Upload lên Cloudinary thư mục avatars/{uid}
 * -> Trả về secure_url để Dev A lưu vào Firestore /users/{uid}.
 */
public final class AvatarUploadManager {

    public interface AvatarUploadCallback {
        void onProgress(int percent);

        void onSuccess(@NonNull String secureUrl, @NonNull String publicId);

        void onError(@NonNull String errorMessage);
    }

    private final Context appContext;
    private final CloudinaryUploadService uploadService;
    private final ExecutorService executor = Executors.newSingleThreadExecutor();

    public AvatarUploadManager(@NonNull Context context) {
        this.appContext = context.getApplicationContext();
        this.uploadService = new CloudinaryUploadService(this.appContext);
    }

    public void uploadCroppedAvatar(@NonNull String uid,
                                    @NonNull Bitmap croppedSquareBitmap,
                                    @NonNull AvatarUploadCallback callback) {
        executor.execute(() -> {
            try {
                File webpAvatar = ImageCompressor.compressAvatarSquare(appContext, croppedSquareBitmap);
                String folder = CloudinaryConfig.FOLDER_AVATARS + "/" + uid;
                uploadService.uploadAsync(
                        webpAvatar,
                        folder,
                        CloudinaryConfig.RESOURCE_IMAGE,
                        new CloudinaryUploadService.UploadListener() {
                            @Override
                            public void onStarted(@NonNull String requestId) {
                            }

                            @Override
                            public void onProgress(int percent) {
                                callback.onProgress(percent);
                            }

                            @Override
                            public void onSuccess(@NonNull CloudinaryUploadService.UploadResult result) {
                                callback.onSuccess(result.secureUrl, result.publicId);
                            }

                            @Override
                            public void onError(@NonNull String errorMessage) {
                                callback.onError(errorMessage);
                            }
                        }
                );
            } catch (Exception e) {
                callback.onError("Lỗi xử lý ảnh đại diện: " + e.getMessage());
            }
        });
    }
}
