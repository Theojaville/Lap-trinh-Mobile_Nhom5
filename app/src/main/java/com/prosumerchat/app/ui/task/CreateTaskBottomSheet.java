package com.prosumerchat.app.ui.task;

import android.os.Bundle;
import android.text.format.DateFormat;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.lifecycle.ViewModelProvider;

import com.google.android.material.bottomsheet.BottomSheetDialogFragment;
import com.google.android.material.chip.Chip;
import com.google.android.material.datepicker.CalendarConstraints;
import com.google.android.material.datepicker.DateValidatorPointForward;
import com.google.android.material.datepicker.MaterialDatePicker;
import com.google.android.material.timepicker.MaterialTimePicker;
import com.google.android.material.timepicker.TimeFormat;
import com.prosumerchat.app.R;
import com.prosumerchat.app.data.repository.TaskRepository;
import com.prosumerchat.app.databinding.BottomSheetCreateTaskBinding;
import com.prosumerchat.app.task.ServerClock;
import com.prosumerchat.app.task.TaskStatusPolicy;
import com.prosumerchat.app.task.TaskTimePolicy;
import com.prosumerchat.app.util.AppLocale;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.TimeZone;

/**
 * Thẻ 7 — Form "Giao việc": tiêu đề, mô tả, người nhận (nhóm chọn nhiều → giao hàng loạt), hạn chót.
 * Hạn chót chọn theo múi giờ của người giao rồi đổi ra thời điểm chung; chỉ chọn ngày → 23:59 giờ người giao.
 */
public class CreateTaskBottomSheet extends BottomSheetDialogFragment {

    private static final String ARG_CHAT_ID = "chat_id";
    private static final String ARG_DESCRIPTION = "description";
    private static final String ARG_SOURCE_MESSAGE_ID = "source_message_id";
    private static final String ARG_SECURE = "secure";
    private static final String STATE_YEAR = "y";
    private static final String STATE_MONTH = "m";
    private static final String STATE_DAY = "d";
    private static final String STATE_HOUR = "h";
    private static final String STATE_MINUTE = "min";

    private BottomSheetCreateTaskBinding binding;
    private TaskViewModel viewModel;
    private String chatId = "";
    private final List<TaskRepository.Assignee> candidates = new ArrayList<>();

    private int dueYear = -1;
    private int dueMonth;
    private int dueDay;
    private int dueHour = -1;
    private int dueMinute;

    @NonNull
    public static CreateTaskBottomSheet newInstance(@NonNull String chatId, @Nullable String prefillDescription,
                                                    @Nullable String sourceMessageId, boolean secureChat) {
        CreateTaskBottomSheet sheet = new CreateTaskBottomSheet();
        Bundle args = new Bundle();
        args.putString(ARG_CHAT_ID, chatId);
        args.putString(ARG_DESCRIPTION, prefillDescription);
        args.putString(ARG_SOURCE_MESSAGE_ID, sourceMessageId);
        args.putBoolean(ARG_SECURE, secureChat);
        sheet.setArguments(args);
        return sheet;
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        binding = BottomSheetCreateTaskBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        Bundle args = requireArguments();
        chatId = args.getString(ARG_CHAT_ID, "");
        viewModel = new ViewModelProvider(requireParentFragment()).get(TaskViewModel.class);

        if (savedInstanceState == null) {
            String prefill = args.getString(ARG_DESCRIPTION);
            if (prefill != null) {
                binding.etTaskDescription.setText(prefill);
            }
        } else {
            dueYear = savedInstanceState.getInt(STATE_YEAR, -1);
            dueMonth = savedInstanceState.getInt(STATE_MONTH, 0);
            dueDay = savedInstanceState.getInt(STATE_DAY, 0);
            dueHour = savedInstanceState.getInt(STATE_HOUR, -1);
            dueMinute = savedInstanceState.getInt(STATE_MINUTE, 0);
        }

        binding.btnTaskPickDate.setOnClickListener(v -> pickDate());
        binding.btnTaskPickTime.setOnClickListener(v -> pickTime());
        binding.btnTaskClearDue.setOnClickListener(v -> {
            dueYear = -1;
            dueHour = -1;
            renderDue();
        });
        binding.btnTaskCreate.setOnClickListener(v -> submit());
        renderDue();

        viewModel.loadAssignableMembers(chatId, members -> {
            if (binding == null) {
                return;
            }
            candidates.clear();
            candidates.addAll(members);
            renderCandidates();
        });
    }

