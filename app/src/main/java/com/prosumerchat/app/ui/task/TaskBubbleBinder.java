package com.prosumerchat.app.ui.task;

import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.color.MaterialColors;
import com.prosumerchat.app.R;
import com.prosumerchat.app.data.local.room.MessageEntity;
import com.prosumerchat.app.data.local.room.TaskEntity;
import com.prosumerchat.app.databinding.ItemMessageTaskBinding;
import com.prosumerchat.app.databinding.ItemMessageTaskEventBinding;
import com.prosumerchat.app.task.ServerClock;
import com.prosumerchat.app.task.TaskStatusPolicy;
import com.prosumerchat.app.task.TaskTextFormatter;
import com.prosumerchat.app.task.TaskTimePolicy;
import com.prosumerchat.app.util.AppLocale;
import com.prosumerchat.app.util.TimeZoneAwareDateFormatter;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.TimeZone;

/**
 * Thẻ 7 — Vẽ bong bóng thẻ việc (tin TASK) và dòng đổi trạng thái (tin TASK_EVENT) trong MessageAdapter.
 * Giờ luôn đổi theo múi giờ máy người xem tại thời điểm vẽ (đổi múi giờ → adapter vẽ lại).
 */
public final class TaskBubbleBinder {

    /** Nút trên bong bóng / mở chi tiết. */
    public interface Listener {
        void onTaskAction(@NonNull TaskEntity task, @NonNull TaskStatusPolicy.Action action);

        void onTaskOpen(@NonNull MessageEntity message);
    }

    private TaskBubbleBinder() {
    }

    public static final class TaskViewHolder extends RecyclerView.ViewHolder {
        final ItemMessageTaskBinding b;

        public TaskViewHolder(@NonNull ItemMessageTaskBinding b) {
            super(b.getRoot());
            this.b = b;
        }

        public void bind(@NonNull MessageEntity message, @Nullable TaskEntity task, @NonNull List<TaskEntity> batch,
                         @NonNull String currentUid, boolean isGroup, @Nullable Listener listener) {
            bindTask(b, message, task, batch, currentUid, isGroup, listener);
        }
    }

    public static final class EventViewHolder extends RecyclerView.ViewHolder {
        final ItemMessageTaskEventBinding b;

        public EventViewHolder(@NonNull ItemMessageTaskEventBinding b) {
            super(b.getRoot());
            this.b = b;
        }

        public void bind(@NonNull MessageEntity message, @Nullable TaskEntity task, @Nullable Listener listener) {
            Context ctx = b.getRoot().getContext();
            boolean isVi = AppLocale.isVietnamese(ctx);
            String actor = message.getSenderName() != null && !message.getSenderName().trim().isEmpty()
                    ? message.getSenderName().trim() : ctx.getString(R.string.task_someone);
            b.tvTaskEvent.setText(TaskTextFormatter.changeSentence(actor,
                    task != null ? task.getTitle() : null, message.getContent(), isVi));
            b.tvTaskEvent.setOnClickListener(listener != null ? v -> listener.onTaskOpen(message) : null);
        }
    }

    static void bindTask(@NonNull ItemMessageTaskBinding b, @NonNull MessageEntity message,
                         @Nullable TaskEntity task, @NonNull List<TaskEntity> batch, @NonNull String currentUid,
                         boolean isGroup, @Nullable Listener listener) {
        Context ctx = b.getRoot().getContext();
        boolean isVi = AppLocale.isVietnamese(ctx);
        boolean mine = Objects.equals(message.getSenderId(), currentUid);

        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) b.cardTask.getLayoutParams();
        lp.gravity = mine ? Gravity.END : Gravity.START;
        b.cardTask.setLayoutParams(lp);

        String sender = message.getSenderName() != null ? message.getSenderName().trim() : "";
        b.tvTaskHeader.setText(isGroup && !mine && !sender.isEmpty()
                ? ctx.getString(R.string.task_header_from, sender) : ctx.getString(R.string.task_header));
        b.tvTaskTime.setText(TimeZoneAwareDateFormatter.formatMessageTime(message.getTimestamp()));
        b.cardTask.setOnClickListener(listener != null ? v -> listener.onTaskOpen(message) : null);
        b.cardTask.setOnLongClickListener(listener != null ? v -> {
            listener.onTaskOpen(message);
            return true;
        } : null);

        if (task == null) {
            b.tvTaskTitle.setText(message.getContent() != null && !message.getContent().isEmpty()
                    ? message.getContent() : ctx.getString(R.string.task_loading));
            b.tvTaskAssignee.setText("");
            b.tvTaskStatus.setVisibility(View.GONE);
            b.tvTaskDue.setVisibility(View.GONE);
            b.tvTaskSync.setVisibility(View.GONE);
            b.layoutTaskActions.setVisibility(View.GONE);
            return;
        }

        b.tvTaskTitle.setText(task.getTitle());
        long serverNow = ServerClock.getInstance(ctx).nowMs();
        boolean isBatch = batch.size() > 1;
        TaskEntity myTask = task;
        if (isBatch) {
            List<String> statuses = new ArrayList<>();
            for (TaskEntity t : batch) {
                statuses.add(t.getStatus());
                if (currentUid.equals(t.getAssigneeId())) {
                    myTask = t;
                }
            }
            int[] progress = TaskStatusPolicy.batchProgress(statuses);
            b.tvTaskAssignee.setText(ctx.getString(R.string.task_assigned_to_many, batch.size())
                    + " · " + TaskTextFormatter.batchSummary(progress[0], progress[1], isVi));
        } else {
            String assignee = task.getAssigneeName() != null ? task.getAssigneeName() : "";
            b.tvTaskAssignee.setText(currentUid.equals(task.getAssigneeId())
                    ? ctx.getString(R.string.task_assigned_to_you)
                    : ctx.getString(R.string.task_assigned_to, assignee));
        }

