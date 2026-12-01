package com.prosumerchat.app.data.repository;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.lifecycle.LiveData;
import androidx.paging.PagingSource;

import com.google.firebase.firestore.ListenerRegistration;
import com.prosumerchat.app.data.local.room.MessageEntity;

import java.util.List;

/**
 * MessageRepository — Interface hợp đồng dùng chung giữa Dev C (Chat Core), Dev B (Chat Nâng cao)
 * và Dev D (Media & Outbox đa phương tiện).
 *
 * Lưu ý cho nhóm:
 * - Chữ ký các method dưới đây đã được chốt ở Tuần 3 để các thành viên gọi/tích hợp độc lập.
 * - Không tự ý đổi chữ ký method khi chưa thống nhất với nhóm.
 * - Các method thuộc phần Dev B và Dev D hiện được khai báo sẵn để giữ hợp đồng; phần cài đặt chi tiết
 *   sẽ do Dev B / Dev D bổ sung trong phạm vi module của mình.
 */
public interface MessageRepository {

    /**
     * Callback thông báo kết quả khi tải thêm tin nhắn cũ hơn từ Firestore về Room DB.
     */
    interface OnOlderMessagesLoadedCallback {
        /**
         * @param hasMore true nếu Firestore vẫn còn khả năng có thêm trang cũ hơn.
         */
        void onLoaded(boolean hasMore);
    }

    /**
     * Lấy {@link PagingSource} để Paging 3 đọc danh sách tin nhắn của một hội thoại từ Room DB (SSOT).
     *
     * @param chatId ID cuộc hội thoại.
     * @return PagingSource sắp xếp tin PENDING/FAILED ở đáy theo localSeq và tin đã đồng bộ theo timestamp DESC.
     */
    @NonNull
    PagingSource<Integer, MessageEntity> getMessagesPagingSource(@NonNull String chatId);

    /**
     * Quan sát toàn bộ danh sách tin nhắn của hội thoại qua LiveData (dùng cho màn hình phụ hoặc kiểm thử).
     * Lưu ý: UI khung chat chính ưu tiên dùng {@link #getMessagesPagingSource(String)} với Paging 3.
     *
     * @param chatId ID cuộc hội thoại.
     * @return LiveData danh sách {@link MessageEntity} theo thời gian tăng dần.
     */
    @NonNull
    LiveData<List<MessageEntity>> getMessagesForChat(@NonNull String chatId);

    /**
     * Gắn Firestore SnapshotListener lên sub-collection /chats/{chatId}/messages (30 tin mới nhất).
     * Mọi thay đổi được merge vào Room DB và tự động cập nhật trạng thái DELIVERED cho tin đến.
     *
     * @param chatId ID cuộc hội thoại cần lắng nghe.
     * @return {@link ListenerRegistration} để ViewModel gọi remove() khi đóng màn hình, hoặc null nếu chưa sẵn sàng.
     */
    @Nullable
    ListenerRegistration observeChatMessages(@NonNull String chatId);

    /**
     * Phân trang cuộn ngược: tải thêm 30 tin nhắn cũ hơn từ Firestore vào Room DB.
     *
     * @param chatId   ID cuộc hội thoại.
     * @param callback Callback báo còn trang cũ hơn hay không.
     */
    void loadOlderMessagesFromFirestore(@NonNull String chatId,
                                        @NonNull OnOlderMessagesLoadedCallback callback);

    /**
     * Gửi tin nhắn văn bản theo Outbox Pattern 2 giai đoạn (FR-03.03):
     * - Giai đoạn 1: Ghi atomic vào MessageEntity (PENDING) + OutboxEntity (PENDING) với localSeq tăng dần.
     * - Giai đoạn 2: Lên lịch OutboxWorker (WorkManager + NetworkCallback) để đẩy tuần tự lên Firestore.
     *
     * @param chatId     ID cuộc hội thoại.
     * @param rawContent Nội dung văn bản người dùng nhập.
     * @return clientTempId (UUID) được sinh ra làm khóa chính tin nhắn, hoặc chuỗi rỗng nếu nội dung không hợp lệ.
     */
    @NonNull
    String sendTextMessage(@NonNull String chatId, @NonNull String rawContent);

    /**
     * Thử gửi lại một tin nhắn đã bị đánh dấu FAILED trong Outbox.
     *
     * @param clientTempId Khóa nối clientTempId / messageId của tin nhắn bị lỗi.
     */
    void retryFailedMessage(@NonNull String clientTempId);

