package com.prosumerchat.app.data.remote;

import androidx.annotation.NonNull;

import com.google.android.gms.tasks.Tasks;
import com.google.firebase.firestore.DocumentReference;
import com.google.firebase.firestore.FieldValue;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.SetOptions;
import com.google.firebase.firestore.WriteBatch;
import com.prosumerchat.app.data.local.room.MessageEntity;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * Thực thi Giai đoạn 2 (SEND) trong Outbox 2 giai đoạn:
 * Ghi document /chats/{chatId}/messages/{clientTempId} và cập nhật lastMessage trên /chats/{chatId} bằng WriteBatch.
 * Dùng clientTempId làm Document ID để đảm bảo tính Idempotent (chống trùng lặp 100%).
 */
public final class FirestoreMediaMessageService {
    private static final long TIMEOUT_SECONDS = 15L;
    private final FirebaseFirestore firestore;

    public FirestoreMediaMessageService() {
        this(FirebaseFirestore.getInstance());
    }

    public FirestoreMediaMessageService(@NonNull FirebaseFirestore firestore) {
        this.firestore = firestore;
    }

    public void sendMessageBatchBlocking(@NonNull MessageEntity message) throws Exception {
        DocumentReference chatRef = firestore.collection("chats").document(message.getChatId());
        DocumentReference msgRef = chatRef.collection("messages").document(message.getMessageId());

        Map<String, Object> msgData = new HashMap<>();
        msgData.put("messageId", message.getMessageId());
        msgData.put("clientTempId", message.getMessageId());
        msgData.put("chatId", message.getChatId());
        msgData.put("senderId", message.getSenderId());
        msgData.put("senderName", message.getSenderName());
        msgData.put("type", message.getType());
        msgData.put("content", message.getContent() != null ? message.getContent() : "");
        msgData.put("mediaId", message.getMediaId());
        msgData.put("mediaUrl", message.getMediaUrl());
        msgData.put("thumbnailBase64", message.getThumbnailBase64());
        msgData.put("fileName", message.getFileName());
        msgData.put("fileSize", message.getFileSize());
        msgData.put("mimeType", message.getMimeType());
        msgData.put("voiceDurationMs", message.getVoiceDurationMs());
        msgData.put("waveformData", message.getWaveformData());
        msgData.put("replyToMessageId", message.getReplyToMessageId());
        msgData.put("reactions", Collections.emptyMap());
        msgData.put("status", "SENT");
        msgData.put("deliveredTo", Collections.emptyList());
        msgData.put("seenBy", Collections.emptyList());
        msgData.put("isEdited", message.isEdited());
        msgData.put("isRecalled", message.isRecalled());
        msgData.put("timestamp", FieldValue.serverTimestamp());

        Map<String, Object> lastMsg = new HashMap<>();
        lastMsg.put("messageId", message.getMessageId());
        lastMsg.put("senderId", message.getSenderId());
        lastMsg.put("senderName", message.getSenderName());
        lastMsg.put("type", message.getType());
        lastMsg.put("content", buildPreviewText(message));
        lastMsg.put("contentPreview", buildPreviewText(message));
        lastMsg.put("timestamp", FieldValue.serverTimestamp());

        Map<String, Object> chatUpdate = new HashMap<>();
        chatUpdate.put("lastMessage", lastMsg);
        chatUpdate.put("updatedAt", FieldValue.serverTimestamp());

        WriteBatch batch = firestore.batch();
        batch.set(msgRef, msgData);
        batch.set(chatRef, chatUpdate, SetOptions.merge());

        Tasks.await(batch.commit(), TIMEOUT_SECONDS, TimeUnit.SECONDS);
    }

    public void recallMediaMessageBlocking(@NonNull String chatId, @NonNull String messageId) throws Exception {
        DocumentReference msgRef = firestore.collection("chats")
                .document(chatId)
                .collection("messages")
                .document(messageId);
        Map<String, Object> updates = new HashMap<>();
        updates.put("isRecalled", true);
        updates.put("content", "");
        updates.put("mediaId", null);
        updates.put("mediaUrl", null);
        updates.put("thumbnailBase64", null);
        Tasks.await(msgRef.update(updates), TIMEOUT_SECONDS, TimeUnit.SECONDS);
    }

    @NonNull
    private static String buildPreviewText(@NonNull MessageEntity message) {
        switch (message.getType()) {
            case "IMAGE":
                return "[Hình ảnh]";
            case "FILE":
                return "[Tệp] " + (message.getFileName() != null ? message.getFileName() : "Tài liệu");
            case "VOICE":
                return "[Tin nhắn thoại]";
            default:
                return message.getContent() != null ? message.getContent() : "";
        }
    }
}
