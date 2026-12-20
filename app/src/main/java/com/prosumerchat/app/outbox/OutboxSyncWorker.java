package com.prosumerchat.app.outbox;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.work.BackoffPolicy;
import androidx.work.Constraints;
import androidx.work.ExistingWorkPolicy;
import androidx.work.NetworkType;
import androidx.work.OneTimeWorkRequest;
import androidx.work.WorkManager;
import androidx.work.Worker;
import androidx.work.WorkerParameters;

import com.prosumerchat.app.data.local.room.AppDatabase;
import com.prosumerchat.app.data.local.room.OutboxEntity;
import com.prosumerchat.app.security.TinkKeysetManager;
import com.prosumerchat.app.security.TinkPreferencesManager;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;

/**
 * WorkManager xả hàng đợi Outbox tuần tự theo chatId + localSeq khi thiết bị có Internet (NetworkType.CONNECTED).
 * Tuân thủ Doze Mode (NFR-04), không chạy Foreground Service ngầm hay giữ WakeLock.
 */
public class OutboxSyncWorker extends Worker {
    public static final String UNIQUE_WORK_NAME = "prosumer_outbox_sync_work";
    public static final String PREF_SIMULATE_OFFLINE = "demo_simulate_offline";

    public OutboxSyncWorker(@NonNull Context context, @NonNull WorkerParameters workerParams) {
        super(context, workerParams);
    }

    public static void enqueue(@NonNull Context context) {
        Constraints constraints = new Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build();

        OneTimeWorkRequest request = new OneTimeWorkRequest.Builder(OutboxSyncWorker.class)
                .setConstraints(constraints)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 10, TimeUnit.SECONDS)
                .build();

        WorkManager.getInstance(context.getApplicationContext())
                .enqueueUniqueWork(UNIQUE_WORK_NAME, ExistingWorkPolicy.KEEP, request);
    }

    @NonNull
    @Override
    public Result doWork() {
        Context appContext = getApplicationContext();
        boolean simulateOffline = TinkPreferencesManager.getInstance(appContext)
                .getBooleanPlain(PREF_SIMULATE_OFFLINE, false);
        if (simulateOffline) {
            return Result.retry();
        }

        TinkKeysetManager.initialize(appContext);
        AppDatabase db = AppDatabase.getInstance(appContext);
        List<OutboxEntity> pending = db.outboxDao().getRunnableItemsOrderedSync();
        if (pending == null || pending.isEmpty()) {
            return Result.success();
        }

        OutboxUploadCoordinator coordinator = new OutboxUploadCoordinator(appContext);
        boolean allDone = true;
        Set<String> blockedChatIds = new HashSet<>();

        for (OutboxEntity item : pending) {
            String chatId = item.getChatId();
            // Đảm bảo tuần tự theo localSeq trong cùng 1 hội thoại (FR-03.03)
            if (blockedChatIds.contains(chatId)) {
                continue;
            }
            long now = System.currentTimeMillis();
            if ("RETRY".equals(item.getStatus()) && item.getNextRetryAt() > now) {
                allDone = false;
                blockedChatIds.add(chatId);
                continue;
            }
            boolean ok = coordinator.processOutboxItem(item, false);
            if (!ok) {
                allDone = false;
                blockedChatIds.add(chatId);
            }
        }

        return allDone ? Result.success() : Result.retry();
    }
}
