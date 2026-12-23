package com.prosumerchat.app.task;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Thẻ 7 — Máy trạng thái của thẻ việc (giống hệt luật trong firestore.rules để unit test thay cho Emulator).
 *
 * <pre>
 * ASSIGNED ─► ACCEPTED ─► IN_PROGRESS ─► IN_REVIEW ─► DONE
 *    │                                     │   ▲
 *    ▼                                     ▼   │
 * DECLINED                               REVISING
 * CANCELLED ◄── người giao huỷ (mọi bước trước DONE)
 * NEEDS_REASSIGN ◄── người nhận rời / bị xoá khỏi nhóm
 * DECLINED / NEEDS_REASSIGN ─► ASSIGNED (người giao giao lại)
 * </pre>
 */
public final class TaskStatusPolicy {

    public static final String ASSIGNED = "ASSIGNED";
    public static final String ACCEPTED = "ACCEPTED";
    public static final String IN_PROGRESS = "IN_PROGRESS";
    public static final String IN_REVIEW = "IN_REVIEW";
    public static final String REVISING = "REVISING";
    public static final String DONE = "DONE";
    public static final String DECLINED = "DECLINED";
    public static final String CANCELLED = "CANCELLED";
    public static final String NEEDS_REASSIGN = "NEEDS_REASSIGN";

    public static final List<String> ALL_STATUSES = Collections.unmodifiableList(Arrays.asList(
            ASSIGNED, ACCEPTED, IN_PROGRESS, IN_REVIEW, REVISING, DONE, DECLINED, CANCELLED, NEEDS_REASSIGN));

    public static final int MAX_TITLE_LENGTH = 120;
    public static final int MAX_DESCRIPTION_LENGTH = 2000;
    public static final int MAX_DECLINE_REASON_LENGTH = 300;
    /** Chống spam: tối đa 20 thẻ đang mở từ một người giao tới cùng một người nhận. */
    public static final int MAX_OPEN_TASKS_PER_PAIR = 20;
    /** Giao hàng loạt tối đa bao nhiêu người một lần (rules giới hạn số lần đọc tài liệu trong một batch). */
    public static final int MAX_BATCH_ASSIGNEES = 10;
    /** Số thẻ tối đa chuyển "Cần giao lại" trong một batch xoá / rời nhóm. */
    public static final int MAX_REASSIGN_PER_BATCH = 10;

    /** Vai trò của người đang xem / thao tác đối với một thẻ. */
    public enum Actor { ASSIGNER, ASSIGNEE, CHAT_ADMIN, OTHER }

    /** Một nút thao tác hiển thị trên thẻ. */
    public enum Action {
        ACCEPT(ACCEPTED),
        DECLINE(DECLINED),
        START(IN_PROGRESS),
        SUBMIT(IN_REVIEW),
        APPROVE(DONE),
        REQUEST_CHANGES(REVISING),
        CANCEL(CANCELLED),
        REASSIGN(ASSIGNED);

        @NonNull
        public final String toStatus;

        Action(@NonNull String toStatus) {
            this.toStatus = toStatus;
        }
    }

    private static final Set<String> ASSIGNEE_ARROWS = new HashSet<>(Arrays.asList(
            ASSIGNED + ">" + ACCEPTED,
            ASSIGNED + ">" + DECLINED,
            ACCEPTED + ">" + IN_PROGRESS,
            IN_PROGRESS + ">" + IN_REVIEW,
            REVISING + ">" + IN_REVIEW));

    private static final Set<String> ASSIGNER_REVIEW_ARROWS = new HashSet<>(Arrays.asList(
            IN_REVIEW + ">" + DONE,
            IN_REVIEW + ">" + REVISING));

    private TaskStatusPolicy() {
    }

    public static boolean isKnown(@Nullable String status) {
        return status != null && ALL_STATUSES.contains(status);
    }

    /** Đã hoàn thành và Đã huỷ là trạng thái cuối. */
    public static boolean isTerminal(@Nullable String status) {
        return DONE.equals(status) || CANCELLED.equals(status);
    }

    /** Thẻ còn "mở" (tính vào hạn mức 20 thẻ, nhận nhắc hạn, chuyển Cần giao lại khi rời nhóm). */
    public static boolean isOpen(@Nullable String status) {
        return isKnown(status) && !isTerminal(status) && !DECLINED.equals(status) && !NEEDS_REASSIGN.equals(status);
    }

    /** Người nhận đang phải làm (cần nhắc hạn chót). */
    public static boolean isAwaitingAssignee(@Nullable String status) {
        return ASSIGNED.equals(status) || ACCEPTED.equals(status) || IN_PROGRESS.equals(status)
                || REVISING.equals(status);
    }

    @NonNull
    public static Actor actorOf(@Nullable String uid, @Nullable String assignerId, @Nullable String assigneeId,
                                boolean isChatAdmin) {
        if (uid == null || uid.isEmpty()) {
            return Actor.OTHER;
        }
        if (uid.equals(assignerId)) {
            return Actor.ASSIGNER;
        }
        if (uid.equals(assigneeId)) {
            return Actor.ASSIGNEE;
        }
        return isChatAdmin ? Actor.CHAT_ADMIN : Actor.OTHER;
    }

