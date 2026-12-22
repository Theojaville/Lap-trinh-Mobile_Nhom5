package com.prosumerchat.app.ui.task;

import android.content.Context;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.lifecycle.ViewModelProvider;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.bottomsheet.BottomSheetDialogFragment;
import com.google.android.material.chip.Chip;
import com.google.android.material.color.MaterialColors;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.prosumerchat.app.R;
import com.prosumerchat.app.data.local.room.TaskEntity;
import com.prosumerchat.app.data.repository.TaskRepository;
import com.prosumerchat.app.databinding.BottomSheetTaskDetailBinding;
import com.prosumerchat.app.task.ServerClock;
import com.prosumerchat.app.task.TaskStatusPolicy;
import com.prosumerchat.app.task.TaskTextFormatter;
import com.prosumerchat.app.task.TaskTimePolicy;
import com.prosumerchat.app.util.AppLocale;
import com.prosumerchat.app.util.TimeZoneAwareDateFormatter;

import java.util.ArrayList;
import java.util.List;
import java.util.TimeZone;

/**
 * Thẻ 7 — Chi tiết thẻ việc: trạng thái theo người xem, hạn chót theo giờ máy người xem (+ dòng "theo giờ
 * người giao" khi lệch múi giờ), lý do từ chối, nút thao tác, lịch sử tiến độ (giờ server), giao hàng loạt.
 */
public class TaskDetailBottomSheet extends BottomSheetDialogFragment {

    private static final String ARG_TASK_ID = "task_id";
    private static final String ARG_BATCH_ID = "batch_id";

    private BottomSheetTaskDetailBinding binding;
    private TaskViewModel viewModel;
    @Nullable
    private TaskEntity current;
    private List<TaskEntity> batch = new ArrayList<>();
    private long lastHistoryKey = -1L;