    /**
     * Đánh dấu các tin nhắn đến trong hội thoại là đã xem (SEEN):
     * - Chat 1-1 (DIRECT): cập nhật status = "SEEN" trên Firestore & Room.
     * - Chat nhóm (GROUP): cập nhật mảng seenBy (arrayUnion uid) trên Firestore & Room.
     * - Đặt unreadCount.{uid} = 0 trên /chats/{chatId}.
     *
     * @param chatId ID cuộc hội thoại đang mở trên màn hình.
     */
    void markChatMessagesAsSeen(@NonNull String chatId);

    /**
     * Cập nhật trạng thái cục bộ cho một tin nhắn (chỉ nâng cấp một chiều theo vòng đời PENDING -> SENT -> DELIVERED -> SEEN).
     *
     * @param messageId ID tin nhắn (clientTempId).
     * @param newStatus Trạng thái mới.
     */
    void updateMessageStatus(@NonNull String messageId, @NonNull String newStatus);

    // ── Hợp đồng chờ Dev D tích hợp (Media & Cloudinary Outbox) ───────────

    /**
     * [Placeholder cho Dev D] Đưa tin nhắn đa phương tiện (IMAGE / FILE / VOICE) vào hàng đợi Outbox 2 giai đoạn:
     * Giai đoạn 1 upload lên Cloudinary -> lưu mediaId/mediaUrl; Giai đoạn 2 gửi document Firestore.
     *
     * @param chatId    ID cuộc hội thoại.
     * @param localUri  Đường dẫn URI tệp cục bộ trên thiết bị.
     * @param mediaType Loại tin nhắn ("IMAGE", "FILE", "VOICE").
     * @return clientTempId (UUID) của tin nhắn được tạo.
     * @throws UnsupportedOperationException cho đến khi Dev D hoàn thiện tích hợp Cloudinary.
     */
    @NonNull
    String sendMediaMessagePlaceholder(@NonNull String chatId,
                                       @NonNull String localUri,
                                       @NonNull String mediaType);

    // ── Hợp đồng chờ Dev B tích hợp (Tương tác tin nhắn FR-03.04) ────────

    /**
     * [Placeholder cho Dev B] Gửi tin nhắn trả lời (Reply/Quote) tham chiếu tới một tin gốc đã SENT trở lên.
     *
     * @param chatId           ID cuộc hội thoại.
     * @param rawContent       Nội dung trả lời.
     * @param replyToMessageId messageId của tin nhắn được trích dẫn.
     * @throws UnsupportedOperationException cho đến khi Dev B implement.
     */
    void sendReplyMessage(@NonNull String chatId,
                          @NonNull String rawContent,
                          @NonNull String replyToMessageId);

    /**
     * [Placeholder cho Dev B] Bật/tắt reaction emoji trên tin nhắn (reactions.{uid} = emoji).
     *
     * @param chatId    ID cuộc hội thoại.
     * @param messageId ID tin nhắn.
     * @param emoji     Biểu tượng cảm xúc (👍, ❤️, 😂, 😮, 😢, 🙏).
     * @throws UnsupportedOperationException cho đến khi Dev B implement.
     */
    void toggleReaction(@NonNull String chatId,
                        @NonNull String messageId,
                        @NonNull String emoji);

    /**
     * [Placeholder cho Dev B] Chuyển tiếp một hoặc nhiều tin nhắn sang hội thoại đích.
     *
     * @param messageIds   Danh sách messageId cần chuyển tiếp.
     * @param targetChatId ID hội thoại đích.
     * @throws UnsupportedOperationException cho đến khi Dev B implement.
     */
    void forwardMessages(@NonNull List<String> messageIds, @NonNull String targetChatId);

    /**
     * [Placeholder cho Dev B] Chỉnh sửa nội dung tin nhắn văn bản của chính mình trong vòng 24 giờ.
     *
     * @param chatId     ID cuộc hội thoại.
     * @param messageId  ID tin nhắn cần sửa.
     * @param newContent Nội dung mới.
     * @throws UnsupportedOperationException cho đến khi Dev B implement.
     */
    void editTextMessage(@NonNull String chatId,
                         @NonNull String messageId,
                         @NonNull String newContent);

    /**
     * [Placeholder cho Dev B] Thu hồi tin nhắn với mọi người (isRecalled = true).
     *
     * @param chatId    ID cuộc hội thoại.
     * @param messageId ID tin nhắn cần thu hồi.
     * @throws UnsupportedOperationException cho đến khi Dev B implement.
     */
    void recallMessage(@NonNull String chatId, @NonNull String messageId);
}
