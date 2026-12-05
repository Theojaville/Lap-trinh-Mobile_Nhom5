package com.prosumerchat.app.outbox;

import androidx.annotation.NonNull;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

/**
 * Phát tiến trình upload % theo messageId cho UI (Vòng tròn tiến trình trên bong bóng Ảnh/File/Voice).
 */
public final class UploadProgressBus {
    private static volatile UploadProgressBus instance;
    private final MutableLiveData<Map<String, Integer>> progressMap = new MutableLiveData<>(Collections.emptyMap());
    private final Map<String, Integer> backing = new HashMap<>();

    private UploadProgressBus() {
    }

    @NonNull
    public static UploadProgressBus getInstance() {
        if (instance == null) {
            synchronized (UploadProgressBus.class) {
                if (instance == null) {
                    instance = new UploadProgressBus();
                }
            }
        }
        return instance;
    }

    public synchronized void postProgress(@NonNull String messageId, int percent) {
        int clamped = Math.max(0, Math.min(100, percent));
        backing.put(messageId, clamped);
        progressMap.postValue(new HashMap<>(backing));
    }

    public synchronized void clear(@NonNull String messageId) {
        if (backing.remove(messageId) != null) {
            progressMap.postValue(new HashMap<>(backing));
        }
    }

    @NonNull
    public LiveData<Map<String, Integer>> observeAllProgress() {
        return progressMap;
    }
}
