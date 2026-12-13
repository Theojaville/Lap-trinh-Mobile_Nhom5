package com.prosumerchat.app.data.remote;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.cloudinary.android.MediaManager;
import com.cloudinary.android.callback.ErrorInfo;
import com.cloudinary.android.callback.UploadCallback;

import java.io.File;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Service tải ảnh WebP, tài liệu (PDF/DOCX/XLSX/PPTX/ZIP) và Voice Note (.m4a)
 * lên Cloudinary bằng Unsigned Upload Preset kèm tiến trình %.
 */
public final class CloudinaryUploadService {
    private static volatile boolean initialized = false;

    public interface UploadListener {
        void onStarted(@NonNull String requestId);

        void onProgress(int percent);

        void onSuccess(@NonNull UploadResult result);

        void onError(@NonNull String errorMessage);
    }

    public static final class UploadResult {
        @NonNull
        public final String publicId;
        @NonNull
        public final String secureUrl;
        public final long bytes;

        public UploadResult(@NonNull String publicId, @NonNull String secureUrl, long bytes) {
            this.publicId = publicId;
            this.secureUrl = secureUrl;
            this.bytes = bytes;
        }
    }

    private final Context appContext;

    public CloudinaryUploadService(@NonNull Context context) {
        this.appContext = context.getApplicationContext();
        ensureInitialized(this.appContext);
    }

    public static void ensureInitialized(@NonNull Context context) {
        if (!initialized) {
            synchronized (CloudinaryUploadService.class) {
                if (!initialized) {
                    if (CloudinaryConfig.isConfigured()) {
                        Map<String, Object> config = new HashMap<>();
                        config.put("cloud_name", CloudinaryConfig.getCloudName());
                        config.put("secure", true);
                        MediaManager.init(context.getApplicationContext(), config);
                    }
                    initialized = true;
                }
            }
        }
    }

    @Nullable
    public String uploadAsync(@NonNull File file,
                              @NonNull String folder,
                              @NonNull String resourceType,
                              @NonNull UploadListener listener) {
        if (!CloudinaryConfig.isConfigured()) {
            listener.onError("Chưa cấu hình CLOUDINARY_CLOUD_NAME trong local.properties");
            return null;
        }
        if (!file.exists() || !file.isFile()) {
            listener.onError("Tệp cục bộ không tồn tại: " + file.getName());
            return null;
        }
        if (file.length() > CloudinaryConfig.MAX_FREE_TIER_FILE_BYTES) {
            listener.onError("Tệp vượt quá giới hạn 10MB của Cloudinary Free Tier");
            return null;
        }

        ensureInitialized(appContext);

        return MediaManager.get()
                .upload(file.getAbsolutePath())
                .unsigned(CloudinaryConfig.getUploadPreset())
                .option("folder", folder)
                .option("resource_type", resourceType)
                .callback(new UploadCallback() {
                    @Override
                    public void onStart(String requestId) {
                        listener.onStarted(requestId);
                    }

                    @Override
                    public void onProgress(String requestId, long bytes, long totalBytes) {
                        if (totalBytes > 0) {
                            int percent = (int) Math.min(100L, Math.max(0L, (bytes * 100L) / totalBytes));
                            listener.onProgress(percent);
                        }
                    }

                    @Override
                    public void onSuccess(String requestId, Map resultData) {
                        String publicId = resultData != null && resultData.get("public_id") != null
                                ? String.valueOf(resultData.get("public_id"))
                                : "";
                        String secureUrl = resultData != null && resultData.get("secure_url") != null
                                ? String.valueOf(resultData.get("secure_url"))
                                : "";
                        long uploadedBytes = file.length();
                        if (resultData != null && resultData.get("bytes") instanceof Number) {
                            uploadedBytes = ((Number) resultData.get("bytes")).longValue();
                        }
                        if (secureUrl.isEmpty() || !secureUrl.startsWith("https://res.cloudinary.com/")) {
                            listener.onError("URL trả về từ Cloudinary không hợp lệ");
                            return;
                        }
                        listener.onProgress(100);
                        listener.onSuccess(new UploadResult(publicId, secureUrl, uploadedBytes));
                    }

                    @Override
                    public void onError(String requestId, ErrorInfo error) {
                        String msg = error != null && error.getDescription() != null
                                ? error.getDescription()
                                : "Lỗi upload Cloudinary không xác định";
                        listener.onError(msg);
                    }

                    @Override
                    public void onReschedule(String requestId, ErrorInfo error) {
                        String msg = error != null && error.getDescription() != null
                                ? error.getDescription()
                                : "Tạm hoãn upload do mất kết nối";
                        listener.onError(msg);
                    }
                })
                .dispatch();
    }

    /**
     * Upload đồng bộ dùng cho WorkManager (OutboxSyncWorker) để chạy tuần tự theo localSeq.
     */
    @NonNull
    public UploadResult uploadBlocking(@NonNull File file,
                                       @NonNull String folder,
                                       @NonNull String resourceType,
                                       @Nullable ProgressCallback progressCallback) throws Exception {
        CountDownLatch latch = new CountDownLatch(1);
        AtomicReference<UploadResult> resultRef = new AtomicReference<>();
        AtomicReference<String> errorRef = new AtomicReference<>();

        uploadAsync(file, folder, resourceType, new UploadListener() {
            @Override
            public void onStarted(@NonNull String requestId) {
            }

            @Override
            public void onProgress(int percent) {
                if (progressCallback != null) {
                    progressCallback.onProgress(percent);
                }
            }

            @Override
            public void onSuccess(@NonNull UploadResult result) {
                resultRef.set(result);
                latch.countDown();
            }

            @Override
            public void onError(@NonNull String errorMessage) {
                errorRef.set(errorMessage);
                latch.countDown();
            }
        });

        boolean completed = latch.await(120, TimeUnit.SECONDS);
        if (!completed) {
            throw new IllegalStateException("Upload Cloudinary quá thời gian chờ (120s)");
        }
        if (errorRef.get() != null) {
            throw new IllegalStateException(errorRef.get());
        }
        UploadResult result = resultRef.get();
        if (result == null) {
            throw new IllegalStateException("Không nhận được kết quả upload Cloudinary");
        }
        return result;
    }

    public interface ProgressCallback {
        void onProgress(int percent);
    }
}