        // Chip trạng thái: giao hàng loạt hiện trạng thái thẻ của chính mình (nếu mình là người nhận)
        boolean showChip = !isBatch || currentUid.equals(myTask.getAssigneeId());
        TaskStatusPolicy.Actor viewer = TaskStatusPolicy.actorOf(currentUid, myTask.getAssignerId(),
                myTask.getAssigneeId(), false);
        if (showChip) {
            b.tvTaskStatus.setVisibility(View.VISIBLE);
            b.tvTaskStatus.setText(TaskTextFormatter.statusLabel(
                    TaskStatusPolicy.labelFor(myTask.getStatus(), viewer), isVi));
            b.tvTaskStatus.setTextColor(statusColor(b.tvTaskStatus, myTask, serverNow));
        } else {
            b.tvTaskStatus.setVisibility(View.GONE);
        }

        if (task.getDueAt() > 0L) {
            b.tvTaskDue.setVisibility(View.VISIBLE);
            String due = ctx.getString(R.string.task_due_format, TimeZoneAwareDateFormatter.formatTaskDue(
                    task.getDueAt(), serverNow, TimeZone.getDefault(), isVi));
            TaskTimePolicy.DueState state = TaskTimePolicy.dueState(myTask.getDueAt(), serverNow, myTask.getStatus());
            if (state == TaskTimePolicy.DueState.OVERDUE || state == TaskTimePolicy.DueState.DUE_SOON) {
                due = due + " · " + TaskTimePolicy.formatRemaining(myTask.getDueAt(), serverNow, isVi);
            }
            b.tvTaskDue.setText(due);
            b.tvTaskDue.setTextColor(state == TaskTimePolicy.DueState.OVERDUE
                    ? MaterialColors.getColor(b.tvTaskDue, androidx.appcompat.R.attr.colorError)
                    : MaterialColors.getColor(b.tvTaskDue, com.google.android.material.R.attr.colorOnSurfaceVariant));
        } else {
            b.tvTaskDue.setVisibility(View.GONE);
        }
        b.tvTaskSync.setVisibility(myTask.isPendingSync() ? View.VISIBLE : View.GONE);

        // Nút nhanh trên bong bóng (Huỷ / Giao lại chỉ có trong màn chi tiết để tránh bấm nhầm)
        List<TaskStatusPolicy.Action> actions = new ArrayList<>();
        if (!isBatch || viewer == TaskStatusPolicy.Actor.ASSIGNEE) {
            for (TaskStatusPolicy.Action a : TaskStatusPolicy.actionsFor(myTask.getStatus(), viewer)) {
                if (a != TaskStatusPolicy.Action.CANCEL && a != TaskStatusPolicy.Action.REASSIGN) {
                    actions.add(a);
                }
            }
        }
        bindActions(b, myTask, actions, listener);
    }

    private static void bindActions(@NonNull ItemMessageTaskBinding b, @NonNull TaskEntity task,
                                    @NonNull List<TaskStatusPolicy.Action> actions, @Nullable Listener listener) {
        if (actions.isEmpty() || listener == null) {
            b.layoutTaskActions.setVisibility(View.GONE);
            return;
        }
        b.layoutTaskActions.setVisibility(View.VISIBLE);
        bindButton(b.btnTaskPrimary, task, actions.get(0), listener);
        if (actions.size() > 1) {
            bindButton(b.btnTaskSecondary, task, actions.get(1), listener);
        } else {
            b.btnTaskSecondary.setVisibility(View.GONE);
        }
    }

    private static void bindButton(@NonNull MaterialButton button, @NonNull TaskEntity task,
                                   @NonNull TaskStatusPolicy.Action action, @NonNull Listener listener) {
        button.setVisibility(View.VISIBLE);
        button.setText(actionLabel(action));
        button.setEnabled(!task.isPendingSync());
        button.setOnClickListener(v -> listener.onTaskAction(task, action));
    }

    public static int actionLabel(@NonNull TaskStatusPolicy.Action action) {
        switch (action) {
            case ACCEPT:
                return R.string.task_action_accept;
            case DECLINE:
                return R.string.task_action_decline;
            case START:
                return R.string.task_action_start;
            case SUBMIT:
                return R.string.task_action_submit;
            case APPROVE:
                return R.string.task_action_approve;
            case REQUEST_CHANGES:
                return R.string.task_action_request_changes;
            case CANCEL:
                return R.string.task_action_cancel;
            case REASSIGN:
            default:
                return R.string.task_action_reassign;
        }
    }

    static int statusColor(@NonNull View view, @NonNull TaskEntity task, long serverNow) {
        String s = task.getStatus();
        if (TaskStatusPolicy.NEEDS_REASSIGN.equals(s) || TaskStatusPolicy.DECLINED.equals(s)
                || TaskTimePolicy.dueState(task.getDueAt(), serverNow, s) == TaskTimePolicy.DueState.OVERDUE) {
            return MaterialColors.getColor(view, androidx.appcompat.R.attr.colorError);
        }
        if (TaskStatusPolicy.CANCELLED.equals(s)) {
            return MaterialColors.getColor(view, com.google.android.material.R.attr.colorOnSurfaceVariant);
        }
        return MaterialColors.getColor(view, androidx.appcompat.R.attr.colorPrimary);
    }
}
