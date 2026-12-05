package com.prosumerchat.app.data.repository;

import android.content.ContentResolver;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.provider.OpenableColumns;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.lifecycle.LiveData;

import com.prosumerchat.app.data.local.AppDatabase;
import com.prosumerchat.app.data.local.dao.ChatDao;
import com.prosumerchat.app.data.local.dao.MediaCacheDao;
import com.prosumerchat.app.data.local.dao.MessageDao;
import com.prosumerchat.app.data.local.dao.OutboxDao;
import com.prosumerchat.app.data.local.entity.ChatEntity;
import com.prosumerchat.app.data.local.entity.MessageEntity;
import com.prosumerchat.app.data.local.entity.OutboxEntity;
import com.prosumerchat.app.data.remote.CloudinaryConfig;
import com.prosumerchat.app.data.remote.FirestoreMediaMessageService;
import com.prosumerchat.app.data.remote.MediaDeduplicationRepository;
import com.prosumerchat.app.domain.InputSanitizer;
import com.prosumerchat.app.media.cache.MediaCacheManager;
import com.prosumerchat.app.media.file.FileValidator;
import com.prosumerchat.app.media.image.ImageCompressor;
import com.prosumerchat.app.media.voice.VoiceRecorderManager;
import com.prosumerchat.app.outbox.OutboxSyncWorker;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Triển khai đầy đủ MediaRepository tuân thủ SSOT (Room DB) & Outbox 2 giai đoạn (FR-03.03, FR-05.01–04).
 */
public final class MediaRepositoryImpl implements MediaRepository {
    private static volatile MediaRepositoryImpl instance;

    private final Context appContext;
    private final AppDatabase db;
    private final MessageDao messageDao;
    private final OutboxDao outboxDao;
    private final ChatDao chatDao;
    private final MediaCacheDao cacheDao;
    private final MediaCacheManager cacheManager;
    private final MediaDeduplicationRepository dedupRepository;
    private final FirestoreMediaMessageService firestoreService;
    private final ExecutorService ioExecutor = Executors.newFixedThreadPool(3);

    private MediaRepositoryImpl(@NonNull Context context) {
        this.appContext = context.getApplicationContext();
        this.db = AppDatabase.getInstance(this.appContext);
        this.messageDao = db.messageDao();
        this.outboxDao = db.outboxDao();
        this.chatDao = db.chatDao();
        this.cacheDao = db.mediaCacheDao();
        this.cacheManager = new MediaCacheManager(this.appContext);
        this.dedupRepository = new MediaDeduplicationRepository();
        this.firestoreService = new FirestoreMediaMessageService();
    }

    @NonNull
    public static MediaRepositoryImpl getInstance(@NonNull Context context) {
        if (instance == null) {
            synchronized (MediaRepositoryImpl.class) {
                if (instance == null) {
                    instance = new MediaRepositoryImpl(context);
                }
            }
        }
        return instance;
    }

    @Override
    public void sendTextMessage(@NonNull String chatId,
                                @NonNull String senderId,
                                @NonNull String senderName,
                                @NonNull String textContent) {
        ioExecutor.execute(() -> {
            ensureChatExists(chatId);
            long now = System.currentTimeMillis();
            long seq = messageDao.getMaxLocalSeq(chatId) + 1L;
            String msgId = UUID.randomUUID().toString();

            MessageEntity msg = new MessageEntity(msgId, chatId, senderId, "TEXT", "PENDING");
            msg.senderName = senderName;
            msg.content = textContent;
            msg.localSeq = seq;
            msg.timestamp = now;

            OutboxEntity outbox = new OutboxEntity(
                    UUID.randomUUID().toString(),
                    msgId,
                    chatId,
                    seq,
                    "SEND",
                    "QUEUED"
            );

            db.runInTransaction(() -> {
                messageDao.upsert(msg);
                outboxDao.upsert(outbox);
                chatDao.updateLastMessage(chatId, textContent, senderName, now);
            });
            OutboxSyncWorker.enqueue(appContext);
        });
    }

