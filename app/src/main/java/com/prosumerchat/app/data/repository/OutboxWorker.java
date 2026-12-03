package com.prosumerchat.app.data.repository;

import android.content.Context;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.work.Worker;
import androidx.work.WorkerParameters;

import com.google.android.gms.tasks.Tasks;
import com.google.firebase.firestore.FieldValue;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.FirebaseFirestoreException;
import com.google.firebase.firestore.SetOptions;
import com.prosumerchat.app.data.local.room.AppDatabase;
import com.prosumerchat.app.data.local.room.MessageDao;
import com.prosumerchat.app.data.local.room.MessageEntity;
import com.prosumerchat.app.data.local.room.OutboxDao;
import com.prosumerchat.app.data.local.room.OutboxEntity;

import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * OutboxWorker — Giai đoạn 2 của Outbox Pattern (FR-03.03).
 *
 * Chạy trên background thread do WorkManager quản lý khi thiết bị có kết nối mạng:
 * - Đọc toàn bộ bản ghi PENDING / RETRY từ {@link OutboxDao} theo thứ tự (chatId, localSeq ASC).
 * - Gửi tuần tự từng bản ghi lên Firestore (/chats/{chatId}/messages/{clientTempId}).
 * - Nếu 1 tin trong chatId bị lỗi tạm thời -> dừng gửi các tin có localSeq lớn hơn trong CÙNG chatId
 *   để bảo toàn tuyệt đối thứ tự hội thoại, tăng retryCount và lên lịch backoff.
 * - Khi Firestore xác nhận ghi thành công -> cập nhật status = SENT qua Room @Transaction và xóa Outbox.
 */
public class OutboxWorker extends Worker {

    private static final String TAG = "OutboxWorker";
    static final int MAX_RETRY_COUNT = 5;
    private static final long FIRESTORE_TIMEOUT_SECONDS = 20L;
    private static final String COLLECTION_CHATS = "chats";
    private static final String SUBCOLLECTION_MESSAGES = "messages";

    /**
     * Cổng trừu tượng hóa thao tác gửi lên Firestore để dễ unit test OutboxWorker bằng JVM JUnit 4.
     */
    public interface RemoteSender {
        void sendTextMessage(@NonNull MessageEntity message, @NonNull OutboxEntity outbox) throws Exception;

        boolean isPermanentError(@NonNull Exception e);
    }

    /**
     * Nguồn cung cấp thời gian hiện tại (epoch millis) phục vụ unit test deterministic backoff.
     */
    public interface Clock {
        long nowMillis();
    }

    public OutboxWorker(@NonNull Context context, @NonNull WorkerParameters params) {
        super(context, params);
    }

    @NonNull
    @Override
    public Result doWork() {
        Context appContext = getApplicationContext();
        // TODO Dev A (Tuần 1-2): Lấy passphrase từ TinkKeysetManager đồng bộ với ChatRepository
        byte[] passphrase = "prosumerchat_default_passphrase_dev_c".getBytes(StandardCharsets.UTF_8);
        AppDatabase db = AppDatabase.getInstance(appContext, passphrase);
        OutboxDao outboxDao = db.outboxDao();
        MessageDao messageDao = db.messageDao();
        FirebaseFirestore firestore = FirebaseFirestore.getInstance();

        RemoteSender sender = new RemoteSender() {
            @Override
            public void sendTextMessage(@NonNull MessageEntity message, @NonNull OutboxEntity outbox)
                    throws ExecutionException, InterruptedException, TimeoutException {
                sendTextToFirestoreBlocking(firestore, message, outbox);
                updateRemoteChatLastMessageSafe(firestore, message);
            }

            @Override
            public boolean isPermanentError(@NonNull Exception e) {
                return isPermanentFirestoreError(e);
            }
        };

        return processPendingOutbox(
                outboxDao,
                messageDao,
                sender,
                System::currentTimeMillis,
                this::isStopped
        );
    }

