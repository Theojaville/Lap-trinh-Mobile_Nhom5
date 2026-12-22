package com.prosumerchat.app.data.local.room;

import androidx.lifecycle.LiveData;
import androidx.room.Dao;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;

import java.util.List;

/** Thẻ 7 — truy vấn bảng tasks (mọi hàm *Sync gọi trên luồng nền). */
@Dao
public interface TaskDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    void upsert(TaskEntity task);

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    void upsertAll(List<TaskEntity> tasks);

    @Query("SELECT * FROM tasks WHERE taskId = :taskId LIMIT 1")
    TaskEntity getTaskSync(String taskId);

    @Query("SELECT * FROM tasks WHERE taskId = :taskId LIMIT 1")
    LiveData<TaskEntity> observeTask(String taskId);

    @Query("SELECT * FROM tasks WHERE chatId = :chatId ORDER BY createdAt DESC")
    LiveData<List<TaskEntity>> observeTasksForChat(String chatId);

    @Query("SELECT * FROM tasks WHERE batchId = :batchId ORDER BY assigneeName COLLATE NOCASE ASC")
    LiveData<List<TaskEntity>> observeBatch(String batchId);

    @Query("SELECT * FROM tasks WHERE batchId = :batchId")
    List<TaskEntity> getBatchSync(String batchId);

    /** Thẻ đang mở của một người nhận trong chat (chuyển Cần giao lại khi họ rời / bị xoá). */
    @Query("SELECT * FROM tasks WHERE chatId = :chatId AND assigneeId = :assigneeId "
            + "AND status IN ('ASSIGNED', 'ACCEPTED', 'IN_PROGRESS', 'IN_REVIEW', 'REVISING')")
    List<TaskEntity> getOpenTasksForAssigneeSync(String chatId, String assigneeId);

    /** Chống spam: số thẻ đang mở từ một người giao tới cùng một người nhận. */
    @Query("SELECT COUNT(*) FROM tasks WHERE chatId = :chatId AND assignerId = :assignerId "
            + "AND assigneeId = :assigneeId "
            + "AND status IN ('ASSIGNED', 'ACCEPTED', 'IN_PROGRESS', 'IN_REVIEW', 'REVISING')")
    int countOpenTasksSync(String chatId, String assignerId, String assigneeId);

    /** Thẻ mình đang phải làm có hạn chót (đặt lại lịch nhắc khi mở app). */
    @Query("SELECT * FROM tasks WHERE assigneeId = :uid AND dueAt > 0 "
            + "AND status IN ('ASSIGNED', 'ACCEPTED', 'IN_PROGRESS', 'REVISING')")
    List<TaskEntity> getMyDueTasksSync(String uid);

    @Query("DELETE FROM tasks WHERE taskId = :taskId")
    void deleteTask(String taskId);

    @Query("DELETE FROM tasks WHERE chatId = :chatId")
    void deleteForChat(String chatId);
}
