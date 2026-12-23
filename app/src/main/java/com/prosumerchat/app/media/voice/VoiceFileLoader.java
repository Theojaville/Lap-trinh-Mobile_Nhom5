package com.prosumerchat.app.media.voice;

import android.content.Context;
import android.os.SystemClock;
import android.util.Log;

import androidx.annotation.MainThread;
import androidx.annotation.NonNull;
import androidx.annotation.WorkerThread;

import com.prosumerchat.app.data.local.room.AppDatabase;
import com.prosumerchat.app.data.local.room.ChatEntity;
import com.prosumerchat.app.data.local.room.MessageEntity;
import com.prosumerchat.app.media.cache.MediaCacheManager;
import com.prosumerchat.app.util.AppExecutors;

import java.io.File;
import java.io.IOException;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Đưa tệp tin thoại về bộ nhớ đệm của máy: tải sẵn khi bong bóng hiện lên, hoặc tải ngay khi bấm phát.
 * Hai việc dùng luồng riêng để lượt bấm phát không phải xếp hàng sau các tệp đang tải sẵn.
 */
final class VoiceFileLoader {
    private static final String TAG = "VoiceFileLoader";
    /** Không dùng tên tệp do người gửi đặt làm đường dẫn trên máy. */
    private static final String CACHE_FILE_NAME = "voice.m4a";

    interface Callback {
        @MainThread
        void onReady(@NonNull File file);

        @MainThread
        void onError(@NonNull String message);
    }

    private final Context appContext;
    private final MediaCacheManager cacheManager;
    private final ExecutorService prefetchExecutor = Executors.newFixedThreadPool(2);
    private final ExecutorService playExecutor = Executors.newFixedThreadPool(2);
    /** Tin đang tải sẵn hoặc đã tải xong trong lần chạy này. */
    private final Set<String> prefetched = ConcurrentHashMap.newKeySet();
    private final Map<String, Long> failedAt = new ConcurrentHashMap<>();
    private final Map<String, Object> locks = new ConcurrentHashMap<>();

    VoiceFileLoader(@NonNull Context appContext) {
        this.appContext = appContext;
        this.cacheManager = new MediaCacheManager(appContext);
    }

    void prefetch(@NonNull MessageEntity message) {
        String messageId = message.getMessageId();
        if (!VoicePrefetchPolicy.shouldPrefetch(message.getType(), message.isRecalled(),
                message.getMediaUrl(), message.getFileSize())
                || !VoicePrefetchPolicy.canRetry(failedAt.get(messageId), SystemClock.elapsedRealtime())
                || !prefetched.add(messageId)) {
            return;
        }
        prefetchExecutor.execute(() -> {
            try {
                loadBlocking(messageId);
                failedAt.remove(messageId);
            } catch (Exception e) {
                Log.w(TAG, "prefetch failed: " + e.getClass().getSimpleName());
                failedAt.put(messageId, SystemClock.elapsedRealtime());
                prefetched.remove(messageId);
            }
        });
    }

    void load(@NonNull String messageId, @NonNull Callback callback) {
        playExecutor.execute(() -> {
            try {
                File file = loadBlocking(messageId);
                AppExecutors.getInstance().mainThread().execute(() -> callback.onReady(file));
            } catch (Exception e) {
                Log.w(TAG, "load failed: " + e.getClass().getSimpleName());
                String text = e.getMessage() != null ? e.getMessage() : "Playback error";
                AppExecutors.getInstance().mainThread().execute(() -> callback.onError(text));
            }
        });
    }

    /** Hai luồng cùng cần một tin thì luồng sau chờ rồi dùng lại tệp vừa tải. */
    @NonNull
    @WorkerThread
    private File loadBlocking(@NonNull String messageId) throws IOException {
        synchronized (locks.computeIfAbsent(messageId, id -> new Object())) {
            AppDatabase db = AppDatabase.getInstance(appContext);
            MessageEntity message = db.messageDao().getMessageByIdSync(messageId);
            if (message == null || message.isRecalled()) {
                throw new IOException("Voice message is no longer available");
            }
            ChatEntity chat = db.chatDao().getChatByIdSync(message.getChatId());
            File file = cacheManager.getOrDownloadBlocking(
                    messageId,
                    message.getMediaId(),
                    message.getChatId(),
                    "VOICE",
                    CACHE_FILE_NAME,
                    message.getLocalCachePath(),
                    message.getMediaUrl(),
                    chat != null && chat.isWorkTab()
            );
            String path = file.getAbsolutePath();
            if (!path.equals(message.getLocalCachePath())) {
                db.messageDao().updateLocalCachePath(messageId, path);
            }
            return file;
        }
    }
}
