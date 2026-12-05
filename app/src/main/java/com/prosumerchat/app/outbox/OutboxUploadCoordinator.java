package com.prosumerchat.app.outbox;

import android.content.Context;

import androidx.annotation.NonNull;

import com.prosumerchat.app.data.local.AppDatabase;
import com.prosumerchat.app.data.local.dao.MessageDao;
import com.prosumerchat.app.data.local.dao.OutboxDao;
import com.prosumerchat.app.data.local.entity.MessageEntity;
import com.prosumerchat.app.data.local.entity.OutboxEntity;
import com.prosumerchat.app.data.remote.CloudinaryConfig;
import com.prosumerchat.app.data.remote.CloudinaryUploadService;
import com.prosumerchat.app.data.remote.FirestoreMediaMessageService;
import com.prosumerchat.app.data.remote.MediaDeduplicationRepository;
import com.prosumerchat.app.media.file.HashUtils;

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
        MessageEntity message = messageDao.getByIdSync(item.messageId);
        if (message == null) {
            outboxDao.deleteById(item.id);
            return true;
        }

        if (simulateOffline) {
            messageDao.updateStatus(message.id, "PENDING");
            outboxDao.updateState(item.id, "QUEUED");
            return false;
        }

        boolean isMedia = "IMAGE".equals(message.type)
                || "FILE".equals(message.type)
                || "VOICE".equals(message.type);

        OutboxUploadDecision.Action action = OutboxUploadDecision.decideNextAction(
                item.kind,
                item.mediaId,
                item.mediaUrl,
                item.retryCount,
                isMedia
        );

        if (action == OutboxUploadDecision.Action.MARK_PERMANENT_FAILURE) {
            messageDao.updateStatus(message.id, "FAILED");
            outboxDao.updateState(item.id, "FAILED");
            UploadProgressBus.getInstance().clear(message.id);
            return true;
        }

        try {
            if (action == OutboxUploadDecision.Action.PERFORM_UPLOAD_THEN_SEND) {
                if (item.localFilePath == null || item.localFilePath.isEmpty()) {
                    messageDao.updateStatus(message.id, "FAILED");
                    outboxDao.updateState(item.id, "FAILED");
                    return true;
                }
                File localFile = new File(item.localFilePath);
                if (!localFile.exists()) {
                    messageDao.updateStatus(message.id, "FAILED");
                    outboxDao.updateState(item.id, "FAILED");
                    return true;
                }

                outboxDao.updateState(item.id, "UPLOADING");
                messageDao.updateStatus(message.id, "UPLOADING");

                // 1. Tính mã băm SHA-256 để chống trùng lặp tệp (Deduplication FR-05.02)
                String sha256 = HashUtils.sha256(localFile);

                String resolvedUrl;
                MediaDeduplicationRepository.MediaObjectRecord existing =
                        dedupRepository.tryClaimExistingMediaBlocking(sha256);

                if (existing != null) {
                    // Đã có trên Cloudinary -> bỏ qua upload, tái sử dụng URL và tăng refCount!
                    resolvedUrl = existing.downloadUrl;
                    UploadProgressBus.getInstance().postProgress(message.id, 100);
                } else {
                    String folder = CloudinaryConfig.FOLDER_CHAT_MEDIA + "/" + message.chatId;
                    CloudinaryUploadService.UploadResult uploadResult = cloudinaryService.uploadBlocking(
                            localFile,
                            folder,
                            item.resourceType,
                            percent -> UploadProgressBus.getInstance().postProgress(message.id, percent)
                    );
                    resolvedUrl = uploadResult.secureUrl;

                    dedupRepository.registerUploadedMediaBlocking(
                            sha256,
                            uploadResult.publicId,
                            uploadResult.secureUrl,
                            message.fileName,
                            localFile.length(),
                            item.mimeType,
                            message.senderId
                    );
                }

                // Lưu NGAY mediaId & mediaUrl để chống re-upload nếu bước SEND sau đó rớt mạng
                item.mediaId = sha256;
                item.mediaUrl = resolvedUrl;
                item.kind = "SEND";
                outboxDao.markUploadCompleted(item.id, sha256, resolvedUrl);
                message.mediaId = sha256;
                message.mediaUrl = resolvedUrl;
                messageDao.updateUploadedMedia(message.id, sha256, resolvedUrl, item.localFilePath);
            }

            // Giai đoạn 2 (SEND): Ghi document Firestore bằng WriteBatch với ID = clientTempId
            if (message.mediaId == null && item.mediaId != null) {
                message.mediaId = item.mediaId;
                message.mediaUrl = item.mediaUrl;
            }
            firestoreMessageService.sendMessageBatchBlocking(message);

            messageDao.updateStatus(message.id, "SENT");
            outboxDao.deleteById(item.id);
            UploadProgressBus.getInstance().clear(message.id);
            return true;
        } catch (Exception e) {
            int nextRetry = item.retryCount + 1;
            if (nextRetry >= OutboxUploadDecision.MAX_RETRIES) {
                messageDao.updateStatus(message.id, "FAILED");
                outboxDao.updateState(item.id, "FAILED");
                UploadProgressBus.getInstance().clear(message.id);
                return true;
            }
            long nextAt = System.currentTimeMillis() + OutboxUploadDecision.computeBackoffDelayMs(nextRetry);
            outboxDao.updateRetry(item.id, "RETRY", nextRetry, nextAt);
            messageDao.updateStatus(message.id, "PENDING");
            return false;
        }
    }
}
