package com.prosumerchat.app.data.repository;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.work.BackoffPolicy;
import androidx.work.Constraints;
import androidx.work.ExistingWorkPolicy;
import androidx.work.NetworkType;
import androidx.work.OneTimeWorkRequest;
import androidx.work.WorkManager;

import java.util.concurrent.TimeUnit;

/**
 * OutboxScheduler — Bộ điều phối kích hoạt {@link OutboxWorker} qua WorkManager (FR-03.03).
 *
 * Sử dụng unique work với {@link ExistingWorkPolicy#APPEND_OR_REPLACE} để:
 * - Không chạy trùng nhiều OutboxWorker song song gây đảo thứ tự tin nhắn.
 * - Đảm bảo nếu có tin nhắn mới được enqueue trong lúc Worker đang chạy, một lượt chạy kế tiếp
 *   sẽ tự động nối đuôi ngay sau đó.
 */
public final class OutboxScheduler {

    private static final String UNIQUE_OUTBOX_WORK_NAME = "prosumerchat_outbox_sync";

    private OutboxScheduler() {
    }

    public static void enqueueOneTimeSync(@NonNull Context context) {
        Constraints constraints = new Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build();

        OneTimeWorkRequest request = new OneTimeWorkRequest.Builder(OutboxWorker.class)
                .setConstraints(constraints)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 10, TimeUnit.SECONDS)
                .build();

        WorkManager.getInstance(context.getApplicationContext())
                .enqueueUniqueWork(
                        UNIQUE_OUTBOX_WORK_NAME,
                        ExistingWorkPolicy.APPEND_OR_REPLACE,
                        request
                );
    }
}
