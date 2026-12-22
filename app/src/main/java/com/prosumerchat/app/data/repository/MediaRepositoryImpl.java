package com.prosumerchat.app.data.repository;

import android.content.ContentResolver;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.provider.OpenableColumns;

import androidx.annotation.NonNull;
import androidx.lifecycle.LiveData;

import com.prosumerchat.app.data.local.room.AppDatabase;
import com.prosumerchat.app.data.local.room.ChatDao;
import com.prosumerchat.app.data.local.room.dao.MediaCacheDao;
import com.prosumerchat.app.data.local.room.MessageDao;
import com.prosumerchat.app.data.local.room.OutboxDao;
import com.prosumerchat.app.data.local.room.ChatEntity;
import com.prosumerchat.app.data.local.room.MessageEntity;
import com.prosumerchat.app.data.local.room.OutboxEntity;
import com.prosumerchat.app.data.remote.CloudinaryConfig;
import com.prosumerchat.app.data.remote.FirestoreMediaMessageService;
import com.prosumerchat.app.data.remote.MediaDeduplicationRepository;
import com.prosumerchat.app.domain.InputSanitizer;
import com.prosumerchat.app.media.cache.MediaCacheManager;
import com.prosumerchat.app.media.file.FileValidator;
import com.prosumerchat.app.media.image.ImageCompressor;
import com.prosumerchat.app.media.voice.VoiceRecorderManager;
import com.prosumerchat.app.security.TinkKeysetManager;
import com.prosumerchat.app.util.AppExecutors;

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
        this.db = obtainDatabaseSafely(this.appContext);
        this.messageDao = db.messageDao();
        this.outboxDao = db.outboxDao();
        this.chatDao = db.chatDao();
        this.cacheDao = db.mediaCacheDao();
        this.cacheManager = new MediaCacheManager(this.appContext);
        this.dedupRepository = new MediaDeduplicationRepository();
        this.firestoreService = new FirestoreMediaMessageService();
    }

    @NonNull
    private static AppDatabase obtainDatabaseSafely(@NonNull Context appCtx) {
        if (!AppExecutors.isMainThread()) {
            TinkKeysetManager.initialize(appCtx);
            return AppDatabase.getInstance(appCtx);
        }
        try {
            return AppExecutors.getInstance().diskIO().submit(() -> {
                TinkKeysetManager.initialize(appCtx);
                return AppDatabase.getInstance(appCtx);
            }).get();
        } catch (Exception e) {
            throw new IllegalStateException("Không thể khởi tạo AppDatabase trên diskIO", e);
        }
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
        String sanitized = InputSanitizer.sanitizeChatMessage(textContent);
        if (sanitized.isEmpty()) {
            return;
        }
        ioExecutor.execute(() -> {
            ensureChatExists(chatId);
            long now = System.currentTimeMillis();
            String msgId = UUID.randomUUID().toString();

            MessageEntity msg = new MessageEntity(msgId, chatId, senderId, senderName, sanitized, now, "PENDING");

            OutboxEntity outbox = new OutboxEntity(
                    msgId, chatId, 0L, "SEND_TEXT", sanitized, "PENDING", 0, 0L, 0L
            );

            messageDao.enqueueOutgoingMessageAtomic(chatDao, outboxDao, msg, outbox);
            OutboxScheduler.enqueueOneTimeSync(appContext);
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
                boolean pinOffline = chat.isWorkTab();
                int queuedCount = 0;
                int skippedCount = 0;
                String firstError = null;
                String sharedAlbumId = imageUris.size() >= 2 ? UUID.randomUUID().toString() : null;
                int totalImages = imageUris.size();

                for (int idx = 0; idx < totalImages; idx++) {
                    Uri uri = imageUris.get(idx);
                    try {
                        ImageCompressor.CompressedImageResult compressed =
                                ImageCompressor.compressForChat(appContext, uri, isHdMode);

                        android.graphics.BitmapFactory.Options dimOpts = new android.graphics.BitmapFactory.Options();
                        dimOpts.inJustDecodeBounds = true;
                        android.graphics.BitmapFactory.decodeFile(compressed.outputFile.getAbsolutePath(), dimOpts);

                        String msgId = UUID.randomUUID().toString();
                        File cachedFile = cacheManager.storeInCache(
                                msgId, null, chatId, "IMAGE",
                                compressed.outputFile, "image.webp", pinOffline
                        );

                        long now = System.currentTimeMillis();
                        String preview = isHdMode ? "[Ảnh HD]" : "[Hình ảnh]";

                        MessageEntity msg = new MessageEntity(msgId, chatId, senderId, senderName, preview, now, "UPLOADING");
                        msg.setType("IMAGE");
                        msg.setThumbnailBase64(compressed.thumbnailBase64);
                        msg.setLocalCachePath(cachedFile.getAbsolutePath());
                        msg.setFileName(cachedFile.getName());
                        msg.setFileSize(compressed.fileSize);
                        msg.setMimeType("image/webp");
                        msg.setMediaWidth(Math.max(0, dimOpts.outWidth));
                        msg.setMediaHeight(Math.max(0, dimOpts.outHeight));
                        if (sharedAlbumId != null) {
                            msg.setAlbumId(sharedAlbumId);
                            msg.setAlbumIndex(idx);
                            msg.setAlbumCount(totalImages);
                        }

                        OutboxEntity outbox = new OutboxEntity(
                                msgId, chatId, 0L, "UPLOAD_MEDIA", null, "PENDING", 0, 0L, 0L
                        );
                        outbox.setLocalFilePath(cachedFile.getAbsolutePath());
                        outbox.setMimeType("image/webp");
                        outbox.setResourceType(CloudinaryConfig.RESOURCE_IMAGE);
                        outbox.setHdImage(isHdMode);

                        messageDao.enqueueOutgoingMessageAtomic(chatDao, outboxDao, msg, outbox);
                        queuedCount++;
                    } catch (Exception itemEx) {
                        skippedCount++;
                        if (firstError == null) {
                            firstError = itemEx.getMessage();
                        }
                    }
                }

                if (queuedCount > 0) {
                    OutboxScheduler.enqueueOneTimeSync(appContext);
                    callback.onQueued(queuedCount, skippedCount);
                } else {
                    callback.onRejected(firstError != null ? firstError : "Không thể xử lý ảnh");
                }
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
                        msgId, null, chatId, "FILE", tempFile, fileName, chat.isWorkTab()
                );
                //noinspection ResultOfMethodCallIgnored
                tempFile.delete();

                long now = System.currentTimeMillis();
                String resolvedMime = mimeType != null ? mimeType : "application/octet-stream";

                MessageEntity msg = new MessageEntity(msgId, chatId, senderId, senderName, fileName, now, "UPLOADING");
                msg.setType("FILE");
                msg.setLocalCachePath(cachedFile.getAbsolutePath());
                msg.setFileName(fileName);
                msg.setFileSize(cachedFile.length());
                msg.setMimeType(resolvedMime);

                OutboxEntity outbox = new OutboxEntity(
                        msgId, chatId, 0L, "UPLOAD_MEDIA", null, "PENDING", 0, 0L, 0L
                );
                outbox.setLocalFilePath(cachedFile.getAbsolutePath());
                outbox.setMimeType(resolvedMime);
                outbox.setResourceType(CloudinaryConfig.RESOURCE_RAW);

                messageDao.enqueueOutgoingMessageAtomic(chatDao, outboxDao, msg, outbox);

                OutboxScheduler.enqueueOneTimeSync(appContext);
                callback.onQueued(1);
            } catch (Exception e) {
                callback.onRejected("Không thể gửi tệp: " + e.getMessage());
            }
        });
    }

    @Override
    public void sendVideo(@NonNull String chatId,
                          @NonNull String senderId,
                          @NonNull String senderName,
                          @NonNull Uri videoUri,
                          @NonNull EnqueueCallback callback) {
        ioExecutor.execute(() -> {
            try {
                String fileName = queryDisplayName(videoUri);
                String mimeType = appContext.getContentResolver().getType(videoUri);
                String resolvedMime = (mimeType != null && !mimeType.trim().isEmpty()) ? mimeType : "video/mp4";
                File tempFile = copyUriToTempFile(videoUri, fileName);

                if (tempFile.length() <= 0L) {
                    //noinspection ResultOfMethodCallIgnored
                    tempFile.delete();
                    callback.onRejected("Video rỗng hoặc không đọc được");
                    return;
                }
                if (tempFile.length() > CloudinaryConfig.MAX_FREE_TIER_FILE_BYTES) {
                    //noinspection ResultOfMethodCallIgnored
                    tempFile.delete();
                    callback.onRejected("Video vượt quá giới hạn 10 MB");
                    return;
                }

                ChatEntity chat = ensureChatExists(chatId);
                String msgId = UUID.randomUUID().toString();
                File cachedFile = cacheManager.storeInCache(
                        msgId, null, chatId, "VIDEO", tempFile, fileName, chat.isWorkTab()
                );
                //noinspection ResultOfMethodCallIgnored
                tempFile.delete();

                long now = System.currentTimeMillis();
                MessageEntity msg = new MessageEntity(msgId, chatId, senderId, senderName, "[Video] " + fileName, now, "UPLOADING");
                msg.setType("VIDEO");
                msg.setLocalCachePath(cachedFile.getAbsolutePath());
                msg.setFileName(fileName);
                msg.setFileSize(cachedFile.length());
                msg.setMimeType(resolvedMime);

                OutboxEntity outbox = new OutboxEntity(
                        msgId, chatId, 0L, "UPLOAD_MEDIA", null, "PENDING", 0, 0L, 0L
                );
                outbox.setLocalFilePath(cachedFile.getAbsolutePath());
                outbox.setMimeType(resolvedMime);
                outbox.setResourceType(CloudinaryConfig.RESOURCE_VIDEO);

                messageDao.enqueueOutgoingMessageAtomic(chatDao, outboxDao, msg, outbox);

                OutboxScheduler.enqueueOneTimeSync(appContext);
                callback.onQueued(1);
            } catch (Exception e) {
                callback.onRejected("Không thể gửi video: " + e.getMessage());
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
                        msgId, null, chatId, "VOICE",
                        recording.audioFile, recording.audioFile.getName(), chat.isWorkTab()
                );

                long now = System.currentTimeMillis();

                MessageEntity msg = new MessageEntity(msgId, chatId, senderId, senderName, "[Tin nhắn thoại]", now, "UPLOADING");
                msg.setType("VOICE");
                msg.setLocalCachePath(cachedFile.getAbsolutePath());
                msg.setFileName(cachedFile.getName());
                msg.setFileSize(cachedFile.length());
                msg.setMimeType("audio/mp4");
                msg.setVoiceDurationMs(recording.durationMs);
                msg.setWaveformData(recording.waveformData);

                OutboxEntity outbox = new OutboxEntity(
                        msgId, chatId, 0L, "UPLOAD_MEDIA", null, "PENDING", 0, 0L, 0L
                );
                outbox.setLocalFilePath(cachedFile.getAbsolutePath());
                outbox.setMimeType("audio/mp4");
                outbox.setResourceType(CloudinaryConfig.RESOURCE_VIDEO);

                messageDao.enqueueOutgoingMessageAtomic(chatDao, outboxDao, msg, outbox);

                OutboxScheduler.enqueueOneTimeSync(appContext);
                callback.onQueued(1);
            } catch (Exception e) {
                callback.onRejected("Không thể lưu tin nhắn thoại: " + e.getMessage());
            }
        });
    }

    @Override
    public void retryMessage(@NonNull String messageId) {
        ioExecutor.execute(() -> {
            OutboxEntity outbox = outboxDao.getByClientTempIdSync(messageId);
            if (outbox != null) {
                outboxDao.updateAttemptState(messageId, "PENDING", 0, 0L, 0L);
                messageDao.updateOutboxAttempt(messageId, "PENDING", 0, 0L);
                OutboxScheduler.enqueueOneTimeSync(appContext);
            }
        });
    }

    @Override
    public void recallMediaMessage(@NonNull String messageId) {
        ioExecutor.execute(() -> {
            MessageEntity msg = messageDao.getMessageByIdSync(messageId);
            if (msg == null || msg.isRecalled()) {
                return;
            }
            String mediaId = msg.getMediaId();
            String localPath = msg.getLocalCachePath();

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
                firestoreService.recallMediaMessageBlocking(msg.getChatId(), messageId);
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
            long seq = messageDao.getMaxLocalSeqSync(targetChatId) + 1L;
            String newId = UUID.randomUUID().toString();

            MessageEntity forwarded = new MessageEntity(
                    newId, targetChatId, senderId, senderName, sourceMessage.getContent(), now, "PENDING"
            );
            forwarded.setType(sourceMessage.getType());
            forwarded.setMediaId(sourceMessage.getMediaId());
            forwarded.setMediaUrl(sourceMessage.getMediaUrl());
            forwarded.setThumbnailBase64(sourceMessage.getThumbnailBase64());
            forwarded.setLocalCachePath(sourceMessage.getLocalCachePath());
            forwarded.setFileName(sourceMessage.getFileName());
            forwarded.setFileSize(sourceMessage.getFileSize());
            forwarded.setMimeType(sourceMessage.getMimeType());
            forwarded.setVoiceDurationMs(sourceMessage.getVoiceDurationMs());
            forwarded.setWaveformData(sourceMessage.getWaveformData());
            forwarded.setLocalSeq(seq);

            // Tái sử dụng mediaId/mediaUrl, không upload lại Cloudinary.
            // LƯU Ý: enum `kind` hiện chỉ có SEND_TEXT | UPLOAD_MEDIA — dùng SEND_TEXT vì
            // không cần upload. Cần xác nhận lại với OutboxWorker rằng nó xử lý đúng khi
            // SEND_TEXT nhưng có mediaId/mediaUrl kèm theo (tức "gửi thẳng, không upload").
            OutboxEntity outbox = new OutboxEntity(
                    newId, targetChatId, 0L, "SEND_TEXT", sourceMessage.getContent(), "PENDING", 0, 0L, 0L
            );
            outbox.setMediaId(sourceMessage.getMediaId());
            outbox.setMediaUrl(sourceMessage.getMediaUrl());

            messageDao.enqueueOutgoingMessageAtomic(chatDao, outboxDao, forwarded, outbox);

            String sourceMediaId = sourceMessage.getMediaId();
            if (sourceMediaId != null && !sourceMediaId.isEmpty()) {
                try {
                    dedupRepository.incrementRefCountBlocking(sourceMediaId);
                } catch (Exception ignored) {
                }
            }
            OutboxScheduler.enqueueOneTimeSync(appContext);
        });
    }

    @NonNull
    @Override
    public LiveData<List<MessageEntity>> observeMessages(@NonNull String chatId) {
        return messageDao.getMessagesForChat(chatId);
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

    private void updateChatLastMessage(@NonNull String chatId, @NonNull String preview,
                                       @NonNull String senderName, long timestamp) {
        ChatEntity chat = chatDao.getChatByIdSync(chatId);
        if (chat != null) {
            chat.setLastMessagePreview(preview);
            chat.setLastMessageSenderName(senderName);
            chat.setLastMessageTimestamp(timestamp);
            chat.setUpdatedAt(timestamp);
            chatDao.update(chat);
        }
    }

    @NonNull
    private ChatEntity ensureChatExists(@NonNull String chatId) {
        ChatEntity existing = chatDao.getChatByIdSync(chatId);
        if (existing != null) {
            return existing;
        }
        long now = System.currentTimeMillis();
        ChatEntity created = new ChatEntity(
                chatId, "DIRECT", "Demo Media Chat", null,
                "", "", now, 0,
                false, false, false, false, false, false, now
        );
        chatDao.insert(created);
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

    @Override
    public void setDocumentPinned(@NonNull String chatId,
                                  @NonNull String messageId,
                                  boolean pinned,
                                  @NonNull DocPinCallback callback) {
        ioExecutor.execute(() -> {
            MessageEntity msg = messageDao.getMessageByIdSync(messageId);
            if (msg == null || msg.isRecalled() || !"FILE".equals(msg.getType())) {
                postPinError(callback, PIN_ERROR_FAILED);
                return;
            }
            if (msg.isDocPinned() == pinned) {
                AppExecutors.getInstance().mainThread().execute(() -> callback.onDone(pinned));
                return;
            }
            if (pinned && !com.prosumerchat.app.ui.sharedmedia.SharedMediaFilterPolicy.canPinMore(
                    messageDao.countPinnedDocsSync(chatId))) {
                postPinError(callback, PIN_ERROR_LIMIT);
                return;
            }
            messageDao.updateDocPinned(messageId, pinned);
            com.google.firebase.firestore.FirebaseFirestore firestore;
            try {
                firestore = com.google.firebase.firestore.FirebaseFirestore.getInstance();
            } catch (IllegalStateException e) {
                messageDao.updateDocPinned(messageId, !pinned);
                postPinError(callback, PIN_ERROR_FAILED);
                return;
            }
            firestore.collection("chats").document(chatId)
                    .collection("messages").document(messageId)
                    .update("docPinned", pinned)
                    .addOnSuccessListener(unused -> callback.onDone(pinned))
                    .addOnFailureListener(e -> {
                        android.util.Log.w("MediaRepositoryImpl", "setDocumentPinned rejected", e);
                        ioExecutor.execute(() -> messageDao.updateDocPinned(messageId, !pinned));
                        callback.onError(PIN_ERROR_FAILED);
                    });
        });
    }

    private static void postPinError(@NonNull DocPinCallback callback, @NonNull String reason) {
        AppExecutors.getInstance().mainThread().execute(() -> callback.onError(reason));
    }
}
