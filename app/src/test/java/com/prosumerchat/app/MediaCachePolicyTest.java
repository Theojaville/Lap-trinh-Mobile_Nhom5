package com.prosumerchat.app;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.prosumerchat.app.data.local.room.entity.MediaCacheEntity;
import com.prosumerchat.app.media.cache.MediaCachePolicy;

import org.junit.Test;

import java.util.Arrays;
import java.util.List;

public class MediaCachePolicyTest {

    @Test
    public void selectEntriesToEvict_evictsOldestLruAndProtectsPinnedLayer1() {
        MediaCacheEntity pinnedOldest = new MediaCacheEntity(
                "pinned_work_1", "h1", "work_chat", "FILE", "/pinned/1.pdf",
                400L * 1024 * 1024, 100L, true
        );
        MediaCacheEntity lruOldest = new MediaCacheEntity(
                "lru_1", "h2", "casual_chat", "IMAGE", "/lru/1.webp",
                300L * 1024 * 1024, 200L, false
        );
        MediaCacheEntity lruMiddle = new MediaCacheEntity(
                "lru_2", "h3", "casual_chat", "FILE", "/lru/2.pdf",
                250L * 1024 * 1024, 500L, false
        );
        MediaCacheEntity lruNewest = new MediaCacheEntity(
                "lru_3", "h4", "casual_chat", "VOICE", "/lru/3.m4a",
                150L * 1024 * 1024, 900L, false
        );

        // Tổng Lớp 2 = 700MB, hạn mức = 500MB -> cần xóa ít nhất lruOldest (300MB) để còn 400MB <= 500MB
        // Lớp 1 (pinnedOldest 400MB, access=100) TUYỆT ĐỐI KHÔNG BỊ XÓA
        List<MediaCacheEntity> evicted = MediaCachePolicy.selectEntriesToEvict(
                Arrays.asList(pinnedOldest, lruNewest, lruOldest, lruMiddle),
                MediaCachePolicy.LIMIT_500_MB
        );

        assertEquals(1, evicted.size());
        assertEquals("lru_1", evicted.get(0).cacheKey);
        assertFalse(evicted.contains(pinnedOldest));
    }

    @Test
    public void selectEntriesToEvict_underQuota_evictsNothing() {
        MediaCacheEntity lru1 = new MediaCacheEntity(
                "lru_1", "h1", "c1", "IMAGE", "/lru/1.webp",
                100L * 1024 * 1024, 100L, false
        );
        List<MediaCacheEntity> evicted = MediaCachePolicy.selectEntriesToEvict(
                Arrays.asList(lru1),
                MediaCachePolicy.LIMIT_500_MB
        );
        assertTrue(evicted.isEmpty());
    }
}
