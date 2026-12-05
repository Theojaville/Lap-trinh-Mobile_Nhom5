package com.prosumerchat.app.data.remote;

import androidx.annotation.NonNull;

import com.prosumerchat.app.BuildConfig;

/**
 * Cấu hình Cloudinary Free Tier (0 đồng, không cần thẻ Visa) sử dụng Unsigned Upload Preset.
 * Tuyệt đối KHÔNG chứa api_secret trong mã nguồn APK (SRS mục 2.2 & 8.2).
 */
public final class CloudinaryConfig {
    public static final long MAX_FREE_TIER_FILE_BYTES = 10L * 1024L * 1024L; // 10 MB
    public static final int MAX_IMAGES_PER_SELECTION = 10;

    public static final String FOLDER_AVATARS = "avatars";
    public static final String FOLDER_CHAT_MEDIA = "chat_media";

    public static final String RESOURCE_IMAGE = "image";
    public static final String RESOURCE_RAW = "raw";
    public static final String RESOURCE_VIDEO = "video"; // Chuẩn Cloudinary cho audio .m4a

    private CloudinaryConfig() {
    }

    @NonNull
    public static String getCloudName() {
        return BuildConfig.CLOUDINARY_CLOUD_NAME;
    }

    @NonNull
    public static String getUploadPreset() {
        return BuildConfig.CLOUDINARY_UPLOAD_PRESET;
    }

    public static boolean isConfigured() {
        String name = getCloudName();
        String preset = getUploadPreset();
        return name != null && !name.trim().isEmpty()
                && !"YOUR_CLOUDINARY_CLOUD_NAME".equals(name.trim())
                && preset != null && !preset.trim().isEmpty();
    }
}