    @Override
    public void sendImages(@NonNull String chatId,
                           @NonNull String senderId,
                           @NonNull String senderName,
                           @NonNull List<Uri> imageUris,
                           boolean isHdMode,
                           @NonNull EnqueueCallback callback) {
        if (imageUris.isEmpty()) {
            callback.onRejected("Chưa chọn hình ảnh nào");
            return;
        }
        if (imageUris.size() > CloudinaryConfig.MAX_IMAGES_PER_SELECTION) {
            callback.onRejected("Chỉ được chọn tối đa 10 ảnh mỗi lần");
            return;
        }

        ioExecutor.execute(() -> {
            try {
                ChatEntity chat = ensureChatExists(chatId);
                boolean pinOffline = chat.isWorkTab;
                int queuedCount = 0;

                for (Uri uri : imageUris) {
                    ImageCompressor.CompressedImageResult compressed =
                            ImageCompressor.compressForChat(appContext, uri, isHdMode);

                    String msgId = UUID.randomUUID().toString();
                    File cachedFile = cacheManager.storeInCache(
                            msgId,
                            null,
                            chatId,
                            "IMAGE",
                            compressed.outputFile,
                            "image.webp",
                            pinOffline
                    );

                    long now = System.currentTimeMillis();
                    long seq = messageDao.getMaxLocalSeq(chatId) + 1L;

                    MessageEntity msg = new MessageEntity(msgId, chatId, senderId, "IMAGE", "PENDING");
                    msg.senderName = senderName;
                    msg.content = isHdMode ? "[Ảnh HD]" : "[Hình ảnh]";
                    msg.thumbnailBase64 = compressed.thumbnailBase64;
                    msg.localCachePath = cachedFile.getAbsolutePath();
                    msg.fileName = cachedFile.getName();
                    msg.fileSize = compressed.fileSize;
                    msg.mimeType = "image/webp";
                    msg.localSeq = seq;
                    msg.timestamp = now;

                    OutboxEntity outbox = new OutboxEntity(
                            UUID.randomUUID().toString(),
                            msgId,
                            chatId,
                            seq,
                            "UPLOAD",
                            "QUEUED"
                    );
                    outbox.localFilePath = cachedFile.getAbsolutePath();
                    outbox.mimeType = "image/webp";
                    outbox.resourceType = CloudinaryConfig.RESOURCE_IMAGE;
                    outbox.isHdImage = isHdMode;

                    db.runInTransaction(() -> {
                        messageDao.upsert(msg);
                        outboxDao.upsert(outbox);
                        chatDao.updateLastMessage(chatId, "[Hình ảnh]", senderName, now);
                    });
                    queuedCount++;
                }

                OutboxSyncWorker.enqueue(appContext);
                callback.onQueued(queuedCount);
            } catch (Exception e) {
                callback.onRejected("Không thể xử lý ảnh: " + e.getMessage());
            }
        });
    }

    @Override
    public void sendDocument(@NonNull String chatId,
                             @NonNull String senderId,
                             @NonNull String senderName,
                             @NonNull Uri documentUri,
                             @NonNull EnqueueCallback callback) {
        ioExecutor.execute(() -> {
            try {
                String fileName = queryDisplayName(documentUri);
                String mimeType = appContext.getContentResolver().getType(documentUri);
                File tempFile = copyUriToTempFile(documentUri, fileName);

                FileValidator.ValidationResult validation = FileValidator.validateDocument(tempFile, mimeType);
                if (!validation.isValid) {
                    //noinspection ResultOfMethodCallIgnored
                    tempFile.delete();
                    callback.onRejected(validation.message);
                    return;
                }

                ChatEntity chat = ensureChatExists(chatId);
                String msgId = UUID.randomUUID().toString();
                File cachedFile = cacheManager.storeInCache(
                        msgId,
                        null,
                        chatId,
                        "FILE",
                        tempFile,
                        fileName,
                        chat.isWorkTab
                );
                //noinspection ResultOfMethodCallIgnored
                tempFile.delete();

                long now = System.currentTimeMillis();
                long seq = messageDao.getMaxLocalSeq(chatId) + 1L;

                MessageEntity msg = new MessageEntity(msgId, chatId, senderId, "FILE", "PENDING");
                msg.senderName = senderName;
                msg.content = fileName;
                msg.localCachePath = cachedFile.getAbsolutePath();
                msg.fileName = fileName;
                msg.fileSize = cachedFile.length();
                msg.mimeType = mimeType != null ? mimeType : "application/octet-stream";
                msg.localSeq = seq;
                msg.timestamp = now;

                OutboxEntity outbox = new OutboxEntity(
                        UUID.randomUUID().toString(),
                        msgId,
                        chatId,
                        seq,
                        "UPLOAD",
                        "QUEUED"
                );
                outbox.localFilePath = cachedFile.getAbsolutePath();
                outbox.mimeType = msg.mimeType;
                outbox.resourceType = CloudinaryConfig.RESOURCE_RAW;

                db.runInTransaction(() -> {
                    messageDao.upsert(msg);
                    outboxDao.upsert(outbox);
                    chatDao.updateLastMessage(chatId, "[Tệp] " + fileName, senderName, now);
                });

                OutboxSyncWorker.enqueue(appContext);
                callback.onQueued(1);
            } catch (Exception e) {
                callback.onRejected("Không thể gửi tệp: " + e.getMessage());
            }
        });
    }

