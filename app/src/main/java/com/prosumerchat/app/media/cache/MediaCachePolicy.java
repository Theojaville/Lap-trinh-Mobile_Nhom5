package com.prosumerchat.app.media.cache;

import androidx.annotation.NonNull;

import com.prosumerchat.app.data.local.room.entity.MediaCacheEntity;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Logic thuần Java cho Bộ nhớ đệm 2 lớp & Thuật toán LRU (FR-05.04):
 * - Hạn mức cấu hình được: 500MB (mặc định), 1GB, 2GB.
 * - Lớp 1 (isPinnedOffline = true): Không bao giờ bị chọn để dọn tự động.
 * - Lớp 2 (isPinnedOffline = false): Loại bỏ các mục có lastAccessedAt cũ nhất trước cho tới khi <= limitBytes.
 */
public final class MediaCachePolicy {
    public static final long LIMIT_500_MB = 500L * 1024L * 1024L;
    public static final long LIMIT_1_GB = 1024L * 1024L * 1024L;
    public static final long LIMIT_2_GB = 2048L * 1024L * 1024L;

    private MediaCachePolicy() {
    }

    /**
     * Trả về danh sách các entry Lớp 2 cần xóa để đưa tổng dung lượng Lớp 2 về <= limitBytes.
     * Bỏ qua tuyệt đối mọi entry có isPinnedOffline = true (Lớp 1).
     */
    @NonNull
    public static List<MediaCacheEntity> selectEntriesToEvict(@NonNull List<MediaCacheEntity> allEntries,
                                                              long limitBytes) {
        List<MediaCacheEntity> evictable = new ArrayList<>();
        long totalLruBytes = 0L;

        for (MediaCacheEntity entry : allEntries) {
            if (!entry.isPinnedOffline) {
                evictable.add(entry);
                totalLruBytes += Math.max(0L, entry.fileSize);
            }
        }

        List<MediaCacheEntity> toDelete = new ArrayList<>();
        if (totalLruBytes <= limitBytes) {
            return toDelete;
        }

        // Sắp xếp theo thời gian truy cập gần nhất tăng dần (cũ nhất xóa trước)
        evictable.sort(Comparator.comparingLong(e -> e.lastAccessedAt));

        for (MediaCacheEntity candidate : evictable) {
            if (totalLruBytes <= limitBytes) {
                break;
            }
            toDelete.add(candidate);
            totalLruBytes -= Math.max(0L, candidate.fileSize);
        }
        return toDelete;
    }

    @NonNull
    public static String formatBytesReadable(long bytes) {
        if (bytes <= 0) {
            return "0 MB";
        }
        double kb = bytes / 1024.0;
        if (kb < 1024.0) {
            return String.format(java.util.Locale.US, "%.1f KB", kb);
        }
        double mb = kb / 1024.0;
        if (mb < 1024.0) {
            return String.format(java.util.Locale.US, "%.2f MB", mb);
        }
        double gb = mb / 1024.0;
        return String.format(java.util.Locale.US, "%.2f GB", gb);
    }
}
