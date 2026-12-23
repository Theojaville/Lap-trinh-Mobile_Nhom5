package com.prosumerchat.app.media.cache;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.prosumerchat.app.data.local.room.AppDatabase;
import com.prosumerchat.app.data.local.room.dao.MediaCacheDao;
import com.prosumerchat.app.data.local.room.entity.MediaCacheEntity;
import com.prosumerchat.app.security.TinkPreferencesManager;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.List;

/**
 * Quản lý Bộ nhớ đệm Media 2 lớp theo SRS FR-05.04:
 * - Lớp 1 (media_pinned/): Tệp thuộc tab Công việc hoặc được ghim "Lưu để xem ngoại tuyến".
 * - Lớp 2 (media_lru/): Các tệp còn lại với hạn mức cấu hình 500MB / 1GB / 2GB.
 * - Dọn dẹp Lớp 2 đưa bộ nhớ đệm về 0 MB trong khi giữ nguyên dữ liệu trên Cloudinary & Lớp 1.
 */
public final class MediaCacheManager {
    private static final String PREF_LRU_LIMIT_BYTES = "media_lru_limit_bytes";

    public static final class StorageStats {
        public final long lruTotalBytes;
        public final long lruImageBytes;
        public final long lruFileBytes;
        public final long lruVoiceBytes;
        public final long pinnedTotalBytes;
        public final long lruLimitBytes;

        public StorageStats(long lruTotalBytes,
                            long lruImageBytes,
                            long lruFileBytes,
                            long lruVoiceBytes,
                            long pinnedTotalBytes,
                            long lruLimitBytes) {
            this.lruTotalBytes = lruTotalBytes;
            this.lruImageBytes = lruImageBytes;
            this.lruFileBytes = lruFileBytes;
            this.lruVoiceBytes = lruVoiceBytes;
            this.pinnedTotalBytes = pinnedTotalBytes;
            this.lruLimitBytes = lruLimitBytes;
        }
    }

    private final Context appContext;
    private volatile MediaCacheDao cacheDao;
    private final TinkPreferencesManager prefs;

    public MediaCacheManager(@NonNull Context context) {
        this.appContext = context.getApplicationContext();
        this.prefs = TinkPreferencesManager.getInstance(this.appContext);
    }

    @NonNull
    private MediaCacheDao cacheDao() {
        MediaCacheDao local = cacheDao;
        if (local == null) {
            synchronized (this) {
                local = cacheDao;
                if (local == null) {
                    local = AppDatabase.getInstance(appContext).mediaCacheDao();
                    cacheDao = local;
                }
            }
        }
        return local;
    }

    public long getLruLimitBytes() {
        long limit = prefs.getLongPlain(PREF_LRU_LIMIT_BYTES, MediaCachePolicy.LIMIT_500_MB);
        if (limit != MediaCachePolicy.LIMIT_500_MB
                && limit != MediaCachePolicy.LIMIT_1_GB
                && limit != MediaCachePolicy.LIMIT_2_GB) {
            return MediaCachePolicy.LIMIT_500_MB;
        }
        return limit;
    }

    public void setLruLimitBytes(long limitBytes) {
        prefs.putLongPlain(PREF_LRU_LIMIT_BYTES, limitBytes);
        enforceLruQuota();
    }

    @NonNull
    public File getLruCacheDir() {
        File dir = new File(appContext.getCacheDir(), "media_lru");
        if (!dir.exists()) {
            //noinspection ResultOfMethodCallIgnored
            dir.mkdirs();
        }
        return dir;
    }

    @NonNull
    public File getPinnedOfflineDir() {
        File dir = new File(appContext.getFilesDir(), "media_pinned");
        if (!dir.exists()) {
            //noinspection ResultOfMethodCallIgnored
            dir.mkdirs();
        }
        return dir;
    }

    /**
     * Đăng ký một tệp cục bộ vào hệ thống Cache 2 lớp và tự động cắt tỉa LRU nếu vượt hạn mức.
     */
    @NonNull
    public File storeInCache(@NonNull String cacheKey,
                             @Nullable String mediaId,
                             @NonNull String chatId,
                             @NonNull String mediaType,
                             @NonNull File sourceFile,
                             @NonNull String targetFileName,
                             boolean pinOffline) throws IOException {
        File targetDir = pinOffline ? getPinnedOfflineDir() : getLruCacheDir();
        File destFile = new File(targetDir, cacheKey + "_" + targetFileName);
        if (!sourceFile.getAbsolutePath().equals(destFile.getAbsolutePath())) {
            copyFile(sourceFile, destFile);
        }

        MediaCacheEntity entity = new MediaCacheEntity(
                cacheKey,
                mediaId,
                chatId,
                mediaType,
                destFile.getAbsolutePath(),
                destFile.length(),
                System.currentTimeMillis(),
                pinOffline
        );
        cacheDao().upsert(entity);

        if (!pinOffline) {
            enforceLruQuota();
        }
        return destFile;
    }