    @Override
    public void sendVoiceNote(@NonNull String chatId,
                              @NonNull String senderId,
                              @NonNull String senderName,
                              @NonNull VoiceRecorderManager.RecordingResult recording,
                              @NonNull EnqueueCallback callback) {
        ioExecutor.execute(() -> {
            try {
                ChatEntity chat = ensureChatExists(chatId);
                String msgId = UUID.randomUUID().toString();
                File cachedFile = cacheManager.storeInCache(
                        msgId,
                        null,
                        chatId,
                        "VOICE",
                        recording.audioFile,
                        recording.audioFile.getName(),
                        chat.isWorkTab
                );

                long now = System.currentTimeMillis();
                long seq = messageDao.getMaxLocalSeq(chatId) + 1L;

                MessageEntity msg = new MessageEntity(msgId, chatId, senderId, "VOICE", "PENDING");
                msg.senderName = senderName;
                msg.content = "[Tin nhắn thoại]";
                msg.localCachePath = cachedFile.getAbsolutePath();
                msg.fileName = cachedFile.getName();
                msg.fileSize = cachedFile.length();
                msg.mimeType = "audio/mp4";
                msg.voiceDurationMs = recording.durationMs;
                msg.waveformData = recording.waveformData;
                msg.localSeq = seq;
                msg.timestamp = now;

                OutboxEntity outbox = new OutboxEntity(
                        UUID.randomUUID().toString(),
                        msgId,
                        chatId,
                        seq,
                        "UPLOAD",
                        "QUEUED"
                );
                outbox.localFilePath = cachedFile.getAbsolutePath();
                outbox.mimeType = "audio/mp4";
                outbox.resourceType = CloudinaryConfig.RESOURCE_VIDEO;

                db.runInTransaction(() -> {
                    messageDao.upsert(msg);
                    outboxDao.upsert(outbox);
                    chatDao.updateLastMessage(chatId, "[Tin nhắn thoại]", senderName, now);
                });

                OutboxSyncWorker.enqueue(appContext);
                callback.onQueued(1);
            } catch (Exception e) {
                callback.onRejected("Không thể lưu tin nhắn thoại: " + e.getMessage());
            }
        });
    }

    @Override
    public void retryMessage(@NonNull String messageId) {
        ioExecutor.execute(() -> {
            OutboxEntity outbox = outboxDao.getByMessageIdSync(messageId);
            if (outbox != null) {
                outboxDao.updateRetry(outbox.id, "QUEUED", 0, 0L);
                messageDao.updateStatus(messageId, "PENDING");
                OutboxSyncWorker.enqueue(appContext);
            }
        });
    }

    @Override
    public void recallMediaMessage(@NonNull String messageId) {
        ioExecutor.execute(() -> {
            MessageEntity msg = messageDao.getByIdSync(messageId);
            if (msg == null || msg.isRecalled) {
                return;
            }
            String mediaId = msg.mediaId;
            String localPath = msg.localCachePath;

            messageDao.markRecalled(messageId);
            cacheDao.deleteByKey(messageId);
            if (localPath != null) {
                File f = new File(localPath);
                if (f.exists() && (mediaId == null || messageDao.countActiveReferencesByMediaId(mediaId) == 0)) {
                    //noinspection ResultOfMethodCallIgnored
                    f.delete();
                }
            }

            try {
                firestoreService.recallMediaMessageBlocking(msg.chatId, messageId);
                if (mediaId != null && !mediaId.isEmpty()) {
                    dedupRepository.decrementRefCountBlocking(mediaId);
                }
            } catch (Exception ignored) {
            }
        });
    }

