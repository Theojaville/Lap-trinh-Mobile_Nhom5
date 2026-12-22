package com.prosumerchat.app.task;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.work.Data;
import androidx.work.ExistingWorkPolicy;
import androidx.work.OneTimeWorkRequest;
import androidx.work.WorkManager;
import androidx.work.Worker;
import androidx.work.WorkerParameters;

import com.prosumerchat.app.data.local.room.AppDatabase;
import com.prosumerchat.app.data.local.room.TaskEntity;

import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Thẻ 7 — Nhắc hạn chót trên máy người nhận: trước hạn 1 giờ và đúng hạn. Chạy cả khi offline.
 * Lịch đặt theo thời điểm (giờ server ước lượng) nên đổi múi giờ không phải đặt lại; đổi hạn → đặt lại,
 * thẻ kết thúc → gỡ lịch. Lúc chạy kiểm tra lại Room: hạn đã đổi hoặc thẻ đã xong thì bỏ qua.
 */
public class TaskDueReminderWorker extends Worker {

    private static final String PREFIX = "task_due_";
    /** Gắn cho mọi lịch nhắc để huỷ hết khi đăng xuất. */
    private static final String TAG_ALL = "task_due_all";
    private static final String KEY_TASK_ID = "taskId";
    private static final String KEY_DUE_AT = "dueAt";
    private static final String KEY_AT_DUE = "atDue";

    public TaskDueReminderWorker(@NonNull Context context, @NonNull WorkerParameters params) {
        super(context, params);
    }

    @NonNull
    @Override
    public Result doWork() {
        String taskId = getInputData().getString(KEY_TASK_ID);
        long dueAt = getInputData().getLong(KEY_DUE_AT, 0L);
        boolean atDue = getInputData().getBoolean(KEY_AT_DUE, false);
        if (taskId == null) {
            return Result.success();
        }
        TaskEntity task = AppDatabase.getInstance(getApplicationContext()).taskDao().getTaskSync(taskId);
        if (task == null || task.getDueAt() != dueAt || !TaskStatusPolicy.isAwaitingAssignee(task.getStatus())) {
            return Result.success();
        }
        TaskNotifier.notifyDue(getApplicationContext(), task, atDue);
        return Result.success();
    }

    /** Đặt (thay) lịch nhắc cho thẻ; danh sách rỗng → gỡ lịch. */
    public static void schedule(@NonNull Context context, @NonNull TaskEntity task,
                                @NonNull List<Long> triggerServerTimes, long serverNowMs) {
        WorkManager wm = WorkManager.getInstance(context.getApplicationContext());
        cancel(context, task.getTaskId());
        for (Long trigger : triggerServerTimes) {
            boolean atDue = trigger == task.getDueAt();
            Data input = new Data.Builder()
                    .putString(KEY_TASK_ID, task.getTaskId())
                    .putLong(KEY_DUE_AT, task.getDueAt())
                    .putBoolean(KEY_AT_DUE, atDue)
                    .build();
            OneTimeWorkRequest request = new OneTimeWorkRequest.Builder(TaskDueReminderWorker.class)
                    .setInitialDelay(TaskTimePolicy.delayUntil(trigger, serverNowMs), TimeUnit.MILLISECONDS)
                    .setInputData(input)
                    .addTag(PREFIX + task.getTaskId())
                    .addTag(TAG_ALL)
                    .build();
            wm.enqueueUniqueWork(PREFIX + task.getTaskId() + (atDue ? "_at" : "_before"),
                    ExistingWorkPolicy.REPLACE, request);
        }
    }

    public static void cancel(@NonNull Context context, @NonNull String taskId) {
        WorkManager.getInstance(context.getApplicationContext()).cancelAllWorkByTag(PREFIX + taskId);
    }

    /** Đăng xuất: huỷ mọi lịch nhắc hạn của tài khoản cũ. */
    public static void cancelAll(@NonNull Context context) {
        WorkManager.getInstance(context.getApplicationContext()).cancelAllWorkByTag(TAG_ALL);
    }
}
