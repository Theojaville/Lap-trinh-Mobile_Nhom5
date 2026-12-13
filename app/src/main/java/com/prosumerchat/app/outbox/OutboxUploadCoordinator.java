package com.prosumerchat.app.outbox;

import android.content.Context;

import androidx.annotation.NonNull;

import com.prosumerchat.app.data.local.room.AppDatabase;
import com.prosumerchat.app.data.local.room.MessageDao;
import com.prosumerchat.app.data.local.room.OutboxDao;
import com.prosumerchat.app.data.local.room.MessageEntity;
import com.prosumerchat.app.data.local.room.OutboxEntity;
import com.prosumerchat.app.data.remote.CloudinaryConfig;
import com.prosumerchat.app.data.remote.CloudinaryUploadService;
import com.prosumerchat.app.data.remote.FirestoreMediaMessageService;
import com.prosumerchat.app.data.remote.MediaDeduplicationRepository;
import com.prosumerchat.app.media.file.HashUtils;
import com.prosumerchat.app.security.TinkKeysetManager;

import java.io.File;

/**
 * Ghép Giai đoạn 1 (UPLOAD Cloudinary + SHA-256 Deduplication) vào Outbox 2 giai đoạn của Dev C.
 * Đảm bảo:
 * 1. Trong cùng chatId, các tin gửi tuần tự theo localSeq.
 * 2. Lưu ngay mediaId & mediaUrl vào OutboxEntity và MessageEntity sau khi upload xong.
 * 3. Nếu Giai đoạn 2 (SEND Firestore) rớt mạng, retry bỏ qua hoàn toàn bước upload Cloudinary.
 */
public final class OutboxUploadCoordinator {
    private final AppDatabase db;
    private final CloudinaryUploadService cloudinaryService;
    private final MediaDeduplicationRepository dedupRepository;
    private final FirestoreMediaMessageService firestoreMessageService;

    public OutboxUploadCoordinator(@NonNull Context context) {
        Context appContext = context.getApplicationContext();
        TinkKeysetManager.initialize(appContext);
        this.db = AppDatabase.getInstance(appContext);
        this.cloudinaryService = new CloudinaryUploadService(appContext);
        this.dedupRepository = new MediaDeduplicationRepository();
        this.firestoreMessageService = new FirestoreMediaMessageService();
    }

