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
}
