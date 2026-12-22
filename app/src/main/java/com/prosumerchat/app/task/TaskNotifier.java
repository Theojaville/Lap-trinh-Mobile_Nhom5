package com.prosumerchat.app.task;

import android.Manifest;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.WorkerThread;
import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;
import androidx.core.content.ContextCompat;

import com.prosumerchat.app.R;
import com.prosumerchat.app.data.local.room.AppDatabase;
import com.prosumerchat.app.data.local.room.ChatEntity;
import com.prosumerchat.app.data.local.room.TaskEntity;
import com.prosumerchat.app.security.SecureModeStore;
import com.prosumerchat.app.security.SecurePreferencesManager;
import com.prosumerchat.app.ui.main.MainActivity;
import com.prosumerchat.app.util.AppLocale;

/**
 * Thẻ 7 — Thông báo trên máy cho thẻ việc (không có server push cho đổi trạng thái):
 * listener khi app chạy + TaskSyncWorker 15 phút khi app tắt; nhắc hạn chót do TaskDueReminderWorker.
 * Ghi nhớ mốc đã báo theo từng thẻ để listener và Worker không báo trùng.
 */
public final class TaskNotifier {

    public static final String CHANNEL_TASKS = "tasks";
    private static final String PREFS = "task_notifier";

    private TaskNotifier() {
    }

    public static void createChannel(@NonNull Context context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            return;
        }
        NotificationChannel channel = new NotificationChannel(
                CHANNEL_TASKS,
                AppLocale.getString(context, R.string.notification_channel_tasks),
                NotificationManager.IMPORTANCE_DEFAULT);
        context.getSystemService(NotificationManager.class).createNotificationChannel(channel);
    }

    private static boolean canPost(@NonNull Context context) {
        if (!SecurePreferencesManager.getInstance(context).isNotificationsEnabled()) {
            return false;
        }
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU
                || ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS)
                == PackageManager.PERMISSION_GRANTED;
    }

    /**
     * Báo một thay đổi của thẻ do người khác làm (giao việc mới / đổi trạng thái). Chỉ báo 1 lần cho mỗi mốc
     * {@code statusChangedAt}; bỏ qua thẻ đang chờ server xác nhận và chat đang tắt tiếng.
     */
    @WorkerThread
    public static void notifyTaskChange(@NonNull Context context, @NonNull TaskEntity task, @NonNull String myUid) {
        if (task.isPendingSync() || task.getStatusChangedAt() <= 0L) {
            return;
        }
        if (myUid.equals(task.getLastActorId())) {
            return;
        }
        if (!myUid.equals(task.getAssigneeId()) && !myUid.equals(task.getAssignerId())) {
            return;
        }
        SharedPreferences prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        String key = "c_" + task.getTaskId();
        if (prefs.getLong(key, 0L) >= task.getStatusChangedAt()) {
            return;
        }
        prefs.edit().putLong(key, task.getStatusChangedAt()).apply();
        ChatEntity chat = AppDatabase.getInstance(context).chatDao().getChatByIdSync(task.getChatId());
        if (chat != null && chat.isEffectivelyMuted(System.currentTimeMillis())) {
            return;
        }
        if (!canPost(context)) {
            return;
        }
        boolean isVi = AppLocale.isVietnamese(context);
        boolean secure = SecureModeStore.getInstance(context).isSecureMode(task.getChatId());
        String actor = task.getLastActorName() != null && !task.getLastActorName().trim().isEmpty()
                ? task.getLastActorName().trim() : AppLocale.getString(context, R.string.task_someone);
        String body = TaskTextFormatter.changeSentence(actor, secure ? null : task.getTitle(),
                task.getStatus(), isVi);
        post(context, task.getChatId(), task.getTaskId().hashCode(),
                AppLocale.getString(context, R.string.task_notification_title), body);
    }

    /** Nhắc hạn chót (1 giờ trước / đúng hạn) cho người nhận. */
    @WorkerThread
    public static void notifyDue(@NonNull Context context, @NonNull TaskEntity task, boolean atDue) {
        if (!canPost(context)) {
            return;
        }
        boolean isVi = AppLocale.isVietnamese(context);
        boolean secure = SecureModeStore.getInstance(context).isSecureMode(task.getChatId());
        String title = secure ? null : task.getTitle();
        String body;
        if (atDue) {
            body = isVi ? (title != null ? "Đã đến hạn: " + title : "Một việc của bạn đã đến hạn")
                    : (title != null ? "Due now: " + title : "One of your tasks is due now");
        } else {
            body = isVi ? (title != null ? "Còn 1 giờ: " + title : "Một việc của bạn còn 1 giờ đến hạn")
                    : (title != null ? "1 hour left: " + title : "One of your tasks is due in 1 hour");
        }
        post(context, task.getChatId(), (task.getTaskId() + "_due").hashCode(),
                AppLocale.getString(context, R.string.task_reminder_title), body);
    }

    private static void post(@NonNull Context context, @Nullable String chatId, int id,
                             @NonNull String title, @NonNull String body) {
        NotificationCompat.Builder builder = new NotificationCompat.Builder(context, CHANNEL_TASKS)
                .setSmallIcon(R.drawable.ic_checklist)
                .setContentTitle(title)
                .setContentText(body)
                .setStyle(new NotificationCompat.BigTextStyle().bigText(body))
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .setAutoCancel(true);
        if (chatId != null && !chatId.isEmpty()) {
            PendingIntent pi = PendingIntent.getActivity(context, chatId.hashCode(),
                    MainActivity.createOpenChatIntent(context, chatId, null),
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            builder.setContentIntent(pi);
        }
        try {
            NotificationManagerCompat.from(context).notify(id, builder.build());
        } catch (SecurityException ignored) {
            // Thu hồi quyền thông báo giữa chừng
        }
    }
}