    /**
     * Xử lý 1 phần tử Outbox (chạy trên background thread của WorkManager).
     *
     * @return true nếu hoàn tất gửi, false nếu cần retry lại sau.
     */
    public boolean processOutboxItem(@NonNull OutboxEntity item, boolean simulateOffline) {
        OutboxDao outboxDao = db.outboxDao();
        MessageDao messageDao = db.messageDao();
        String clientTempId = item.getClientTempId();
        MessageEntity message = messageDao.getMessageByIdSync(clientTempId);
        if (message == null) {
            outboxDao.deleteByClientTempId(clientTempId);
            return true;
        }

        String messageId = message.getMessageId();
        long now = System.currentTimeMillis();

        if (simulateOffline) {
            messageDao.updateStatus(messageId, "PENDING");
            outboxDao.updateAttemptState(
                    clientTempId, "PENDING", item.getRetryCount(), item.getLastAttemptTimestamp(), item.getNextRetryAt()
            );
            return false;
        }

        boolean isMedia = "IMAGE".equals(message.getType())
                || "FILE".equals(message.getType())
                || "VOICE".equals(message.getType());

        String kind = item.getKind() != null ? item.getKind() : "SEND_TEXT";
        OutboxUploadDecision.Action action = OutboxUploadDecision.decideNextAction(
                kind,
                item.getMediaId(),
                item.getMediaUrl(),
                item.getRetryCount(),
                isMedia
        );

        if (action == OutboxUploadDecision.Action.MARK_PERMANENT_FAILURE) {
            messageDao.updateOutboxAttempt(messageId, "FAILED", item.getRetryCount(), now);
            outboxDao.updateAttemptState(clientTempId, "FAILED", item.getRetryCount(), now, 0L);
            UploadProgressBus.getInstance().clear(messageId);
            return true;
        }

        try {
            if (action == OutboxUploadDecision.Action.PERFORM_UPLOAD_THEN_SEND) {
                String localFilePath = item.getLocalFilePath();
                if (localFilePath == null || localFilePath.isEmpty()) {
                    messageDao.updateOutboxAttempt(messageId, "FAILED", item.getRetryCount(), now);
                    outboxDao.updateAttemptState(clientTempId, "FAILED", item.getRetryCount(), now, 0L);
                    return true;
                }
                File localFile = new File(localFilePath);
                if (!localFile.exists()) {
                    messageDao.updateOutboxAttempt(messageId, "FAILED", item.getRetryCount(), now);
                    outboxDao.updateAttemptState(clientTempId, "FAILED", item.getRetryCount(), now, 0L);
                    return true;
                }

                outboxDao.updateAttemptState(
                        clientTempId, "IN_PROGRESS", item.getRetryCount(), now, item.getNextRetryAt()
                );
                messageDao.updateStatus(messageId, "UPLOADING");

                // 1. Tính mã băm SHA-256 để chống trùng lặp tệp (Deduplication FR-05.02)
                String sha256 = HashUtils.sha256(localFile);

                String resolvedUrl;
                MediaDeduplicationRepository.MediaObjectRecord existing =
                        dedupRepository.tryClaimExistingMediaBlocking(sha256);

                if (existing != null) {
                    // Đã có trên Cloudinary -> bỏ qua upload, tái sử dụng URL và tăng refCount!
                    resolvedUrl = existing.downloadUrl;
                    UploadProgressBus.getInstance().postProgress(messageId, 100);
                } else {
                    String folder = CloudinaryConfig.FOLDER_CHAT_MEDIA + "/" + message.getChatId();
                    String resourceType = (item.getResourceType() != null && !item.getResourceType().trim().isEmpty())
                            ? item.getResourceType()
                            : resolveResourceType(message.getType());
                    CloudinaryUploadService.UploadResult uploadResult = cloudinaryService.uploadBlocking(
                            localFile,
                            folder,
                            resourceType,
                            percent -> UploadProgressBus.getInstance().postProgress(messageId, percent)
                    );
                    resolvedUrl = uploadResult.secureUrl;

                    dedupRepository.registerUploadedMediaBlocking(
                            sha256,
                            uploadResult.publicId,
                            uploadResult.secureUrl,
                            message.getFileName(),
                            localFile.length(),
                            item.getMimeType(),
                            message.getSenderId()
                    );
                }

                // Lưu NGAY mediaId & mediaUrl để chống re-upload nếu bước SEND sau đó rớt mạng
                item.setMediaId(sha256);
                item.setMediaUrl(resolvedUrl);
                item.setKind("SEND_TEXT");
                item.setStatus("PENDING");
                outboxDao.insert(item);

                message.setMediaId(sha256);
                message.setMediaUrl(resolvedUrl);
                message.setLocalCachePath(localFilePath);
                if (message.getFileSize() <= 0L) {
                    message.setFileSize(localFile.length());
                }
                messageDao.update(message);
            }

            // Giai đoạn 2 (SEND): Ghi document Firestore bằng WriteBatch với ID = clientTempId
            if ((message.getMediaId() == null || message.getMediaId().isEmpty()) && item.getMediaId() != null) {
                message.setMediaId(item.getMediaId());
            }
            if ((message.getMediaUrl() == null || message.getMediaUrl().isEmpty()) && item.getMediaUrl() != null) {
                message.setMediaUrl(item.getMediaUrl());
            }
            outboxDao.updateAttemptState(
                    clientTempId, "IN_PROGRESS", item.getRetryCount(), now, item.getNextRetryAt()
            );
            firestoreMessageService.sendMessageBatchBlocking(message);

            messageDao.markOutboxSentAtomic(outboxDao, clientTempId, now);
            UploadProgressBus.getInstance().clear(messageId);
            return true;
        } catch (Exception e) {
            int nextRetry = item.getRetryCount() + 1;
            if (nextRetry >= OutboxUploadDecision.MAX_RETRIES) {
                messageDao.updateOutboxAttempt(messageId, "FAILED", nextRetry, now);
                outboxDao.updateAttemptState(clientTempId, "FAILED", nextRetry, now, 0L);
                UploadProgressBus.getInstance().clear(messageId);
                return true;
            }
            long nextAt = now + OutboxUploadDecision.computeBackoffDelayMs(nextRetry);
            outboxDao.updateAttemptState(clientTempId, "RETRY", nextRetry, now, nextAt);
            messageDao.updateOutboxAttempt(messageId, "PENDING", nextRetry, now);
            return false;
        }
    }

    @NonNull
    private static String resolveResourceType(String messageType) {
        if ("IMAGE".equals(messageType)) {
            return CloudinaryConfig.RESOURCE_IMAGE;
        }
        if ("VOICE".equals(messageType)) {
            return CloudinaryConfig.RESOURCE_VIDEO;
        }
        return CloudinaryConfig.RESOURCE_RAW;
    }
}
