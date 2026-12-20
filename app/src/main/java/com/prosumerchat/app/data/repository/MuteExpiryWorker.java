package com.prosumerchat.app.data.repository;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.work.ExistingWorkPolicy;
import androidx.work.OneTimeWorkRequest;
import androidx.work.WorkManager;
import androidx.work.Worker;
import androidx.work.WorkerParameters;

import com.prosumerchat.app.data.local.room.AppDatabase;

import java.util.concurrent.TimeUnit;

/**
 * MuteExpiryWorker — Tự động bật lại thông báo cho các cuộc trò chuyện đã hết thời hạn tắt tiếng (1 giờ / 8 giờ).
 */
public class MuteExpiryWorker extends Worker {

    private static final String UNIQUE_WORK_PREFIX = "unmute_expiry_";

    public MuteExpiryWorker(@NonNull Context context, @NonNull WorkerParameters params) {
        super(context, params);
    }

    @NonNull
    @Override
    public Result doWork() {
        try {
            AppDatabase.getInstance(getApplicationContext())
                    .chatDao()
                    .unmuteExpiredChats(System.currentTimeMillis());
            return Result.success();
        } catch (Exception e) {
            return Result.retry();
        }
    }

    public static void schedule(@NonNull Context context, @NonNull String key, long delayMs) {
        if (delayMs <= 0L) {
            return;
        }
        OneTimeWorkRequest request = new OneTimeWorkRequest.Builder(MuteExpiryWorker.class)
                .setInitialDelay(delayMs, TimeUnit.MILLISECONDS)
                .build();
        WorkManager.getInstance(context.getApplicationContext())
                .enqueueUniqueWork(UNIQUE_WORK_PREFIX + key, ExistingWorkPolicy.REPLACE, request);
    }
}
