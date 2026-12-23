package com.prosumerchat.app.data.local.room;

import androidx.annotation.NonNull;
import androidx.lifecycle.LiveData;
import androidx.paging.PagingSource;
import androidx.room.Dao;
import androidx.room.Delete;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;
import androidx.room.Transaction;
import androidx.room.Update;

import java.util.List;

/**
 * MessageDao — Quản lý truy vấn tin nhắn trong Room DB (FR-03.02 / FR-03.03).
 *
 * - Tuần 1: CRUD cơ bản.
 * - Tuần 2: PagingSource cho Paging 3.
 * - Tuần 3: Giao dịch @Transaction atomic cho Outbox (tính MAX(localSeq)+1 và merge chống race-condition).
 */
@Dao
public interface MessageDao {

    @Query("SELECT * FROM messages WHERE chatId = :chatId "
            + "AND messageId NOT IN (SELECT messageId FROM hidden_messages WHERE chatId = :chatId) "
            + "ORDER BY timestamp ASC")
    LiveData<List<MessageEntity>> getMessagesForChat(String chatId);

    /**
     * Lấy PagingSource cho Paging 3 với LinearLayoutManager(reverseLayout = true):
     * - Tin chưa gửi (PENDING, SENDING, UPLOADING, FAILED) ở đáy (index 0), sắp xếp theo localSeq DESC
     *   để tin tạo sau nằm dưới tin tạo trước.
     * - Tin đã đồng bộ sắp xếp theo timestamp DESC, localSeq DESC.
     */
    @Query("SELECT * FROM messages WHERE chatId = :chatId "
            + "AND messageId NOT IN (SELECT messageId FROM hidden_messages WHERE chatId = :chatId) "
            + "AND ("
            + "  albumId IS NULL OR albumId = '' "
            + "  OR messageId = ("
            + "    SELECT m2.messageId FROM messages m2 "
            + "    WHERE m2.chatId = :chatId AND m2.albumId = messages.albumId "
            + "    AND m2.messageId NOT IN (SELECT messageId FROM hidden_messages WHERE chatId = :chatId) "
            + "    ORDER BY m2.isRecalled ASC, m2.albumIndex ASC, m2.timestamp ASC LIMIT 1"
            + "  )"
            + ") "
            + "ORDER BY CASE WHEN status IN ('PENDING', 'SENDING', 'UPLOADING', 'FAILED') THEN 0 ELSE 1 END ASC, "
            + "CASE WHEN status IN ('PENDING', 'SENDING', 'UPLOADING', 'FAILED') THEN localSeq ELSE timestamp END DESC, "
            + "localSeq DESC, messageId DESC")
    PagingSource<Integer, MessageEntity> getMessagesPagingSource(String chatId);

    @Query("SELECT * FROM messages WHERE chatId = :chatId AND albumId = :albumId AND isRecalled = 0 "
            + "AND messageId NOT IN (SELECT messageId FROM hidden_messages WHERE chatId = :chatId) "
            + "ORDER BY albumIndex ASC, timestamp ASC")
    List<MessageEntity> getVisibleAlbumItemsSync(String chatId, String albumId);

    @Query("SELECT * FROM messages WHERE chatId = :chatId "
            + "AND type != 'TASK_EVENT' "
            + "AND messageId NOT IN (SELECT messageId FROM hidden_messages WHERE chatId = :chatId) "
            + "ORDER BY timestamp DESC, localSeq DESC LIMIT 1")
    MessageEntity getLatestVisibleMessageSync(String chatId);

    @Query("SELECT MIN(timestamp) FROM messages WHERE chatId = :chatId "
            + "AND status NOT IN ('PENDING', 'SENDING', 'UPLOADING', 'FAILED')")
    Long getOldestSyncedTimestampSync(String chatId);

    @Query("SELECT COALESCE(MAX(localSeq), 0) FROM messages WHERE chatId = :chatId")
    long getMaxLocalSeqSync(String chatId);

    @Query("SELECT * FROM messages WHERE messageId = :messageId LIMIT 1")
    LiveData<MessageEntity> getMessageById(String messageId);

    @Query("SELECT * FROM messages WHERE messageId = :messageId LIMIT 1")
    MessageEntity getMessageByIdSync(String messageId);

    @Query("SELECT * FROM messages WHERE chatId = :chatId "
            + "AND senderId != :currentUserId "
            + "AND status IN ('SENT', 'DELIVERED') "
            + "ORDER BY timestamp ASC")
    List<MessageEntity> getUnseenIncomingMessagesSync(String chatId, String currentUserId);

    @Query("UPDATE messages SET isRecalled = 1, content = '' WHERE messageId = :messageId")
    void markRecalled(String messageId);

    @Query("UPDATE messages SET reactionsJson = :reactionsJson WHERE messageId = :messageId")
    void updateReactions(String messageId, String reactionsJson);

    @Query("UPDATE messages SET content = :content, isEdited = :isEdited WHERE messageId = :messageId AND isRecalled = 0")
    void updateEditedContent(String messageId, String content, boolean isEdited);

