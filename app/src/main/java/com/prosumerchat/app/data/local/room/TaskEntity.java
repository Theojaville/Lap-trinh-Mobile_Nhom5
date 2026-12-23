package com.prosumerchat.app.data.local.room;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.room.Entity;
import androidx.room.Index;
import androidx.room.PrimaryKey;

/**
 * Thẻ 7 — Bản sao offline của /chats/{chatId}/tasks/{taskId}.
 * Mọi mốc thời gian là epoch ms UTC; {@code statusChangedAt == 0} nghĩa là server chưa xác nhận ("Đang đồng bộ").
 */
@Entity(
        tableName = "tasks",
        indices = {
                @Index(value = {"chatId"}),
                @Index(value = {"assigneeId"}),
                @Index(value = {"batchId"})
        }
)
public class TaskEntity {

    @PrimaryKey
    @NonNull
    private String taskId = "";
    @NonNull
    private String chatId = "";
    @NonNull
    private String title = "";
    @Nullable
    private String description;
    @NonNull
    private String assignerId = "";
    @Nullable
    private String assignerName;
    @NonNull
    private String assigneeId = "";
    @Nullable
    private String assigneeName;
    @Nullable
    private String batchId;
    /** 0 = không có hạn chót. */
    private long dueAt;
    @Nullable
    private String dueZoneId;
    @NonNull
    private String status = "ASSIGNED";
    @Nullable
    private String declineReason;
    @Nullable
    private String lastActorId;
    @Nullable
    private String lastActorName;
    @Nullable
    private String sourceMessageId;
    private long statusChangedAt;
    private long createdAt;
    private long updatedAt;
    /** Còn ghi chờ đẩy lên server (hasPendingWrites). */
    private boolean pendingSync;

    @NonNull
    public String getTaskId() {
        return taskId;
    }

    public void setTaskId(@NonNull String taskId) {
        this.taskId = taskId;
    }

    @NonNull
    public String getChatId() {
        return chatId;
    }

    public void setChatId(@NonNull String chatId) {
        this.chatId = chatId;
    }

    @NonNull
    public String getTitle() {
        return title;
    }

    public void setTitle(@NonNull String title) {
        this.title = title;
    }

    @Nullable
    public String getDescription() {
        return description;
    }

    public void setDescription(@Nullable String description) {
        this.description = description;
    }

    @NonNull
    public String getAssignerId() {
        return assignerId;
    }

    public void setAssignerId(@NonNull String assignerId) {
        this.assignerId = assignerId;
    }

    @Nullable
    public String getAssignerName() {
        return assignerName;
    }

    public void setAssignerName(@Nullable String assignerName) {
        this.assignerName = assignerName;
    }

    @NonNull
    public String getAssigneeId() {
        return assigneeId;
    }

    public void setAssigneeId(@NonNull String assigneeId) {
        this.assigneeId = assigneeId;
    }

    @Nullable
    public String getAssigneeName() {
        return assigneeName;
    }

    public void setAssigneeName(@Nullable String assigneeName) {
        this.assigneeName = assigneeName;
    }

    @Nullable
    public String getBatchId() {
        return batchId;
    }

    public void setBatchId(@Nullable String batchId) {
        this.batchId = batchId;
    }

    public long getDueAt() {
        return dueAt;
    }

    public void setDueAt(long dueAt) {
        this.dueAt = dueAt;
    }

    @Nullable
    public String getDueZoneId() {
        return dueZoneId;
    }

    public void setDueZoneId(@Nullable String dueZoneId) {
        this.dueZoneId = dueZoneId;
    }

    @NonNull
    public String getStatus() {
        return status;
    }

    public void setStatus(@NonNull String status) {
        this.status = status;
    }

    @Nullable
    public String getDeclineReason() {
        return declineReason;
    }

    public void setDeclineReason(@Nullable String declineReason) {
        this.declineReason = declineReason;
    }

    @Nullable
    public String getLastActorId() {
        return lastActorId;
    }

    public void setLastActorId(@Nullable String lastActorId) {
        this.lastActorId = lastActorId;
    }

    @Nullable
    public String getLastActorName() {
        return lastActorName;
    }

    public void setLastActorName(@Nullable String lastActorName) {
        this.lastActorName = lastActorName;
    }

    @Nullable
    public String getSourceMessageId() {
        return sourceMessageId;
    }

    public void setSourceMessageId(@Nullable String sourceMessageId) {
        this.sourceMessageId = sourceMessageId;
    }

    public long getStatusChangedAt() {
        return statusChangedAt;
    }

    public void setStatusChangedAt(long statusChangedAt) {
        this.statusChangedAt = statusChangedAt;
    }

    public long getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(long createdAt) {
        this.createdAt = createdAt;
    }

    public long getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(long updatedAt) {
        this.updatedAt = updatedAt;
    }

    public boolean isPendingSync() {
        return pendingSync;
    }

    public void setPendingSync(boolean pendingSync) {
        this.pendingSync = pendingSync;
    }
}
