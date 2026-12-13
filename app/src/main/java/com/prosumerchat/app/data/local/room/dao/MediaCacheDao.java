package com.prosumerchat.app.data.local.room.dao;

import androidx.annotation.NonNull;
import androidx.lifecycle.LiveData;
import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;

import com.prosumerchat.app.data.local.room.entity.MediaCacheEntity;

import java.util.List;

@Dao
public interface MediaCacheDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    void upsert(@NonNull MediaCacheEntity entity);

    @Query("SELECT * FROM media_cache WHERE cacheKey = :cacheKey LIMIT 1")
    MediaCacheEntity getByKeySync(@NonNull String cacheKey);

    @Query("UPDATE media_cache SET lastAccessedAt = :timestamp WHERE cacheKey = :cacheKey")
    void touchLastAccessed(@NonNull String cacheKey, long timestamp);

    @Query("UPDATE media_cache SET isPinnedOffline = :pinned, localPath = :newLocalPath WHERE cacheKey = :cacheKey")
    void updatePinnedState(@NonNull String cacheKey, boolean pinned, @NonNull String newLocalPath);

    @Query("SELECT * FROM media_cache WHERE isPinnedOffline = 0 ORDER BY lastAccessedAt ASC")
    List<MediaCacheEntity> getEvictableLruEntriesAsc();

    @Query("SELECT * FROM media_cache WHERE isPinnedOffline = 0")
    List<MediaCacheEntity> getAllEvictableEntriesSync();

    @Query("SELECT * FROM media_cache ORDER BY lastAccessedAt DESC")
    LiveData<List<MediaCacheEntity>> observeAllEntries();

    @Query("SELECT COALESCE(SUM(fileSize), 0) FROM media_cache WHERE isPinnedOffline = 0")
    long getTotalLruBytesSync();

    @Query("SELECT COALESCE(SUM(fileSize), 0) FROM media_cache WHERE isPinnedOffline = 1")
    long getTotalPinnedBytesSync();

    @Query("SELECT COALESCE(SUM(fileSize), 0) FROM media_cache WHERE isPinnedOffline = 0 AND mediaType = :mediaType")
    long getLruBytesByTypeSync(@NonNull String mediaType);

    @Query("DELETE FROM media_cache WHERE cacheKey = :cacheKey")
    void deleteByKey(@NonNull String cacheKey);

    @Query("DELETE FROM media_cache WHERE isPinnedOffline = 0")
    void deleteAllEvictable();
}