    @Query("UPDATE messages SET replyToPreview = :recalledPreview WHERE chatId = :chatId AND replyToMessageId = :messageId")
    void updateReplyPreviewForRecalledMessage(String chatId, String messageId, String recalledPreview);

    @Query("SELECT COUNT(*) FROM messages WHERE mediaId = :mediaId AND isRecalled = 0")
    int countActiveReferencesByMediaId(String mediaId);

    @Query("SELECT * FROM messages WHERE chatId = :chatId AND type = :type AND isRecalled = 0 "
            + "AND messageId NOT IN (SELECT messageId FROM hidden_messages WHERE chatId = :chatId) "
            + "ORDER BY timestamp DESC")
    LiveData<List<MessageEntity>> observeSharedMediaByType(String chatId, String type);

    /** Thẻ 5: ghim / bỏ ghim tài liệu trong Kho file. */
    @Query("UPDATE messages SET isDocPinned = :pinned WHERE messageId = :messageId")
    void updateDocPinned(String messageId, boolean pinned);

    @Query("SELECT COUNT(*) FROM messages WHERE chatId = :chatId AND type = 'FILE' AND isDocPinned = 1 AND isRecalled = 0")
    int countPinnedDocsSync(String chatId);

    @Query("SELECT * FROM messages WHERE chatId = :chatId AND type = 'TEXT' "
            + "AND messageId NOT IN (SELECT messageId FROM hidden_messages WHERE chatId = :chatId) "
            + "AND (content LIKE '%' || :keyword1 || '%' ESCAPE '\\' "
            + "OR content LIKE '%' || :keyword2 || '%' ESCAPE '\\') "
            + "ORDER BY timestamp DESC")
    LiveData<List<MessageEntity>> observeTextMessagesWithLinks(String chatId, String keyword1, String keyword2);

    @Query("SELECT * FROM messages WHERE chatId = :chatId AND isRecalled = 0 "
            + "AND type != 'CALL' "
            + "AND messageId NOT IN (SELECT messageId FROM hidden_messages WHERE chatId = :chatId) "
            + "AND content LIKE '%' || :query || '%' ESCAPE '\\' ORDER BY timestamp DESC")
    List<MessageEntity> searchMessagesInChatSync(String chatId, String query);

    @Query("UPDATE messages SET localCachePath = :localCachePath WHERE messageId = :messageId AND isRecalled = 0")
    void updateLocalCachePath(String messageId, String localCachePath);

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    void insert(MessageEntity message);

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    void insertAll(List<MessageEntity> messages);

    @Update
    void update(MessageEntity message);

    @Delete
    void delete(MessageEntity message);

    @Query("DELETE FROM messages WHERE chatId = :chatId")
    void deleteMessagesByChat(String chatId);

    @Query("UPDATE messages SET status = :status WHERE messageId = :messageId")
    void updateStatus(String messageId, String status);

    @Query("UPDATE messages SET status = :status, retryCount = :retryCount, "
            + "lastAttemptTimestamp = :lastAttemptTimestamp WHERE messageId = :messageId")
    void updateOutboxAttempt(String messageId, String status, int retryCount, long lastAttemptTimestamp);

    /**
     * Giai đoạn 1 Outbox (@Transaction atomic):
     * Đảm bảo ChatEntity tồn tại, tính nextSeq = MAX(localSeq) + 1 và ghi đồng thời
     * MessageEntity (PENDING) + OutboxEntity (PENDING) trong cùng một SQLite transaction.
     */
    @Transaction
    default long enqueueOutgoingMessageAtomic(@NonNull ChatDao chatDao,
                                              @NonNull OutboxDao outboxDao,
                                              @NonNull MessageEntity message,
                                              @NonNull OutboxEntity outbox) {
        String chatId = outbox.getChatId();
        ChatEntity chat = chatDao.getChatByIdSync(chatId);
        if (chat == null) {
            chat = new ChatEntity(
                    chatId,
                    "DIRECT",
                    chatId,
                    null,
                    "",
                    "",
                    0L,
                    0,
                    false,
                    false,
                    false,
                    false,
                    false,
                    false,
                    message.getTimestamp()
            );
            chatDao.insert(chat);
        }

        long maxMsgSeq = getMaxLocalSeqSync(chatId);
        long maxOutboxSeq = outboxDao.getMaxLocalSeqSync(chatId);
        long nextSeq = Math.max(maxMsgSeq, maxOutboxSeq) + 1L;

        message.setLocalSeq(nextSeq);
        outbox.setLocalSeq(nextSeq);

        insert(message);
        outboxDao.insert(outbox);

        if (message.getTimestamp() >= chat.getLastMessageTimestamp()) {
            chat.setLastMessagePreview(message.getContent() != null ? message.getContent() : "");
            chat.setLastMessageSenderName(message.getSenderName() != null ? message.getSenderName() : "");
            chat.setLastMessageTimestamp(message.getTimestamp());
            chat.setUpdatedAt(message.getTimestamp());
            chatDao.update(chat);
        }

        return nextSeq;
    }