    /**
     * Có được chuyển {@code from} → {@code to} không.
     *
     * @param expectedFrom trạng thái người thao tác đã thấy (gửi kèm {@code fromStatus});
     *                     lệch với trạng thái trên server → từ chối (hai người cùng bấm khi offline).
     */
    public static boolean canTransition(@Nullable String from, @Nullable String to, @NonNull Actor actor,
                                        @Nullable String expectedFrom) {
        if (!isKnown(from) || !isKnown(to) || from.equals(to)) {
            return false;
        }
        if (!Objects.equals(from, expectedFrom)) {
            return false;
        }
        if (isTerminal(from)) {
            return false;
        }
        String arrow = from + ">" + to;
        switch (actor) {
            case ASSIGNEE:
                // Người nhận tự rời nhóm -> thẻ đang mở của họ chuyển Cần giao lại
                return ASSIGNEE_ARROWS.contains(arrow) || (NEEDS_REASSIGN.equals(to) && isOpen(from));
            case ASSIGNER:
                if (ASSIGNER_REVIEW_ARROWS.contains(arrow)) {
                    return true;
                }
                if (CANCELLED.equals(to)) {
                    return true;
                }
                return ASSIGNED.equals(to) && (DECLINED.equals(from) || NEEDS_REASSIGN.equals(from));
            case CHAT_ADMIN:
                // OWNER / MODERATOR xoá người nhận khỏi nhóm → thẻ chuyển Cần giao lại
                return NEEDS_REASSIGN.equals(to) && isOpen(from);
            case OTHER:
            default:
                return false;
        }
    }

    /** Các nút thao tác hiển thị cho người đang xem, theo thứ tự hiển thị. */
    @NonNull
    public static List<Action> actionsFor(@Nullable String status, @NonNull Actor actor) {
        List<Action> out = new ArrayList<>();
        if (!isKnown(status) || isTerminal(status)) {
            return out;
        }
        if (actor == Actor.ASSIGNEE) {
            if (ASSIGNED.equals(status)) {
                out.add(Action.ACCEPT);
                out.add(Action.DECLINE);
            } else if (ACCEPTED.equals(status)) {
                out.add(Action.START);
            } else if (IN_PROGRESS.equals(status) || REVISING.equals(status)) {
                out.add(Action.SUBMIT);
            }
        } else if (actor == Actor.ASSIGNER) {
            if (IN_REVIEW.equals(status)) {
                out.add(Action.APPROVE);
                out.add(Action.REQUEST_CHANGES);
            }
            if (DECLINED.equals(status) || NEEDS_REASSIGN.equals(status)) {
                out.add(Action.REASSIGN);
            }
            out.add(Action.CANCEL);
        }
        return out;
    }

    /** Khoá chuỗi nhãn trạng thái theo người xem (cùng IN_REVIEW: "Chờ phản hồi từ bạn" / "Đang chờ duyệt"). */
    public enum Label {
        ASSIGNED, ACCEPTED, IN_PROGRESS, REVIEW_FOR_ASSIGNER, REVIEW_FOR_ASSIGNEE, REVIEW_FOR_OTHER,
        REVISING, DONE, DECLINED, CANCELLED, NEEDS_REASSIGN, UNKNOWN
    }

    @NonNull
    public static Label labelFor(@Nullable String status, @NonNull Actor viewer) {
        if (status == null) {
            return Label.UNKNOWN;
        }
        switch (status) {
            case ASSIGNED:
                return Label.ASSIGNED;
            case ACCEPTED:
                return Label.ACCEPTED;
            case IN_PROGRESS:
                return Label.IN_PROGRESS;
            case IN_REVIEW:
                if (viewer == Actor.ASSIGNER) {
                    return Label.REVIEW_FOR_ASSIGNER;
                }
                return viewer == Actor.ASSIGNEE ? Label.REVIEW_FOR_ASSIGNEE : Label.REVIEW_FOR_OTHER;
            case REVISING:
                return Label.REVISING;
            case DONE:
                return Label.DONE;
            case DECLINED:
                return Label.DECLINED;
            case CANCELLED:
                return Label.CANCELLED;
            case NEEDS_REASSIGN:
                return Label.NEEDS_REASSIGN;
            default:
                return Label.UNKNOWN;
        }
    }

    /** Tiến độ tổng của giao hàng loạt: [số đã xong, tổng số thẻ chưa huỷ]. */
    @NonNull
    public static int[] batchProgress(@Nullable List<String> statuses) {
        int done = 0;
        int total = 0;
        if (statuses != null) {
            for (String s : statuses) {
                if (CANCELLED.equals(s)) {
                    continue;
                }
                total++;
                if (DONE.equals(s)) {
                    done++;
                }
            }
        }
        return new int[]{done, total};
    }

    /** Cắt khoảng trắng, gộp dòng trống, giới hạn độ dài; trả null nếu rỗng. */
    @Nullable
    public static String cleanText(@Nullable String raw, int maxLength) {
        if (raw == null) {
            return null;
        }
        String s = raw.trim();
        if (s.isEmpty()) {
            return null;
        }
        if (s.length() > maxLength) {
            s = s.substring(0, maxLength).trim();
        }
        return s;
    }

    /** Tiêu đề hợp lệ: có chữ, một dòng (xuống dòng thành khoảng trắng). */
    @Nullable
    public static String cleanTitle(@Nullable String raw) {
        if (raw == null) {
            return null;
        }
        return cleanText(raw.replace('\n', ' ').replace('\r', ' ').replaceAll("\\s+", " "), MAX_TITLE_LENGTH);
    }

    public static boolean canCreateMore(int openTasksFromAssignerToAssignee) {
        return openTasksFromAssignerToAssignee < MAX_OPEN_TASKS_PER_PAIR;
    }
}