    /**
     * Thực thi tuần tự các bản ghi Outbox đang chờ. Tách thành static method thuần Java
     * để kiểm thử đầy đủ thứ tự localSeq, head-of-line blocking, retry & backoff trong app/src/test.
     */
    @NonNull
    static Result processPendingOutbox(@NonNull OutboxDao outboxDao,
                                       @NonNull MessageDao messageDao,
                                       @NonNull RemoteSender remoteSender,
                                       @NonNull Clock clock,
                                       @NonNull StopChecker stopChecker) {
        List<OutboxEntity> pendingItems = outboxDao.getRunnableItemsOrderedSync();
        if (pendingItems == null || pendingItems.isEmpty()) {
            return Result.success();
        }

        Set<String> blockedChatIds = new HashSet<>();
        boolean shouldRetry = false;

        for (OutboxEntity item : pendingItems) {
            if (stopChecker.isStopped()) {
                return Result.retry();
            }

            String chatId = item.getChatId();
            String clientTempId = item.getClientTempId();

            if (blockedChatIds.contains(chatId)) {
                continue;
            }

            long now = clock.nowMillis();
            if ("RETRY".equals(item.getStatus()) && item.getNextRetryAt() > now) {
                blockedChatIds.add(chatId);
                shouldRetry = true;
                continue;
            }

            if ("UPLOAD_MEDIA".equals(item.getKind())) {
                // TODO Dev D: Implement 2-phase media Outbox (Cloudinary upload -> Firestore send)
                blockedChatIds.add(chatId);
                continue;
            }

            MessageEntity message = messageDao.getMessageByIdSync(clientTempId);
            if (message == null) {
                outboxDao.deleteByClientTempId(clientTempId);
                continue;
            }

            outboxDao.updateAttemptState(
                    clientTempId,
                    "IN_PROGRESS",
                    item.getRetryCount(),
                    now,
                    item.getNextRetryAt()
            );

            try {
                remoteSender.sendTextMessage(message, item);
                messageDao.markOutboxSentAtomic(outboxDao, clientTempId, now);
            } catch (Exception e) {
                boolean permanentFailure = remoteSender.isPermanentError(e);
                int nextRetryCount = item.getRetryCount() + 1;

                if (permanentFailure || nextRetryCount >= MAX_RETRY_COUNT) {
                    outboxDao.updateAttemptState(clientTempId, "FAILED", nextRetryCount, now, 0L);
                    messageDao.updateOutboxAttempt(clientTempId, "FAILED", nextRetryCount, now);
                } else {
                    long backoffMs = computeBackoffMillis(nextRetryCount);
                    outboxDao.updateAttemptState(
                            clientTempId,
                            "RETRY",
                            nextRetryCount,
                            now,
                            now + backoffMs
                    );
                    messageDao.updateOutboxAttempt(clientTempId, "PENDING", nextRetryCount, now);
                    blockedChatIds.add(chatId);
                    shouldRetry = true;
                }
            }
        }

        return shouldRetry ? Result.retry() : Result.success();
    }

    static long computeBackoffMillis(int retryCount) {
        int clampedShift = Math.min(Math.max(retryCount, 1), 7);
        return Math.min(300_000L, 2_000L * (1L << clampedShift));
    }

    interface StopChecker {
        boolean isStopped();
    }

    private void sendTextToFirestoreBlocking(@NonNull FirebaseFirestore firestore,
                                             @NonNull MessageEntity message,
                                             @NonNull OutboxEntity outbox)
            throws ExecutionException, InterruptedException, TimeoutException {
        String content = (outbox.getContent() != null && !outbox.getContent().isEmpty())
                ? outbox.getContent()
                : message.getContent();

        Map<String, Object> msgData = new HashMap<>();
        msgData.put("messageId", outbox.getClientTempId());
        msgData.put("clientTempId", outbox.getClientTempId());
        msgData.put("chatId", outbox.getChatId());
        msgData.put("senderId", message.getSenderId() != null ? message.getSenderId() : "");
        msgData.put("senderName", message.getSenderName() != null ? message.getSenderName() : "");
        msgData.put("type", "TEXT");
        msgData.put("content", content != null ? content : "");
        msgData.put("status", "SENT");
        msgData.put("isEdited", false);
        msgData.put("isRecalled", false);
        msgData.put("timestamp", FieldValue.serverTimestamp());

        Tasks.await(
                firestore.collection(COLLECTION_CHATS)
                        .document(outbox.getChatId())
                        .collection(SUBCOLLECTION_MESSAGES)
                        .document(outbox.getClientTempId())
                        .set(msgData),
                FIRESTORE_TIMEOUT_SECONDS,
                TimeUnit.SECONDS
        );
    }

    private void updateRemoteChatLastMessageSafe(@NonNull FirebaseFirestore firestore,
                                                 @NonNull MessageEntity message) {
        try {
            Map<String, Object> lastMessage = new HashMap<>();
            lastMessage.put("messageId", message.getMessageId());
            lastMessage.put("senderId", message.getSenderId() != null ? message.getSenderId() : "");
            lastMessage.put("senderName", message.getSenderName() != null ? message.getSenderName() : "");
            lastMessage.put("content", message.getContent() != null ? message.getContent() : "");
            lastMessage.put("type", "TEXT");
            lastMessage.put("timestamp", FieldValue.serverTimestamp());

            Map<String, Object> chatUpdate = new HashMap<>();
            chatUpdate.put("lastMessage", lastMessage);
            chatUpdate.put("updatedAt", FieldValue.serverTimestamp());

            Tasks.await(
                    firestore.collection(COLLECTION_CHATS)
                            .document(message.getChatId())
                            .set(chatUpdate, SetOptions.merge()),
                    10L,
                    TimeUnit.SECONDS
            );
        } catch (Exception e) {
            Log.w(TAG, "Failed to update /chats/" + message.getChatId() + " lastMessage", e);
        }
    }

    private boolean isPermanentFirestoreError(@NonNull Exception e) {
        Throwable cause = (e instanceof ExecutionException && e.getCause() != null)
                ? e.getCause()
                : e;
        if (cause instanceof FirebaseFirestoreException) {
            FirebaseFirestoreException.Code code = ((FirebaseFirestoreException) cause).getCode();
            return code == FirebaseFirestoreException.Code.PERMISSION_DENIED
                    || code == FirebaseFirestoreException.Code.INVALID_ARGUMENT
                    || code == FirebaseFirestoreException.Code.UNAUTHENTICATED;
        }
        return false;
    }
}
