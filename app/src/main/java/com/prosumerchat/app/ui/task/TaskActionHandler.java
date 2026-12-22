package com.prosumerchat.app.ui.task;

import android.content.Context;
import android.text.InputType;
import android.view.View;
import android.widget.FrameLayout;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.snackbar.Snackbar;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;
import com.prosumerchat.app.R;
import com.prosumerchat.app.data.local.room.TaskEntity;
import com.prosumerchat.app.data.repository.TaskRepository;
import com.prosumerchat.app.task.TaskStatusPolicy;

/**
 * Thẻ 7 — Xử lý một nút thao tác (dùng chung cho bong bóng trong chat và màn chi tiết):
 * Từ chối → hỏi lý do; Huỷ → xác nhận; Giao lại → chọn người nhận; còn lại gửi ngay.
 */
public final class TaskActionHandler {

    private TaskActionHandler() {
    }

    public static void perform(@NonNull Context context, @NonNull TaskViewModel viewModel,
                               @NonNull TaskEntity task, @NonNull TaskStatusPolicy.Action action) {
        switch (action) {
            case DECLINE:
                askDeclineReason(context, viewModel, task);
                break;
            case CANCEL:
                new MaterialAlertDialogBuilder(context)
                        .setTitle(R.string.task_cancel_confirm_title)
                        .setMessage(R.string.task_cancel_confirm_message)
                        .setNegativeButton(R.string.task_keep, null)
                        .setPositiveButton(R.string.task_action_cancel,
                                (d, w) -> viewModel.changeStatus(task, action, null))
                        .show();
                break;
            case REASSIGN:
                pickNewAssignee(context, viewModel, task);
                break;
            case APPROVE:
            case REQUEST_CHANGES:
            case ACCEPT:
            case START:
            case SUBMIT:
            default:
                viewModel.changeStatus(task, action, null);
                break;
        }
    }

    private static void askDeclineReason(@NonNull Context context, @NonNull TaskViewModel viewModel,
                                         @NonNull TaskEntity task) {
        TextInputLayout til = new TextInputLayout(context);
        til.setHint(context.getString(R.string.task_decline_reason_hint));
        til.setCounterEnabled(true);
        til.setCounterMaxLength(TaskStatusPolicy.MAX_DECLINE_REASON_LENGTH);
        TextInputEditText input = new TextInputEditText(til.getContext());
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        input.setMaxLines(4);
        til.addView(input);
        FrameLayout container = new FrameLayout(context);
        int pad = (int) (20 * context.getResources().getDisplayMetrics().density);
        container.setPadding(pad, pad / 2, pad, 0);
        container.addView(til);
        new MaterialAlertDialogBuilder(context)
                .setTitle(R.string.task_decline_title)
                .setView(container)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.task_action_decline, (d, w) -> viewModel.changeStatus(task,
                        TaskStatusPolicy.Action.DECLINE,
                        input.getText() != null ? input.getText().toString() : null))
                .show();
    }

    private static void pickNewAssignee(@NonNull Context context, @NonNull TaskViewModel viewModel,
                                        @NonNull TaskEntity task) {
        viewModel.loadAssignableMembers(task.getChatId(), members -> {
            if (members.isEmpty()) {
                new MaterialAlertDialogBuilder(context)
                        .setMessage(R.string.task_no_members)
                        .setPositiveButton(android.R.string.ok, null)
                        .show();
                return;
            }
            String[] names = new String[members.size()];
            for (int i = 0; i < members.size(); i++) {
                names[i] = members.get(i).name;
            }
            new MaterialAlertDialogBuilder(context)
                    .setTitle(R.string.task_reassign_title)
                    .setItems(names, (d, which) -> viewModel.reassign(task, members.get(which)))
                    .setNegativeButton(android.R.string.cancel, null)
                    .show();
        });
    }

    /** Thông báo kết quả / lỗi (Snackbar) cho một sự kiện của TaskViewModel. */
    public static void showEvent(@Nullable View anchor, @Nullable String code) {
        if (anchor == null || code == null) {
            return;
        }
        @StringRes int msg = messageFor(code);
        if (msg != 0) {
            Snackbar.make(anchor, msg, Snackbar.LENGTH_SHORT).show();
        }
    }

    @StringRes
    static int messageFor(@NonNull String code) {
        switch (code) {
            case TaskViewModel.OK_CREATED:
                return R.string.task_created;
            case TaskRepository.ERR_TOO_MANY:
                return R.string.task_err_too_many;
            case TaskRepository.ERR_CONFLICT:
                return R.string.task_err_conflict;
            case TaskRepository.ERR_NOT_ALLOWED:
                return R.string.task_err_not_allowed;
            case TaskRepository.ERR_INVALID:
                return R.string.task_err_invalid;
            case TaskRepository.ERR_SIGNED_OUT:
            case TaskRepository.ERR_FAILED:
                return R.string.task_err_failed;
            case TaskViewModel.OK_UPDATED:
            default:
                return 0;
        }
    }
}
