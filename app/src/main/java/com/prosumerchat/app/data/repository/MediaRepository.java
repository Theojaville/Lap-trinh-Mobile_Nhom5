package com.prosumerchat.app.data.repository;

import android.net.Uri;

import androidx.annotation.NonNull;
import androidx.lifecycle.LiveData;

import com.prosumerchat.app.data.local.room.MessageEntity;
import com.prosumerchat.app.media.voice.VoiceRecorderManager;

import java.util.List;

/**
 * Contract Repository của Dev D cho Dev C (ChatDetailFragment / Outbox) và Dev A tích hợp.
 * Mọi thao tác IO/nén/băm đều chạy trên background thread, UI chỉ quan sát LiveData từ Room DB (SSOT).
 */
public interface MediaRepository {

    interface EnqueueCallback {
        void onQueued(int count);

        default void onQueued(int count, int skippedCount) {
            onQueued(count);
        }

        void onRejected(@NonNull String reason);
    }

    void sendTextMessage(@NonNull String chatId,
                         @NonNull String senderId,
                         @NonNull String senderName,
                         @NonNull String textContent);

    void sendImages(@NonNull String chatId,
                    @NonNull String senderId,
                    @NonNull String senderName,
                    @NonNull List<Uri> imageUris,
                    boolean isHdMode,
                    @NonNull EnqueueCallback callback);

    void sendDocument(@NonNull String chatId,
                      @NonNull String senderId,
                      @NonNull String senderName,
                      @NonNull Uri documentUri,
                      @NonNull EnqueueCallback callback);

    void sendVideo(@NonNull String chatId,
                   @NonNull String senderId,
                   @NonNull String senderName,
                   @NonNull Uri videoUri,
                   @NonNull EnqueueCallback callback);

    void sendVoiceNote(@NonNull String chatId,
                       @NonNull String senderId,
                       @NonNull String senderName,
                       @NonNull VoiceRecorderManager.RecordingResult recording,
                       @NonNull EnqueueCallback callback);

    void retryMessage(@NonNull String messageId);

    void recallMediaMessage(@NonNull String messageId);

    void forwardMediaMessage(@NonNull MessageEntity sourceMessage,
                             @NonNull String targetChatId,
                             @NonNull String senderId,
                             @NonNull String senderName);

    @NonNull
    LiveData<List<MessageEntity>> observeMessages(@NonNull String chatId);

    @NonNull
    LiveData<List<MessageEntity>> observeSharedImages(@NonNull String chatId);

    @NonNull
    LiveData<List<MessageEntity>> observeSharedFiles(@NonNull String chatId);

    @NonNull
    LiveData<List<MessageEntity>> observeSharedVoices(@NonNull String chatId);

    @NonNull
    LiveData<List<MessageEntity>> observeSharedLinksMessages(@NonNull String chatId);

    /** Thẻ 5: kết quả ghim / bỏ ghim tài liệu; gọi trên Main Thread. */
    interface DocPinCallback {
        void onDone(boolean pinned);

        /** @param reason {@link #PIN_ERROR_LIMIT} hoặc {@link #PIN_ERROR_FAILED} */
        void onError(@NonNull String reason);
    }

    String PIN_ERROR_LIMIT = "PIN_LIMIT";
    String PIN_ERROR_FAILED = "PIN_FAILED";

    /**
     * Thẻ 5: OWNER / MODERATOR ghim hoặc bỏ ghim tệp trong Kho file nhóm (tối đa 10 tệp ghim).
     * Ghi Room trước cho mượt, ghi Firestore {@code docPinned}; server từ chối thì trả lại như cũ.
     */
    void setDocumentPinned(@NonNull String chatId,
                           @NonNull String messageId,
                           boolean pinned,
                           @NonNull DocPinCallback callback);
}