    /**
     * Lấy tệp từ cache nếu còn tồn tại (cập nhật lastAccessedAt cho LRU).
     * Nếu đã bị dọn khỏi Lớp 2, tự động tải lại từ Cloudinary (Zero File Loss).
     */
    @NonNull
    public File getOrDownloadBlocking(@NonNull String cacheKey,
                                      @Nullable String mediaId,
                                      @NonNull String chatId,
                                      @NonNull String mediaType,
                                      @NonNull String fileName,
                                      @Nullable String existingLocalPath,
                                      @Nullable String cloudinaryUrl,
                                      boolean isWorkTabChat) throws IOException {
        if (existingLocalPath != null && !existingLocalPath.isEmpty()) {
            File local = new File(existingLocalPath);
            if (local.exists() && local.length() > 0) {
                cacheDao().touchLastAccessed(cacheKey, System.currentTimeMillis());
                return local;
            }
        }

        MediaCacheEntity entry = cacheDao().getByKeySync(cacheKey);
        if (entry != null) {
            File cached = new File(entry.localPath);
            if (cached.exists() && cached.length() > 0) {
                cacheDao().touchLastAccessed(cacheKey, System.currentTimeMillis());
                return cached;
            } else {
                cacheDao().deleteByKey(cacheKey);
            }
        }

        if (cloudinaryUrl == null || cloudinaryUrl.isEmpty()) {
            throw new IOException("Không tìm thấy tệp cục bộ và chưa có URL Cloudinary");
        }

        File tempDownload = new File(getLruCacheDir(), "dl_" + cacheKey + "_" + fileName);
        try {
            downloadFromUrl(cloudinaryUrl, tempDownload);
            return storeInCache(cacheKey, mediaId, chatId, mediaType, tempDownload, fileName, isWorkTabChat);
        } finally {
            // Tệp tạm không nằm trong hạn mức LRU nên phải xoá, kể cả khi tải dở
            //noinspection ResultOfMethodCallIgnored
            tempDownload.delete();
        }
    }

    /**
     * Ghim hoặc bỏ ghim ngoại tuyến Lớp 1 cho 1 media (FR-05.04).
     */
    public boolean setPinnedOffline(@NonNull String cacheKey, boolean pin) throws IOException {
        MediaCacheEntity entry = cacheDao().getByKeySync(cacheKey);
        if (entry == null) {
            return false;
        }
        File current = new File(entry.localPath);
        if (!current.exists()) {
            return false;
        }
        File targetDir = pin ? getPinnedOfflineDir() : getLruCacheDir();
        File dest = new File(targetDir, current.getName());
        if (!current.getAbsolutePath().equals(dest.getAbsolutePath())) {
            copyFile(current, dest);
            //noinspection ResultOfMethodCallIgnored
            current.delete();
        }
        cacheDao().updatePinnedState(cacheKey, pin, dest.getAbsolutePath());
        if (!pin) {
            enforceLruQuota();
        }
        return true;
    }

    public void enforceLruQuota() {
        long limit = getLruLimitBytes();
        List<MediaCacheEntity> evictable = cacheDao().getEvictableLruEntriesAsc();
        List<MediaCacheEntity> toDelete = MediaCachePolicy.selectEntriesToEvict(evictable, limit);
        for (MediaCacheEntity victim : toDelete) {
            File f = new File(victim.localPath);
            if (f.exists()) {
                //noinspection ResultOfMethodCallIgnored
                f.delete();
            }
            cacheDao().deleteByKey(victim.cacheKey);
        }
    }

    /**
     * Đưa bộ nhớ đệm Lớp 2 về 0 MB (dữ liệu trên Cloudinary và Lớp 1 ghim ngoại tuyến vẫn an toàn 100%).
     */
    public void clearLruCacheToZero() {
        List<MediaCacheEntity> entries = cacheDao().getAllEvictableEntriesSync();
        for (MediaCacheEntity entry : entries) {
            File f = new File(entry.localPath);
            if (f.exists()) {
                //noinspection ResultOfMethodCallIgnored
                f.delete();
            }
        }
        cacheDao().deleteAllEvictable();

        // Quét sạch thư mục media_lru và thư mục ảnh nén tạm phòng sót tệp mồ côi
        deleteDirectoryContents(getLruCacheDir());
        deleteDirectoryContents(new File(appContext.getCacheDir(), "compressed_images"));
        deleteDirectoryContents(new File(appContext.getCacheDir(), "avatar_uploads"));
    }

    @NonNull
    public StorageStats computeStatsSync() {
        long totalLru = cacheDao().getTotalLruBytesSync();
        long imgLru = cacheDao().getLruBytesByTypeSync("IMAGE");
        long fileLru = cacheDao().getLruBytesByTypeSync("FILE");
        long voiceLru = cacheDao().getLruBytesByTypeSync("VOICE");
        long pinned = cacheDao().getTotalPinnedBytesSync();
        return new StorageStats(totalLru, imgLru, fileLru, voiceLru, pinned, getLruLimitBytes());
    }

    private static void deleteDirectoryContents(@NonNull File dir) {
        if (!dir.exists() || !dir.isDirectory()) {
            return;
        }
        File[] children = dir.listFiles();
        if (children != null) {
            for (File child : children) {
                if (child.isDirectory()) {
                    deleteDirectoryContents(child);
                }
                //noinspection ResultOfMethodCallIgnored
                child.delete();
            }
        }
    }

    private static void copyFile(@NonNull File src, @NonNull File dst) throws IOException {
        try (FileInputStream in = new FileInputStream(src);
             FileOutputStream out = new FileOutputStream(dst)) {
            byte[] buf = new byte[8192];
            int len;
            while ((len = in.read(buf)) > 0) {
                out.write(buf, 0, len);
            }
        }
    }

    private static void downloadFromUrl(@NonNull String urlStr, @NonNull File dest) throws IOException {
        HttpURLConnection conn = (HttpURLConnection) new URL(urlStr).openConnection();
        conn.setConnectTimeout(15000);
        conn.setReadTimeout(30000);
        conn.connect();
        if (conn.getResponseCode() >= 400) {
            throw new IOException("HTTP error " + conn.getResponseCode());
        }
        try (InputStream in = conn.getInputStream();
             FileOutputStream out = new FileOutputStream(dest)) {
            byte[] buf = new byte[8192];
            int len;
            while ((len = in.read(buf)) > 0) {
                out.write(buf, 0, len);
            }
        } finally {
            conn.disconnect();
        }
    }
}
