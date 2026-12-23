package com.prosumerchat.app.data.repository;

import android.content.Context;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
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
import com.prosumerchat.app.data.remote.CloudinaryConfig;
import com.prosumerchat.app.data.remote.CloudinaryUploadService;
import com.prosumerchat.app.data.remote.MediaDeduplicationRepository;
import com.prosumerchat.app.media.file.HashUtils;
import com.prosumerchat.app.security.TinkKeysetManager;

import java.io.File;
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
 * - Với UPLOAD_MEDIA: upload Cloudinary + SHA-256 deduplication nếu chưa có mediaId/mediaUrl,
 *   lưu ngay mediaId/mediaUrl vào Room trước khi gửi Firestore để chống re-upload khi rớt mạng.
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
        TinkKeysetManager.initialize(appContext);
        AppDatabase db = AppDatabase.getInstance(appContext);
        OutboxDao outboxDao = db.outboxDao();
        MessageDao messageDao = db.messageDao();
        FirebaseFirestore firestore = FirebaseFirestore.getInstance();
        CloudinaryUploadService cloudinaryService = new CloudinaryUploadService(appContext);
        MediaDeduplicationRepository dedupRepository = new MediaDeduplicationRepository();

        RemoteSender sender = new RemoteSender() {
            @Override
            public void sendTextMessage(@NonNull MessageEntity message, @NonNull OutboxEntity outbox)
                    throws ExecutionException, InterruptedException, TimeoutException {
                String myUid = message.getSenderId();
                String peerUid = com.prosumerchat.app.data.remote.firebase.PublicProfilePolicy
                        .extractDirectChatPeerUid(message.getChatId(), myUid);
                if (peerUid != null) {
                    com.prosumerchat.app.data.local.room.FriendEntity rel =
                            db.friendDao().getFriendshipWithUserSync(myUid, peerUid);
                    if (rel != null && com.prosumerchat.app.data.remote.firebase.BlockPolicy
                            .isBlockedStatus(rel.getStatus())) {
                        throw new IllegalStateException("DIRECT_CHAT_BLOCKED");
                    }
                }
                try {
                    sendTextToFirestoreBlocking(firestore, message, outbox);
                } catch (ExecutionException | InterruptedException | TimeoutException e) {
                    Log.w(TAG, "Failed to send message " + outbox.getClientTempId()
                            + " to /chats/" + outbox.getChatId(), e);
                    throw e;
                }
                updateRemoteChatLastMessageSafe(firestore, message);
                // Giai đoạn 3: nhờ server gửi thông báo tới người nhận (kể cả khi app họ đang tắt)
                if (com.prosumerchat.app.notification.MessageNotificationPolicy.shouldRequestPush(
                        message.getType(), message.getAlbumId(), message.getAlbumIndex())) {
                    com.prosumerchat.app.notification.MessagePushNotifier.notifyNewMessage(
                            outbox.getChatId(), outbox.getClientTempId());
                }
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
                cloudinaryService,
                dedupRepository,
                System::currentTimeMillis,
                this::isStopped
        );
    }

    /**
     * Overload 5 tham số giữ tương thích với unit test thuần Java (text outbox).
     */
    @NonNull
    static Result processPendingOutbox(@NonNull OutboxDao outboxDao,
                                       @NonNull MessageDao messageDao,
                                       @NonNull RemoteSender remoteSender,
                                       @NonNull Clock clock,
                                       @NonNull StopChecker stopChecker) {
        return processPendingOutbox(outboxDao, messageDao, remoteSender, null, null, clock, stopChecker);
    }

    /**
     * Thực thi tuần tự các bản ghi Outbox đang chờ (hỗ trợ 2 giai đoạn UPLOAD_MEDIA -> SEND Firestore).
     */
    @NonNull
    static Result processPendingOutbox(@NonNull OutboxDao outboxDao,
                                       @NonNull MessageDao messageDao,
                                       @NonNull RemoteSender remoteSender,
                                       @Nullable CloudinaryUploadService cloudinaryService,
                                       @Nullable MediaDeduplicationRepository dedupRepository,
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

            MessageEntity message = messageDao.getMessageByIdSync(clientTempId);
            if (message == null) {
                outboxDao.deleteByClientTempId(clientTempId);
                continue;
            }

            if ("UPLOAD_MEDIA".equals(item.getKind())) {
                boolean hasUploadedMedia = item.getMediaId() != null && !item.getMediaId().isEmpty()
                        && item.getMediaUrl() != null && !item.getMediaUrl().isEmpty();

                if (!hasUploadedMedia) {
                    if (cloudinaryService == null || dedupRepository == null) {
                        blockedChatIds.add(chatId);
                        continue;
                    }
                    if (item.getLocalFilePath() == null || item.getLocalFilePath().isEmpty()
                            || !new File(item.getLocalFilePath()).exists()) {
                        outboxDao.updateAttemptState(clientTempId, "FAILED", item.getRetryCount(), now, 0L);
                        messageDao.updateStatus(clientTempId, "FAILED");
                        continue;
                    }
                    if (!CloudinaryConfig.isConfigured()) {
                        // Thiếu CLOUDINARY_CLOUD_NAME/UPLOAD_PRESET: thử lại vô ích và sẽ chặn
                        // mọi tin nhắn phía sau trong cùng hội thoại → đánh dấu FAILED ngay.
                        Log.e(TAG, "Cloudinary chưa cấu hình (local.properties) — bỏ qua upload " + clientTempId);
                        outboxDao.updateAttemptState(clientTempId, "FAILED", item.getRetryCount(), now, 0L);
                        messageDao.updateStatus(clientTempId, "FAILED");
                        continue;
                    }
                    outboxDao.updateAttemptState(clientTempId, "IN_PROGRESS", item.getRetryCount(), now, item.getNextRetryAt());
                    messageDao.updateStatus(clientTempId, "UPLOADING");

                    try {
                        File localFile = new File(item.getLocalFilePath());
                        String sha256 = HashUtils.sha256(localFile);
                        MediaDeduplicationRepository.MediaObjectRecord existing =
                                dedupRepository.tryClaimExistingMediaBlocking(sha256);
                        String resolvedUrl;
                        if (existing != null) {
                            resolvedUrl = existing.downloadUrl;
                        } else {
                            String folder = CloudinaryConfig.FOLDER_CHAT_MEDIA + "/" + item.getChatId();
                            String resourceType = !isBlank(item.getResourceType())
                                    ? item.getResourceType()
                                    : resolveResourceType(message.getType());
                            CloudinaryUploadService.UploadResult uploadResult = cloudinaryService.uploadBlocking(
                                    localFile, folder, resourceType, percent -> {}
                            );
                            resolvedUrl = uploadResult.secureUrl;
                            dedupRepository.registerUploadedMediaBlocking(
                                    sha256, uploadResult.publicId, uploadResult.secureUrl,
                                    message.getFileName(), localFile.length(), item.getMimeType(), message.getSenderId()
                            );
                        }
                        // Lưu ngay mediaId & mediaUrl vào Room (dùng insert REPLACE / update sẵn có trên DAO)
                        // để tránh re-upload Cloudinary nếu Giai đoạn 2 gửi Firestore bị rớt mạng.
                        item.setMediaId(sha256);
                        item.setMediaUrl(resolvedUrl);
                        item.setKind("SEND_TEXT");
                        item.setStatus("PENDING");
                        outboxDao.insert(item);

                        message.setMediaId(sha256);
                        message.setMediaUrl(resolvedUrl);
                        if (message.getFileSize() <= 0L) {
                            message.setFileSize(localFile.length());
                        }
                        messageDao.update(message);
                    } catch (Exception e) {
                        Log.w(TAG, "Upload media failed for " + clientTempId, e);
                        int nextRetry = item.getRetryCount() + 1;
                        if (nextRetry >= MAX_RETRY_COUNT) {
                            outboxDao.updateAttemptState(clientTempId, "FAILED", nextRetry, now, 0L);
                            messageDao.updateOutboxAttempt(clientTempId, "FAILED", nextRetry, now);
                        } else {
                            long backoffMs = computeBackoffMillis(nextRetry);
                            outboxDao.updateAttemptState(clientTempId, "RETRY", nextRetry, now, now + backoffMs);
                            messageDao.updateOutboxAttempt(clientTempId, "PENDING", nextRetry, now);
                            blockedChatIds.add(chatId);
                            shouldRetry = true;
                        }
                        continue;
                    }
                } else {
                    if (isBlank(message.getMediaId())) {
                        message.setMediaId(item.getMediaId());
                    }
                    if (isBlank(message.getMediaUrl())) {
                        message.setMediaUrl(item.getMediaUrl());
                    }
                }
            } else {
                // SEND_TEXT (bao gồm cả Forward media đã có sẵn mediaId/mediaUrl)
                if (isBlank(message.getMediaId()) && !isBlank(item.getMediaId())) {
                    message.setMediaId(item.getMediaId());
                }
                if (isBlank(message.getMediaUrl()) && !isBlank(item.getMediaUrl())) {
                    message.setMediaUrl(item.getMediaUrl());
                }
            }

            outboxDao.updateAttemptState(clientTempId, "IN_PROGRESS", item.getRetryCount(), now, item.getNextRetryAt());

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
                    outboxDao.updateAttemptState(clientTempId, "RETRY", nextRetryCount, now, now + backoffMs);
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
        String messageType = !isBlank(message.getType()) ? message.getType() : "TEXT";

        Map<String, Object> msgData = new HashMap<>();
        msgData.put("messageId", outbox.getClientTempId());
        msgData.put("clientTempId", outbox.getClientTempId());
        msgData.put("chatId", outbox.getChatId());
        msgData.put("senderId", message.getSenderId() != null ? message.getSenderId() : "");
        msgData.put("senderName", message.getSenderName() != null ? message.getSenderName() : "");
        msgData.put("type", messageType);
        msgData.put("content", content != null ? content : "");
        if (!"TEXT".equals(messageType) && !"CALL".equals(messageType)) {
            String mediaId = !isBlank(message.getMediaId()) ? message.getMediaId() : outbox.getMediaId();
            String mediaUrl = !isBlank(message.getMediaUrl()) ? message.getMediaUrl() : outbox.getMediaUrl();
            msgData.put("mediaId", mediaId);
            msgData.put("mediaUrl", mediaUrl);
            msgData.put("thumbnailBase64", message.getThumbnailBase64());
            msgData.put("fileName", message.getFileName());
            msgData.put("fileSize", message.getFileSize());
            msgData.put("mimeType", !isBlank(message.getMimeType()) ? message.getMimeType() : outbox.getMimeType());
            msgData.put("voiceDurationMs", message.getVoiceDurationMs());
            msgData.put("waveformData", message.getWaveformData());
        }
        if (!isBlank(message.getReplyToMessageId())) {
            msgData.put("replyToMessageId", message.getReplyToMessageId());
            msgData.put("replyToSenderName", message.getReplyToSenderName() != null ? message.getReplyToSenderName() : "");
            msgData.put("replyToPreview", message.getReplyToPreview() != null ? message.getReplyToPreview() : "");
        }
        msgData.put("forwarded", message.isForwarded());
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
            String messageType = !isBlank(message.getType()) ? message.getType() : "TEXT";
            Map<String, Object> lastMessage = new HashMap<>();
            lastMessage.put("messageId", message.getMessageId());
            lastMessage.put("senderId", message.getSenderId() != null ? message.getSenderId() : "");
            lastMessage.put("senderName", message.getSenderName() != null ? message.getSenderName() : "");
            lastMessage.put("content", message.getContent() != null ? message.getContent() : "");
            lastMessage.put("type", messageType);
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
        if ("DIRECT_CHAT_BLOCKED".equals(e.getMessage())) {
            return true;
        }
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

    @NonNull
    private static String resolveResourceType(@Nullable String messageType) {
        if ("IMAGE".equals(messageType)) {
            return CloudinaryConfig.RESOURCE_IMAGE;
        }
        if ("VOICE".equals(messageType) || "VIDEO".equals(messageType)) {
            return CloudinaryConfig.RESOURCE_VIDEO;
        }
        return CloudinaryConfig.RESOURCE_RAW;
    }

    private static boolean isBlank(@Nullable String value) {
        return value == null || value.trim().isEmpty();
    }
}
