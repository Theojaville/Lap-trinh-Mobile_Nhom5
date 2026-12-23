package com.prosumerchat.app.task;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * Thẻ 7 — Câu chữ vi / en cho thẻ việc (thuần Java để dùng trong Worker và unit test).
 * Dòng thông báo trong chat không ghi cứng giờ: giờ luôn do máy người xem tự đổi khi hiển thị.
 */
public final class TaskTextFormatter {

    private TaskTextFormatter() {
    }

    @NonNull
    public static String statusLabel(@NonNull TaskStatusPolicy.Label label, boolean isVi) {
        switch (label) {
            case ASSIGNED:
                return isVi ? "Đã giao" : "Assigned";
            case ACCEPTED:
                return isVi ? "Đã nhận" : "Accepted";
            case IN_PROGRESS:
                return isVi ? "Đang làm" : "In progress";
            case REVIEW_FOR_ASSIGNER:
                return isVi ? "Chờ phản hồi từ bạn" : "Waiting for your review";
            case REVIEW_FOR_ASSIGNEE:
                return isVi ? "Đang chờ duyệt" : "Waiting for review";
            case REVIEW_FOR_OTHER:
                return isVi ? "Chờ phản hồi" : "In review";
            case REVISING:
                return isVi ? "Đang chỉnh sửa" : "Revising";
            case DONE:
                return isVi ? "Đã hoàn thành" : "Done";
            case DECLINED:
                return isVi ? "Đã từ chối" : "Declined";
            case CANCELLED:
                return isVi ? "Đã huỷ" : "Cancelled";
            case NEEDS_REASSIGN:
                return isVi ? "Cần giao lại" : "Needs reassignment";
            case UNKNOWN:
            default:
                return isVi ? "Không rõ" : "Unknown";
        }
    }

    /** Nhãn trung tính (không theo người xem) dùng trong câu thông báo. */
    @NonNull
    public static String neutralStatus(@Nullable String status, boolean isVi) {
        return statusLabel(TaskStatusPolicy.labelFor(status, TaskStatusPolicy.Actor.OTHER), isVi);
    }

    /**
     * Dòng nhỏ trong chat / thông báo: "Bình đã nhận “Chuẩn bị slide”", "An đã giao việc “X”".
     *
     * @param title null khi nhóm bảo mật (không lộ tiêu đề)
     */
    @NonNull
    public static String changeSentence(@NonNull String actor, @Nullable String title, @Nullable String toStatus,
                                        boolean isVi) {
        String quoted = title != null && !title.trim().isEmpty()
                ? " “" + title.trim() + "”"
                : (isVi ? " một việc" : " a task");
        // Tiếng Việt: "việc “X”" khi có tiêu đề, "một việc" khi ẩn tiêu đề (tránh "nhận việc một việc")
        String vi = title != null && !title.trim().isEmpty() ? " việc “" + title.trim() + "”" : " một việc";
        if (toStatus == null) {
            return actor;
        }
        switch (toStatus) {
            case TaskStatusPolicy.ASSIGNED:
                return isVi ? actor + " đã giao" + vi : actor + " assigned" + quoted;
            case TaskStatusPolicy.ACCEPTED:
                return isVi ? actor + " đã nhận" + vi : actor + " accepted" + quoted;
            case TaskStatusPolicy.DECLINED:
                return isVi ? actor + " đã từ chối" + vi : actor + " declined" + quoted;
            case TaskStatusPolicy.IN_PROGRESS:
                return isVi ? actor + " đã bắt đầu làm" + vi : actor + " started" + quoted;
            case TaskStatusPolicy.IN_REVIEW:
                return isVi ? actor + " đã gửi duyệt" + vi : actor + " submitted" + quoted + " for review";
            case TaskStatusPolicy.REVISING:
                return isVi ? actor + " đã yêu cầu sửa" + vi : actor + " requested changes on" + quoted;
            case TaskStatusPolicy.DONE:
                return isVi ? actor + " đã duyệt xong" + vi : actor + " approved" + quoted;
            case TaskStatusPolicy.CANCELLED:
                return isVi ? actor + " đã huỷ" + vi : actor + " cancelled" + quoted;
            case TaskStatusPolicy.NEEDS_REASSIGN:
                if (title == null || title.trim().isEmpty()) {
                    return isVi ? "Một việc cần giao lại" : "A task needs reassignment";
                }
                return isVi ? quoted.trim() + " cần giao lại" : quoted.trim() + " needs reassignment";
            default:
                return isVi ? actor + " đã cập nhật" + vi : actor + " updated" + quoted;
        }
    }

    /** Tóm tắt giao hàng loạt: "2/3 hoàn thành". */
    @NonNull
    public static String batchSummary(int done, int total, boolean isVi) {
        return isVi ? done + "/" + total + " hoàn thành" : done + "/" + total + " done";
    }

    /** Một dòng lịch sử trong màn chi tiết (không lặp lại tiêu đề): "Bình đã nhận việc". */
    @NonNull
    public static String historySentence(@NonNull String actor, @Nullable String toStatus, boolean isVi) {
        if (toStatus == null) {
            return actor;
        }
        switch (toStatus) {
            case TaskStatusPolicy.ASSIGNED:
                return isVi ? actor + " đã giao việc" : actor + " assigned the task";
            case TaskStatusPolicy.ACCEPTED:
                return isVi ? actor + " đã nhận việc" : actor + " accepted";
            case TaskStatusPolicy.DECLINED:
                return isVi ? actor + " đã từ chối" : actor + " declined";
            case TaskStatusPolicy.IN_PROGRESS:
                return isVi ? actor + " đã bắt đầu làm" : actor + " started working";
            case TaskStatusPolicy.IN_REVIEW:
                return isVi ? actor + " đã gửi duyệt" : actor + " submitted for review";
            case TaskStatusPolicy.REVISING:
                return isVi ? actor + " đã yêu cầu sửa" : actor + " requested changes";
            case TaskStatusPolicy.DONE:
                return isVi ? actor + " đã duyệt xong" : actor + " approved";
            case TaskStatusPolicy.CANCELLED:
                return isVi ? actor + " đã huỷ việc" : actor + " cancelled the task";
            case TaskStatusPolicy.NEEDS_REASSIGN:
                return isVi ? "Chuyển sang Cần giao lại" : "Moved to Needs reassignment";
            default:
                return isVi ? actor + " đã cập nhật" : actor + " updated the task";
        }
    }

    /** Phần đuôi ghi chú của một dòng lịch sử: lý do từ chối hoặc tên người nhận khi giao / giao lại. */
    @NonNull
    public static String noteSuffix(@Nullable String toStatus, @Nullable String note, boolean isVi) {
        if (note == null || note.trim().isEmpty()) {
            return "";
        }
        if (TaskStatusPolicy.DECLINED.equals(toStatus)) {
            return isVi ? " — lý do: " + note.trim() : " — reason: " + note.trim();
        }
        if (TaskStatusPolicy.ASSIGNED.equals(toStatus)) {
            return isVi ? " cho " + note.trim() : " to " + note.trim();
        }
        return " — " + note.trim();
    }
}