    @Override
    public void forwardMediaMessage(@NonNull MessageEntity sourceMessage,
                                    @NonNull String targetChatId,
                                    @NonNull String senderId,
                                    @NonNull String senderName) {
        ioExecutor.execute(() -> {
            ensureChatExists(targetChatId);
            long now = System.currentTimeMillis();
            long seq = messageDao.getMaxLocalSeq(targetChatId) + 1L;
            String newId = UUID.randomUUID().toString();

            MessageEntity forwarded = new MessageEntity(newId, targetChatId, senderId, sourceMessage.type, "PENDING");
            forwarded.senderName = senderName;
            forwarded.content = sourceMessage.content;
            forwarded.mediaId = sourceMessage.mediaId;
            forwarded.mediaUrl = sourceMessage.mediaUrl;
            forwarded.thumbnailBase64 = sourceMessage.thumbnailBase64;
            forwarded.localCachePath = sourceMessage.localCachePath;
            forwarded.fileName = sourceMessage.fileName;
            forwarded.fileSize = sourceMessage.fileSize;
            forwarded.mimeType = sourceMessage.mimeType;
            forwarded.voiceDurationMs = sourceMessage.voiceDurationMs;
            forwarded.waveformData = sourceMessage.waveformData;
            forwarded.localSeq = seq;
            forwarded.timestamp = now;

            // Tái sử dụng mediaId/mediaUrl nên kind = "SEND" (không upload lại Cloudinary)
            OutboxEntity outbox = new OutboxEntity(
                    UUID.randomUUID().toString(),
                    newId,
                    targetChatId,
                    seq,
                    "SEND",
                    "QUEUED"
            );
            outbox.mediaId = sourceMessage.mediaId;
            outbox.mediaUrl = sourceMessage.mediaUrl;

            db.runInTransaction(() -> {
                messageDao.upsert(forwarded);
                outboxDao.upsert(outbox);
            });

            if (sourceMessage.mediaId != null && !sourceMessage.mediaId.isEmpty()) {
                try {
                    dedupRepository.incrementRefCountBlocking(sourceMessage.mediaId);
                } catch (Exception ignored) {
                }
            }
            OutboxSyncWorker.enqueue(appContext);
        });
    }

    @NonNull
    @Override
    public LiveData<List<MessageEntity>> observeMessages(@NonNull String chatId) {
        return messageDao.observeMessagesByChat(chatId);
    }

    @NonNull
    @Override
    public LiveData<List<MessageEntity>> observeSharedImages(@NonNull String chatId) {
        return messageDao.observeSharedMediaByType(chatId, "IMAGE");
    }

    @NonNull
    @Override
    public LiveData<List<MessageEntity>> observeSharedFiles(@NonNull String chatId) {
        return messageDao.observeSharedMediaByType(chatId, "FILE");
    }

    @NonNull
    @Override
    public LiveData<List<MessageEntity>> observeSharedVoices(@NonNull String chatId) {
        return messageDao.observeSharedMediaByType(chatId, "VOICE");
    }

    @NonNull
    @Override
    public LiveData<List<MessageEntity>> observeSharedLinksMessages(@NonNull String chatId) {
        return messageDao.observeTextMessagesWithLinks(
                chatId,
                InputSanitizer.sanitizeLikeQuery("http://"),
                InputSanitizer.sanitizeLikeQuery("https://")
        );
    }

    @NonNull
    private ChatEntity ensureChatExists(@NonNull String chatId) {
        ChatEntity existing = chatDao.getChatByIdSync(chatId);
        if (existing != null) {
            return existing;
        }
        ChatEntity created = new ChatEntity(chatId, "DIRECT");
        created.title = "Demo Media Chat";
        created.updatedAt = System.currentTimeMillis();
        chatDao.upsert(created);
        return created;
    }

    @NonNull
    private String queryDisplayName(@NonNull Uri uri) {
        ContentResolver cr = appContext.getContentResolver();
        try (Cursor cursor = cr.query(uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) {
                String name = cursor.getString(0);
                if (name != null && !name.trim().isEmpty()) {
                    return name.trim();
                }
            }
        } catch (Exception ignored) {
        }
        String last = uri.getLastPathSegment();
        return last != null ? last : ("document_" + System.currentTimeMillis());
    }

    @NonNull
    private File copyUriToTempFile(@NonNull Uri uri, @NonNull String fileName) throws IOException {
        File dir = new File(appContext.getCacheDir(), "incoming_docs");
        if (!dir.exists() && !dir.mkdirs()) {
            throw new IOException("Không tạo được thư mục tạm");
        }
        File out = new File(dir, System.currentTimeMillis() + "_" + fileName.replaceAll("[^a-zA-Z0-9._-]", "_"));
        try (InputStream is = appContext.getContentResolver().openInputStream(uri);
             FileOutputStream fos = new FileOutputStream(out)) {
            if (is == null) {
                throw new IOException("Không thể đọc tệp từ URI");
            }
            byte[] buf = new byte[8192];
            int len;
            while ((len = is.read(buf)) > 0) {
                fos.write(buf, 0, len);
            }
        }
        return out;
    }
}
