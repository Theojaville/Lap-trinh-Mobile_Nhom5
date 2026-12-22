package com.prosumerchat.app.data.remote.firebase;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Thẻ 4 — Một dòng Nhật ký quản trị nhóm. Chỉ đọc trực tuyến, không lưu Room.
 */
public final class AuditLogEntry {

    @NonNull
    private final String logId;
    @NonNull
    private final String actorId;
    @Nullable
    private final String actorName;
    @NonNull
    private final String action;
    @Nullable
    private final String targetId;
    @Nullable
    private final String targetName;
    @Nullable
    private final String extra;
    private final long timestampMs;

    public AuditLogEntry(@NonNull String logId,
                         @NonNull String actorId,
                         @Nullable String actorName,
                         @NonNull String action,
                         @Nullable String targetId,
                         @Nullable String targetName,
                         @Nullable String extra,
                         long timestampMs) {
        this.logId = logId;
        this.actorId = actorId;
        this.actorName = actorName;
        this.action = action;
        this.targetId = targetId;
        this.targetName = targetName;
        this.extra = extra;
        this.timestampMs = timestampMs;
    }

    /** Dòng log mới (chưa có id / giờ server) để ghi cùng thao tác quản trị. */
    @NonNull
    public static AuditLogEntry draft(@NonNull String actorId,
                                      @Nullable String actorName,
                                      @NonNull String action,
                                      @Nullable String targetId,
                                      @Nullable String targetName,
                                      @Nullable String extra) {
        return new AuditLogEntry("", actorId, actorName, action, targetId, targetName, extra, 0L);
    }

    /** Dữ liệu ghi Firestore (không có {@code timestamp}: nơi ghi tự thêm giờ server). */
    @NonNull
    public Map<String, Object> toFirestoreFields() {
        Map<String, Object> map = new HashMap<>();
        map.put("actorId", actorId);
        map.put("actorName", AuditLogAction.clip(actorName, AuditLogAction.MAX_NAME_LENGTH));
        map.put("action", action);
        map.put("targetId", targetId);
        map.put("targetName", AuditLogAction.clip(targetName, AuditLogAction.MAX_NAME_LENGTH));
        map.put("extra", AuditLogAction.clip(extra, AuditLogAction.MAX_EXTRA_LENGTH));
        return map;
    }

    @NonNull
    public String getLogId() {
        return logId;
    }

    @NonNull
    public String getActorId() {
        return actorId;
    }

    @Nullable
    public String getActorName() {
        return actorName;
    }

    @NonNull
    public String getAction() {
        return action;
    }

    @Nullable
    public String getTargetId() {
        return targetId;
    }

    @Nullable
    public String getTargetName() {
        return targetName;
    }

    @Nullable
    public String getExtra() {
        return extra;
    }

    public long getTimestampMs() {
        return timestampMs;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof AuditLogEntry)) {
            return false;
        }
        AuditLogEntry that = (AuditLogEntry) o;
        return timestampMs == that.timestampMs
                && logId.equals(that.logId)
                && actorId.equals(that.actorId)
                && Objects.equals(actorName, that.actorName)
                && action.equals(that.action)
                && Objects.equals(targetId, that.targetId)
                && Objects.equals(targetName, that.targetName)
                && Objects.equals(extra, that.extra);
    }

    @Override
    public int hashCode() {
        return Objects.hash(logId, actorId, actorName, action, targetId, targetName, extra, timestampMs);
    }
}
