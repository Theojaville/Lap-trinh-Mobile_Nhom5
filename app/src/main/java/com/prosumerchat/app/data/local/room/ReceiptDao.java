package com.prosumerchat.app.data.local.room;

import androidx.room.Dao;
import androidx.room.Delete;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;

import java.util.List;

/**
 * ReceiptDao — Trạng thái đã nhận / đã xem tin nhắn (FR-03.03 / MessageReceiptEntity).
 *
 * TODO: Dev C Tuần 3 sẽ hoàn thiện ReceiptDao đầy đủ cho hội thoại nhóm.
 */
@Dao
public interface ReceiptDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    long insert(ReceiptEntity receipt);

    @Query("SELECT * FROM receipts WHERE messageId = :messageId")
    List<ReceiptEntity> getReceiptsForMessage(String messageId);

    @Delete
    void delete(ReceiptEntity receipt);
}
