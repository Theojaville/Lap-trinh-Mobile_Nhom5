package com.prosumerchat.app.ui.group;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.prosumerchat.app.data.remote.firebase.AuditLogAction;
import com.prosumerchat.app.data.remote.firebase.AuditLogEntry;

import java.util.Map;

/**
 * Thẻ 4 — Tạo câu mô tả cho một dòng Nhật ký quản trị ("An đã bổ nhiệm Bình làm quản trị viên").
 * Ưu tiên tên hiện tại của thành viên, sau đó tên lưu lúc ghi log, cuối cùng "Một thành viên".
 * Thuần Java để unit test; tên được bọc trong {@link #NAME_START}/{@link #NAME_END} để UI tô đậm.
 */
public final class AuditLogFormatter {

    /** Ký tự đánh dấu đầu/cuối tên (UI đổi thành chữ đậm rồi xoá ký tự). */
    public static final char NAME_START = '\u0002';
    public static final char NAME_END = '\u0003';

    private AuditLogFormatter() {
    }

    @NonNull
    public static String format(@NonNull AuditLogEntry entry,
                                @Nullable Map<String, String> currentNames,
                                boolean isVietnamese) {
        String actor = mark(resolveName(entry.getActorId(), entry.getActorName(), currentNames, isVietnamese));
        String target = mark(resolveName(entry.getTargetId(), entry.getTargetName(), currentNames, isVietnamese));
        String extra = entry.getExtra() != null ? entry.getExtra().trim() : "";
        String action = entry.getAction();
        if (isVietnamese) {
            switch (action) {
                case AuditLogAction.MEMBER_ADDED:
                    return actor + " đã thêm " + target + " vào nhóm";
                case AuditLogAction.MEMBER_REMOVED:
                    return actor + " đã xoá " + target + " khỏi nhóm";
                case AuditLogAction.MEMBER_LEFT:
                    return actor + " đã rời nhóm";
                case AuditLogAction.MODERATOR_ASSIGNED:
                    return actor + " đã bổ nhiệm " + target + " làm quản trị viên";
                case AuditLogAction.MODERATOR_REVOKED:
                    return actor + " đã bãi nhiệm quản trị viên " + target;
                case AuditLogAction.OWNER_TRANSFERRED:
                    return actor + " đã chuyển quyền trưởng nhóm cho " + target;
                case AuditLogAction.ANNOUNCEMENT_ON:
                    return actor + " đã bật chế độ chỉ quản trị viên được nhắn";
                case AuditLogAction.ANNOUNCEMENT_OFF:
                    return actor + " đã tắt chế độ chỉ quản trị viên được nhắn";
                case AuditLogAction.SECURE_ON:
                    return actor + " đã bật nhóm bảo mật";
                case AuditLogAction.SECURE_OFF:
                    return actor + " đã tắt nhóm bảo mật";
                case AuditLogAction.NO_FORWARD_ON:
                    return actor + " đã bật chặn chuyển tiếp";
                case AuditLogAction.NO_FORWARD_OFF:
                    return actor + " đã tắt chặn chuyển tiếp";
                case AuditLogAction.ADMIN_ONLY_TASKS_ON:
                    return actor + " đã bật chỉ quản trị viên được giao việc";
                case AuditLogAction.ADMIN_ONLY_TASKS_OFF:
                    return actor + " đã tắt chỉ quản trị viên được giao việc";
                case AuditLogAction.TITLE_CHANGED:
                    return extra.isEmpty()
                            ? actor + " đã đổi tên nhóm"
                            : actor + " đã đổi tên nhóm thành \"" + extra + "\"";
                case AuditLogAction.AVATAR_CHANGED:
                    return actor + " đã đổi ảnh nhóm";
                case AuditLogAction.MESSAGE_PINNED:
                    return extra.isEmpty()
                            ? actor + " đã ghim một tin nhắn"
                            : actor + " đã ghim tin nhắn: \"" + extra + "\"";
                case AuditLogAction.MESSAGE_UNPINNED:
                    return extra.isEmpty()
                            ? actor + " đã bỏ ghim một tin nhắn"
                            : actor + " đã bỏ ghim tin nhắn: \"" + extra + "\"";
                case AuditLogAction.MESSAGE_DELETED:
                    return entry.getTargetId() != null
                            ? actor + " đã xoá một tin nhắn vi phạm của " + target
                            : actor + " đã xoá một tin nhắn vi phạm";
                default:
                    return actor + " đã thực hiện một thao tác quản trị";
            }
        }
        switch (action) {
            case AuditLogAction.MEMBER_ADDED:
                return actor + " added " + target + " to the group";
            case AuditLogAction.MEMBER_REMOVED:
                return actor + " removed " + target + " from the group";
            case AuditLogAction.MEMBER_LEFT:
                return actor + " left the group";
            case AuditLogAction.MODERATOR_ASSIGNED:
                return actor + " made " + target + " a moderator";
            case AuditLogAction.MODERATOR_REVOKED:
                return actor + " removed " + target + " as moderator";
            case AuditLogAction.OWNER_TRANSFERRED:
                return actor + " transferred group ownership to " + target;
            case AuditLogAction.ANNOUNCEMENT_ON:
                return actor + " turned on admins-only messaging";
            case AuditLogAction.ANNOUNCEMENT_OFF:
                return actor + " turned off admins-only messaging";
            case AuditLogAction.SECURE_ON:
                return actor + " turned on secure group";
            case AuditLogAction.SECURE_OFF:
                return actor + " turned off secure group";
            case AuditLogAction.NO_FORWARD_ON:
                return actor + " turned on forward blocking";
            case AuditLogAction.NO_FORWARD_OFF:
                return actor + " turned off forward blocking";
            case AuditLogAction.ADMIN_ONLY_TASKS_ON:
                return actor + " limited task assignment to admins";
            case AuditLogAction.ADMIN_ONLY_TASKS_OFF:
                return actor + " let all members assign tasks";
            case AuditLogAction.TITLE_CHANGED:
                return extra.isEmpty()
                        ? actor + " renamed the group"
                        : actor + " renamed the group to \"" + extra + "\"";
            case AuditLogAction.AVATAR_CHANGED:
                return actor + " changed the group photo";
            case AuditLogAction.MESSAGE_PINNED:
                return extra.isEmpty()
                        ? actor + " pinned a message"
                        : actor + " pinned a message: \"" + extra + "\"";
            case AuditLogAction.MESSAGE_UNPINNED:
                return extra.isEmpty()
                        ? actor + " unpinned a message"
                        : actor + " unpinned a message: \"" + extra + "\"";
            case AuditLogAction.MESSAGE_DELETED:
                return entry.getTargetId() != null
                        ? actor + " deleted a violating message from " + target
                        : actor + " deleted a violating message";
            default:
                return actor + " performed an admin action";
        }
    }

    /** Bỏ ký tự đánh dấu tên (dùng cho mô tả trợ năng hoặc test). */
    @NonNull
    public static String plain(@NonNull String formatted) {
        return formatted.replace(String.valueOf(NAME_START), "").replace(String.valueOf(NAME_END), "");
    }

    @NonNull
    static String resolveName(@Nullable String uid,
                              @Nullable String storedName,
                              @Nullable Map<String, String> currentNames,
                              boolean isVietnamese) {
        if (uid != null && currentNames != null) {
            String current = currentNames.get(uid);
            if (current != null && !current.trim().isEmpty() && !current.trim().equals(uid)) {
                return current.trim();
            }
        }
        if (storedName != null && !storedName.trim().isEmpty()) {
            return storedName.trim();
        }
        return isVietnamese ? "Một thành viên" : "A member";
    }

    @NonNull
    private static String mark(@NonNull String name) {
        return NAME_START + name + NAME_END;
    }
}