    @Override
    public void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putInt(STATE_YEAR, dueYear);
        outState.putInt(STATE_MONTH, dueMonth);
        outState.putInt(STATE_DAY, dueDay);
        outState.putInt(STATE_HOUR, dueHour);
        outState.putInt(STATE_MINUTE, dueMinute);
    }

    private void renderCandidates() {
        binding.chipGroupAssignees.removeAllViews();
        boolean single = candidates.size() == 1;
        binding.tvTaskNoMembers.setVisibility(candidates.isEmpty() ? View.VISIBLE : View.GONE);
        binding.chipGroupAssignees.setSingleSelection(false);
        for (TaskRepository.Assignee a : candidates) {
            Chip chip = new Chip(requireContext(), null,
                    com.google.android.material.R.attr.chipStyle);
            chip.setText(a.name);
            chip.setCheckable(true);
            chip.setCheckedIconVisible(true);
            chip.setTag(a.uid);
            chip.setChecked(single);
            chip.setOnCheckedChangeListener((button, checked) -> {
                if (checked && selectedAssignees().size() > TaskStatusPolicy.MAX_BATCH_ASSIGNEES) {
                    button.setChecked(false);
                    binding.tvTaskNoMembers.setText(getString(R.string.task_err_too_many_assignees,
                            TaskStatusPolicy.MAX_BATCH_ASSIGNEES));
                    binding.tvTaskNoMembers.setVisibility(View.VISIBLE);
                }
            });
            binding.chipGroupAssignees.addView(chip);
        }
    }

    @NonNull
    private List<TaskRepository.Assignee> selectedAssignees() {
        List<TaskRepository.Assignee> out = new ArrayList<>();
        for (int i = 0; i < binding.chipGroupAssignees.getChildCount(); i++) {
            View child = binding.chipGroupAssignees.getChildAt(i);
            if (child instanceof Chip && ((Chip) child).isChecked()) {
                Object uid = child.getTag();
                for (TaskRepository.Assignee a : candidates) {
                    if (a.uid.equals(uid)) {
                        out.add(a);
                    }
                }
            }
        }
        return out;
    }

    private void pickDate() {
        // MaterialDatePicker trả về nửa đêm UTC của ngày được chọn
        long todayUtc = MaterialDatePicker.todayInUtcMilliseconds();
        MaterialDatePicker<Long> picker = MaterialDatePicker.Builder.datePicker()
                .setTitleText(R.string.task_pick_date)
                .setSelection(dueYear >= 0 ? utcMidnight(dueYear, dueMonth, dueDay) : todayUtc)
                .setCalendarConstraints(new CalendarConstraints.Builder()
                        .setValidator(DateValidatorPointForward.from(todayUtc))
                        .build())
                .build();
        picker.addOnPositiveButtonClickListener(selection -> {
            if (selection == null) {
                return;
            }
            Calendar utc = Calendar.getInstance(TimeZone.getTimeZone("UTC"));
            utc.setTimeInMillis(selection);
            dueYear = utc.get(Calendar.YEAR);
            dueMonth = utc.get(Calendar.MONTH);
            dueDay = utc.get(Calendar.DAY_OF_MONTH);
            renderDue();
        });
        picker.show(getChildFragmentManager(), "task_due_date");
    }

    private static long utcMidnight(int y, int m, int d) {
        Calendar utc = Calendar.getInstance(TimeZone.getTimeZone("UTC"));
        utc.clear();
        utc.set(y, m, d, 0, 0, 0);
        return utc.getTimeInMillis();
    }

    private void pickTime() {
        MaterialTimePicker picker = new MaterialTimePicker.Builder()
                .setTimeFormat(DateFormat.is24HourFormat(requireContext()) ? TimeFormat.CLOCK_24H : TimeFormat.CLOCK_12H)
                .setHour(dueHour >= 0 ? dueHour : 17)
                .setMinute(dueHour >= 0 ? dueMinute : 0)
                .setTitleText(R.string.task_pick_time)
                .build();
        picker.addOnPositiveButtonClickListener(v -> {
            dueHour = picker.getHour();
            dueMinute = picker.getMinute();
            renderDue();
        });
        picker.show(getChildFragmentManager(), "task_due_time");
    }

    /** Thời điểm chung theo múi giờ của người giao (máy này); 0 = không có hạn. */
    private long computeDueAt() {
        if (dueYear < 0) {
            return 0L;
        }
        TimeZone zone = TimeZone.getDefault();
        return dueHour >= 0
                ? TaskTimePolicy.dueAtFromLocal(dueYear, dueMonth, dueDay, dueHour, dueMinute, zone)
                : TaskTimePolicy.endOfDay(dueYear, dueMonth, dueDay, zone);
    }

    private void renderDue() {
        if (binding == null) {
            return;
        }
        boolean hasDate = dueYear >= 0;
        binding.btnTaskPickTime.setEnabled(hasDate);
        binding.btnTaskClearDue.setVisibility(hasDate ? View.VISIBLE : View.GONE);
        if (!hasDate) {
            binding.tvTaskDuePreview.setText(R.string.task_no_due);
            return;
        }
        long dueAt = computeDueAt();
        boolean isVi = AppLocale.isVietnamese(requireContext());
        String text = TaskTimePolicy.formatClockAndDate(dueAt, System.currentTimeMillis(), TimeZone.getDefault());
        binding.tvTaskDuePreview.setText(getString(dueHour >= 0 ? R.string.task_due_preview
                : R.string.task_due_preview_end_of_day, text) + " · "
                + TaskTimePolicy.formatRemaining(dueAt, ServerClock.getInstance(requireContext()).nowMs(), isVi));
    }

    private void submit() {
        String title = TaskStatusPolicy.cleanTitle(binding.etTaskTitle.getText() != null
                ? binding.etTaskTitle.getText().toString() : null);
        if (title == null) {
            binding.tilTaskTitle.setError(getString(R.string.task_err_title_required));
            return;
        }
        binding.tilTaskTitle.setError(null);
        List<TaskRepository.Assignee> assignees = selectedAssignees();
        if (assignees.isEmpty()) {
            binding.tvTaskNoMembers.setText(R.string.task_err_assignee_required);
            binding.tvTaskNoMembers.setVisibility(View.VISIBLE);
            return;
        }
        long dueAt = computeDueAt();
        if (dueAt > 0L && dueAt <= ServerClock.getInstance(requireContext()).nowMs()) {
            binding.tvTaskDuePreview.setText(R.string.task_err_due_past);
            return;
        }
        String description = binding.etTaskDescription.getText() != null
                ? binding.etTaskDescription.getText().toString() : null;
        Bundle args = requireArguments();
        viewModel.createTasks(new TaskRepository.CreateRequest(chatId, title, description, assignees, dueAt,
                dueAt > 0L ? TimeZone.getDefault().getID() : null,
                args.getString(ARG_SOURCE_MESSAGE_ID), args.getBoolean(ARG_SECURE, false)));
        dismissAllowingStateLoss();
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        binding = null;
    }
}
