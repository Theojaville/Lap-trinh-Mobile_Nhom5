package com.prosumerchat.app.task;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.work.Constraints;
import androidx.work.ExistingPeriodicWorkPolicy;
import androidx.work.NetworkType;
import androidx.work.PeriodicWorkRequest;
import androidx.work.WorkManager;
import androidx.work.Worker;
import androidx.work.WorkerParameters;

import com.prosumerchat.app.data.repository.TaskRepository;

import java.util.concurrent.TimeUnit;

/**
 * Thẻ 7 — Không có server push cho đổi trạng thái: khi app tắt, 15 phút / lần đọc các thẻ mình liên quan
 * đổi từ lần kiểm tra trước và báo thông báo (trễ tối đa ~15 phút). Không dùng Cloud Functions.
 */
public class TaskSyncWorker extends Worker {

    private static final String TAG = "TaskSyncWorker";
    private static final String UNIQUE_NAME = "task_sync_periodic";
    private static final String PREFS = "task_sync";
    private static final String KEY_LAST_CHECK = "last_check_ms";
    /** Lùi mốc một chút để không lọt thay đổi ghi đúng lúc kiểm tra. */
    private static final long OVERLAP_MS = 2L * TaskTimePolicy.MINUTE_MS;

    public TaskSyncWorker(@NonNull Context context, @NonNull WorkerParameters params) {
        super(context, params);
    }

    @NonNull
    @Override
    public Result doWork() {
        Context ctx = getApplicationContext();
        if (TaskRepository.currentUid() == null) {
            return Result.success();
        }
        SharedPreferences prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        long serverNow = ServerClock.getInstance(ctx).nowMs();
        long since = prefs.getLong(KEY_LAST_CHECK, serverNow - TaskTimePolicy.HOUR_MS);
        try {
            TaskRepository.getInstance(ctx).syncChangedSinceBlocking(Math.max(0L, since - OVERLAP_MS));
            prefs.edit().putLong(KEY_LAST_CHECK, serverNow).apply();
            return Result.success();
        } catch (Exception e) {
            Log.w(TAG, "task sync failed", e);
            return Result.retry();
        }
    }

    /** Gọi sau khi đăng nhập; giữ lịch cũ nếu đã có. */
    public static void schedule(@NonNull Context context) {
        PeriodicWorkRequest request = new PeriodicWorkRequest.Builder(TaskSyncWorker.class, 15, TimeUnit.MINUTES)
                .setConstraints(new Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build();
        WorkManager.getInstance(context.getApplicationContext())
                .enqueueUniquePeriodicWork(UNIQUE_NAME, ExistingPeriodicWorkPolicy.KEEP, request);
    }

    public static void cancel(@NonNull Context context) {
        WorkManager.getInstance(context.getApplicationContext()).cancelUniqueWork(UNIQUE_NAME);
    }
}