    @NonNull
    public static TaskDetailBottomSheet newInstance(@NonNull String taskId, @Nullable String batchId) {
        TaskDetailBottomSheet sheet = new TaskDetailBottomSheet();
        Bundle args = new Bundle();
        args.putString(ARG_TASK_ID, taskId);
        args.putString(ARG_BATCH_ID, batchId);
        sheet.setArguments(args);
        return sheet;
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        binding = BottomSheetTaskDetailBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        viewModel = new ViewModelProvider(requireParentFragment()).get(TaskViewModel.class);
        Bundle args = requireArguments();
        String taskId = args.getString(ARG_TASK_ID, "");
        String batchId = args.getString(ARG_BATCH_ID);
        String myUid = viewModel.currentUid();

        if (batchId != null && !batchId.isEmpty()) {
            viewModel.observeBatch(batchId).observe(getViewLifecycleOwner(), list -> {
                batch = list != null ? list : new ArrayList<>();
                TaskEntity pick = null;
                for (TaskEntity t : batch) {
                    if (myUid != null && myUid.equals(t.getAssigneeId())) {
                        pick = t;
                    }
                }
                if (pick == null && !batch.isEmpty()) {
                    pick = batch.get(0);
                }
                current = pick;
                render();
            });
        } else {
            viewModel.observeTask(taskId).observe(getViewLifecycleOwner(), task -> {
                current = task;
                render();
            });
        }
        binding.btnDetailCancelAll.setOnClickListener(v -> new MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.task_cancel_all_confirm_title)
                .setMessage(R.string.task_cancel_confirm_message)
                .setNegativeButton(R.string.task_keep, null)
                .setPositiveButton(R.string.task_action_cancel_all, (d, w) -> {
                    if (batchId != null) {
                        viewModel.cancelBatch(batchId);
                    }
                })
                .show());
    }

    private void render() {
        if (binding == null) {
            return;
        }
        Context ctx = requireContext();
        TaskEntity task = current;
        if (task == null) {
            binding.tvDetailTitle.setText(R.string.task_loading);
            return;
        }
        boolean isVi = AppLocale.isVietnamese(ctx);
        String myUid = viewModel.currentUid();
        long serverNow = ServerClock.getInstance(ctx).nowMs();
        TimeZone viewerZone = TimeZone.getDefault();
        boolean isBatch = batch.size() > 1;
        boolean iAmAssignee = myUid != null && myUid.equals(task.getAssigneeId());
        TaskStatusPolicy.Actor viewer = TaskStatusPolicy.actorOf(myUid, task.getAssignerId(), task.getAssigneeId(), false);

        binding.tvDetailTitle.setText(task.getTitle());
        if (!isBatch || iAmAssignee) {
            binding.tvDetailStatus.setVisibility(View.VISIBLE);
            binding.tvDetailStatus.setText(TaskTextFormatter.statusLabel(
                    TaskStatusPolicy.labelFor(task.getStatus(), viewer), isVi));
            binding.tvDetailStatus.setTextColor(TaskBubbleBinder.statusColor(binding.tvDetailStatus, task, serverNow));
        } else {
            binding.tvDetailStatus.setVisibility(View.GONE);
        }

        String assigner = nameOr(task.getAssignerName(), ctx);
        String assignee = isBatch ? getString(R.string.task_assigned_to_many, batch.size())
                : nameOr(task.getAssigneeName(), ctx);
        binding.tvDetailPeople.setText(getString(R.string.task_people_format, assigner, assignee));

        if (task.getDueAt() > 0L) {
            String due = getString(R.string.task_due_format,
                    TimeZoneAwareDateFormatter.formatTaskDue(task.getDueAt(), serverNow, viewerZone, isVi));
            TaskTimePolicy.DueState state = TaskTimePolicy.dueState(task.getDueAt(), serverNow, task.getStatus());
            if (state != TaskTimePolicy.DueState.NONE) {
                due = due + " · " + TaskTimePolicy.formatRemaining(task.getDueAt(), serverNow, isVi);
            }
            binding.tvDetailDue.setVisibility(View.VISIBLE);
            binding.tvDetailDue.setText(due);
            binding.tvDetailDue.setTextColor(state == TaskTimePolicy.DueState.OVERDUE
                    ? MaterialColors.getColor(binding.tvDetailDue, androidx.appcompat.R.attr.colorError)
                    : MaterialColors.getColor(binding.tvDetailDue, com.google.android.material.R.attr.colorOnSurface));
            String zoneLine = TaskTimePolicy.assignerZoneLine(task.getDueAt(), task.getDueZoneId(), viewerZone,
                    serverNow, isVi);
            binding.tvDetailDueZone.setVisibility(zoneLine != null ? View.VISIBLE : View.GONE);
            binding.tvDetailDueZone.setText(zoneLine);
        } else {
            binding.tvDetailDue.setVisibility(View.VISIBLE);
            binding.tvDetailDue.setText(R.string.task_no_due);
            binding.tvDetailDueZone.setVisibility(View.GONE);
        }

        boolean hasDescription = task.getDescription() != null && !task.getDescription().trim().isEmpty();
        binding.tvDetailDescription.setVisibility(hasDescription ? View.VISIBLE : View.GONE);
        binding.tvDetailDescription.setText(hasDescription ? task.getDescription() : null);
        boolean declined = TaskStatusPolicy.DECLINED.equals(task.getStatus())
                && task.getDeclineReason() != null && !task.getDeclineReason().isEmpty();
        binding.tvDetailDecline.setVisibility(declined ? View.VISIBLE : View.GONE);
        binding.tvDetailDecline.setText(declined ? getString(R.string.task_decline_reason_format,
                task.getDeclineReason()) : null);
        binding.tvDetailSync.setVisibility(task.isPendingSync() ? View.VISIBLE : View.GONE);

        renderActions(task, viewer, isBatch);
        renderBatch(myUid, isVi);
        loadHistory(task);
    }

    private void renderActions(@NonNull TaskEntity task, @NonNull TaskStatusPolicy.Actor viewer, boolean isBatch) {
        binding.groupDetailActions.removeAllViews();
        // Giao hàng loạt: người giao thao tác từng người ở danh sách bên dưới
        if (isBatch && viewer == TaskStatusPolicy.Actor.ASSIGNER) {
            return;
        }
        for (TaskStatusPolicy.Action action : TaskStatusPolicy.actionsFor(task.getStatus(), viewer)) {
            Chip chip = new Chip(requireContext());
            chip.setText(TaskBubbleBinder.actionLabel(action));
            chip.setEnabled(!task.isPendingSync());
            chip.setOnClickListener(v -> TaskActionHandler.perform(requireContext(), viewModel, task, action));
            binding.groupDetailActions.addView(chip);
        }
    }

    private void renderBatch(@Nullable String myUid, boolean isVi) {
        boolean isBatch = batch.size() > 1;
        binding.layoutDetailBatch.setVisibility(isBatch ? View.VISIBLE : View.GONE);
        binding.layoutDetailBatchRows.removeAllViews();
        if (!isBatch) {
            return;
        }
        List<String> statuses = new ArrayList<>();
        boolean iAmAssigner = false;
        boolean anyCancellable = false;
        for (TaskEntity t : batch) {
            statuses.add(t.getStatus());
            if (myUid != null && myUid.equals(t.getAssignerId())) {
                iAmAssigner = true;
                if (!TaskStatusPolicy.isTerminal(t.getStatus())) {
                    anyCancellable = true;
                }
            }
        }
        int[] progress = TaskStatusPolicy.batchProgress(statuses);
        binding.tvDetailBatchSummary.setText(TaskTextFormatter.batchSummary(progress[0], progress[1], isVi));
        binding.btnDetailCancelAll.setVisibility(iAmAssigner && anyCancellable ? View.VISIBLE : View.GONE);

        LayoutInflater inflater = LayoutInflater.from(requireContext());
        for (TaskEntity t : batch) {
            LinearLayout row = new LinearLayout(requireContext());
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(android.view.Gravity.CENTER_VERTICAL);
            TextView name = new TextView(requireContext());
            name.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            name.setText(nameOr(t.getAssigneeName(), requireContext()) + " · " + TaskTextFormatter.statusLabel(
                    TaskStatusPolicy.labelFor(t.getStatus(), TaskStatusPolicy.actorOf(myUid, t.getAssignerId(),
                            t.getAssigneeId(), false)), isVi));
            row.addView(name);
            if (myUid != null && myUid.equals(t.getAssignerId())) {
                for (TaskStatusPolicy.Action action : TaskStatusPolicy.actionsFor(t.getStatus(),
                        TaskStatusPolicy.Actor.ASSIGNER)) {
                    MaterialButton btn = (MaterialButton) inflater.inflate(
                            R.layout.view_task_row_button, row, false);
                    btn.setText(TaskBubbleBinder.actionLabel(action));
                    btn.setEnabled(!t.isPendingSync());
                    btn.setOnClickListener(v -> TaskActionHandler.perform(requireContext(), viewModel, t, action));
                    row.addView(btn);
                }
            }
            binding.layoutDetailBatchRows.addView(row);
        }
    }

    /** Tải lại lịch sử khi thẻ đổi trạng thái (khoá theo statusChangedAt). */
    private void loadHistory(@NonNull TaskEntity task) {
        long key = task.getStatusChangedAt() ^ task.getTaskId().hashCode();
        if (key == lastHistoryKey) {
            return;
        }
        lastHistoryKey = key;
        viewModel.loadEvents(task.getChatId(), task.getTaskId(), new TaskRepository.EventsCallback() {
            @Override
            public void onLoaded(@NonNull List<TaskRepository.TaskEvent> events) {
                renderHistory(events);
            }

            @Override
            public void onError() {
                if (binding != null) {
                    binding.tvDetailHistoryEmpty.setVisibility(View.VISIBLE);
                    binding.tvDetailHistoryEmpty.setText(R.string.task_history_failed);
                }
            }
        });
    }

    private void renderHistory(@NonNull List<TaskRepository.TaskEvent> events) {
        if (binding == null || !isAdded()) {
            return;
        }
        Context ctx = requireContext();
        boolean isVi = AppLocale.isVietnamese(ctx);
        long now = System.currentTimeMillis();
        TimeZone zone = TimeZone.getDefault();
        binding.layoutDetailHistory.removeAllViews();
        binding.tvDetailHistoryEmpty.setVisibility(events.isEmpty() ? View.VISIBLE : View.GONE);
        binding.tvDetailHistoryEmpty.setText(R.string.task_history_empty);
        for (TaskRepository.TaskEvent e : events) {
            TextView line = new TextView(ctx);
            line.setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_BodySmall);
            String when = e.atMs > 0L ? TaskTimePolicy.formatClockAndDate(e.atMs, now, zone)
                    : getString(R.string.task_syncing);
            String actor = nameOr(e.actorName, ctx);
            String text = when + " · " + TaskTextFormatter.historySentence(actor, e.toStatus, isVi);
            if (e.note != null && !e.note.isEmpty()) {
                text = text + TaskTextFormatter.noteSuffix(e.toStatus, e.note, isVi);
            }
            line.setText(text);
            line.setPadding(0, 4, 0, 4);
            binding.layoutDetailHistory.addView(line);
        }
    }

    @NonNull
    private static String nameOr(@Nullable String name, @NonNull Context ctx) {
        return name != null && !name.trim().isEmpty() ? name.trim() : ctx.getString(R.string.task_someone);
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        binding = null;
    }
}