    /**
     * Đánh dấu tin nhắn đã gửi thành công lên Firestore và xóa bản ghi tương ứng khỏi Outbox.
     */
    @Transaction
    default void markOutboxSentAtomic(@NonNull OutboxDao outboxDao,
                                      @NonNull String clientTempId,
                                      long attemptTimestamp) {
        MessageEntity existing = getMessageByIdSync(clientTempId);
        if (existing != null) {
            if (statusRank(existing.getStatus()) < statusRank("SENT")) {
                existing.setStatus("SENT");
            }
            existing.setLastAttemptTimestamp(attemptTimestamp);
            insert(existing);
        }
        outboxDao.deleteByClientTempId(clientTempId);
    }

    /**
     * Merge danh sách tin nhắn từ Firestore SnapshotListener vào Room DB an toàn:
     * - Bảo toàn localSeq, retryCount, lastAttemptTimestamp của bản ghi cục bộ.
     * - Chỉ nâng trạng thái một chiều (PENDING -> SENT -> DELIVERED -> SEEN), không hạ cấp.
     */
    @Transaction
    default void upsertFromFirestoreAtomic(@NonNull List<MessageEntity> remoteMessages) {
        for (MessageEntity remote : remoteMessages) {
            MessageEntity existing = getMessageByIdSync(remote.getMessageId());
            if (existing != null) {
                if (existing.getLocalSeq() > 0L) {
                    remote.setLocalSeq(existing.getLocalSeq());
                }
                remote.setRetryCount(existing.getRetryCount());
                remote.setLastAttemptTimestamp(existing.getLastAttemptTimestamp());
                if ((remote.getClientTempId() == null || remote.getClientTempId().isEmpty())
                        && existing.getClientTempId() != null
                        && !existing.getClientTempId().isEmpty()) {
                    remote.setClientTempId(existing.getClientTempId());
                }
                if (statusRank(existing.getStatus()) > statusRank(remote.getStatus())) {
                    remote.setStatus(existing.getStatus());
                }
                if (existing.isRecalled() || remote.isRecalled()) {
                    remote.setRecalled(true);
                    remote.setContent("");
                    remote.setLocalCachePath(null);
                    remote.setThumbnailBase64(null);
                    remote.setMediaUrl(null);
                    remote.setMediaId(null);
                } else {
                    if ((remote.getLocalCachePath() == null || remote.getLocalCachePath().isEmpty())
                            && existing.getLocalCachePath() != null
                            && !existing.getLocalCachePath().isEmpty()) {
                        remote.setLocalCachePath(existing.getLocalCachePath());
                    }
                    if ((remote.getThumbnailBase64() == null || remote.getThumbnailBase64().isEmpty())
                            && existing.getThumbnailBase64() != null
                            && !existing.getThumbnailBase64().isEmpty()) {
                        remote.setThumbnailBase64(existing.getThumbnailBase64());
                    }
                    if ((remote.getMediaId() == null || remote.getMediaId().isEmpty())
                            && existing.getMediaId() != null
                            && !existing.getMediaId().isEmpty()) {
                        remote.setMediaId(existing.getMediaId());
                    }
                    if ((remote.getMediaUrl() == null || remote.getMediaUrl().isEmpty())
                            && existing.getMediaUrl() != null
                            && !existing.getMediaUrl().isEmpty()) {
                        remote.setMediaUrl(existing.getMediaUrl());
                    }
                }
                if ((remote.getFileName() == null || remote.getFileName().isEmpty())
                        && existing.getFileName() != null
                        && !existing.getFileName().isEmpty()) {
                    remote.setFileName(existing.getFileName());
                }
                if (remote.getFileSize() <= 0L && existing.getFileSize() > 0L) {
                    remote.setFileSize(existing.getFileSize());
                }
                if ((remote.getMimeType() == null || remote.getMimeType().isEmpty())
                        && existing.getMimeType() != null
                        && !existing.getMimeType().isEmpty()) {
                    remote.setMimeType(existing.getMimeType());
                }
                if ("TEXT".equals(remote.getType())
                        && existing.getType() != null
                        && !"TEXT".equals(existing.getType())) {
                    remote.setType(existing.getType());
                }
                if ((remote.getAlbumId() == null || remote.getAlbumId().isEmpty())
                        && existing.getAlbumId() != null && !existing.getAlbumId().isEmpty()) {
                    remote.setAlbumId(existing.getAlbumId());
                    remote.setAlbumIndex(existing.getAlbumIndex());
                    remote.setAlbumCount(existing.getAlbumCount());
                }
                if (remote.getMediaWidth() <= 0 && existing.getMediaWidth() > 0) {
                    remote.setMediaWidth(existing.getMediaWidth());
                    remote.setMediaHeight(existing.getMediaHeight());
                }
            }
            insert(remote);
        }
    }

    static int statusRank(String status) {
        if ("SEEN".equals(status)) {
            return 4;
        }
        if ("DELIVERED".equals(status)) {
            return 3;
        }
        if ("SENT".equals(status)) {
            return 2;
        }
        if ("PENDING".equals(status) || "SENDING".equals(status) || "UPLOADING".equals(status)) {
            return 1;
        }
        // FAILED hoặc null
        return 0;
    }
}
