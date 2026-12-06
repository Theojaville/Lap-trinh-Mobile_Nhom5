package com.prosumerchat.app.data.repository;

import android.app.Application;
import android.content.Context;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.lifecycle.LiveData;
import androidx.paging.PagingSource;

import com.google.firebase.Timestamp;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.FieldValue;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.ListenerRegistration;
import com.google.firebase.firestore.Query;
import com.google.firebase.firestore.SetOptions;
import com.google.firebase.firestore.WriteBatch;
import com.prosumerchat.app.data.local.room.AppDatabase;
import com.prosumerchat.app.data.local.room.ChatDao;
import com.prosumerchat.app.data.local.room.ChatEntity;
import com.prosumerchat.app.data.local.room.MessageDao;
import com.prosumerchat.app.data.local.room.MessageEntity;
import com.prosumerchat.app.data.local.room.OutboxDao;
import com.prosumerchat.app.data.local.room.OutboxEntity;
import com.prosumerchat.app.security.TinkKeysetManager;
import com.prosumerchat.app.util.AppExecutors;

import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * ChatRepository — Triển khai {@link MessageRepository} & quản lý dữ liệu hội thoại (SSOT pattern).
 *
 * Dev C (Tuần 1-3):
 * - Tuần 1: CRUD ChatEntity / MessageEntity trên Room DB.
 * - Tuần 2: Paging 3 (PagingSource) + Firestore SnapshotListener (/chats/{chatId}/messages).
 * - Tuần 3: Outbox Pattern 2 giai đoạn (WorkManager + NetworkCallback), serialize mọi lệnh gửi cùng
 *           chatId vào 1 luồng xử lý riêng + @Transaction atomic để chống race-condition localSeq,
 *           đồng bộ trạng thái PENDING -> SENT -> DELIVERED -> SEEN (1-1 & deliveredTo/seenBy nhóm).
 */
public class ChatRepository implements MessageRepository {

    private static final String TAG = "ChatRepository";
    private static final int PAGE_SIZE = 30;
    private static final String COLLECTION_CHATS = "chats";
    private static final String SUBCOLLECTION_MESSAGES = "messages";

    private final ChatDao chatDao;
    private final MessageDao messageDao;
    @Nullable
    private final OutboxDao outboxDao;
    private final ExecutorService executorService;
    @Nullable
    private final Context appContext;
    @Nullable
    private final FirebaseFirestore firestore;
    @Nullable
    private final FirebaseAuth firebaseAuth;
    @Nullable
    private final Runnable onOutboxEnqueued;
    @NonNull
    private final String fallbackUserId;

    /**
     * Bảo đảm mọi lệnh gửi tin CÙNG một chatId được serialize tuần tự trên đúng 1 luồng xử lý,
     * tránh 2 request gửi liên tiếp chồng nhau trước khi @Transaction DB đầu tiên hoàn tất.
     */
    private final ConcurrentHashMap<String, ExecutorService> perChatSendExecutors =
            new ConcurrentHashMap<>();

    public ChatRepository(@NonNull Application application) {
        Context appCtx = application.getApplicationContext();
        AppDatabase db = obtainDatabaseSafely(appCtx);
        this.appContext = appCtx;
        this.chatDao = db.chatDao();
        this.messageDao = db.messageDao();
        this.outboxDao = db.outboxDao();
        this.executorService = Executors.newFixedThreadPool(2);
        this.firestore = FirebaseFirestore.getInstance();
        this.firebaseAuth = FirebaseAuth.getInstance();
        this.onOutboxEnqueued = null;
        this.fallbackUserId = "";
        OutboxNetworkMonitor.register(this.appContext);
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

    public ChatRepository(ChatDao chatDao, MessageDao messageDao, ExecutorService executorService) {
        this(chatDao, messageDao, null, executorService, null, "");
    }

    ChatRepository(@NonNull ChatDao chatDao,
                   @NonNull MessageDao messageDao,
                   @Nullable OutboxDao outboxDao,
                   @NonNull ExecutorService executorService,
                   @Nullable Runnable onOutboxEnqueued,
                   @NonNull String fallbackUserId) {
        this.appContext = null;
        this.chatDao = chatDao;
        this.messageDao = messageDao;
        this.outboxDao = outboxDao;
        this.executorService = executorService;
        this.firestore = null;
        this.firebaseAuth = null;
        this.onOutboxEnqueued = onOutboxEnqueued;
        this.fallbackUserId = fallbackUserId;
    }

    private static boolean isEmpty(@Nullable String value) {
        return value == null || value.isEmpty();
    }

    @NonNull
    private ExecutorService getPerChatSendExecutor(@NonNull String chatId) {
        return perChatSendExecutors.computeIfAbsent(
                chatId,
                key -> Executors.newSingleThreadExecutor()
        );
    }

    // ── Auth Helpers ───────────────────────────────────────────

    @NonNull
    public String getCurrentUserId() {
        if (firebaseAuth == null) {
            return fallbackUserId;
        }
        FirebaseUser user = firebaseAuth.getCurrentUser();
        return user != null ? user.getUid() : "";
    }

    @NonNull
    public String getCurrentUserDisplayName() {
        if (firebaseAuth == null) {
            return "Tôi";
        }
        FirebaseUser user = firebaseAuth.getCurrentUser();
        if (user == null) {
            return "Tôi";
        }
        if (!isEmpty(user.getDisplayName())) {
            return user.getDisplayName();
        }
        if (!isEmpty(user.getEmail())) {
            return user.getEmail();
        }
        return "Tôi";
    }

    // ── Chat Queries (LiveData quan sát trực tiếp từ Room DB) ───

    public LiveData<List<ChatEntity>> getAllActiveChats() {
        return chatDao.getAllActiveChats();
    }

    public LiveData<List<ChatEntity>> getWorkChats() {
        return chatDao.getWorkChats();
    }

    public LiveData<List<ChatEntity>> getUnreadChats() {
        return chatDao.getUnreadChats();
    }

    public LiveData<List<ChatEntity>> getArchivedChats() {
        return chatDao.getArchivedChats();
    }

    public LiveData<ChatEntity> getChatById(String chatId) {
        return chatDao.getChatById(chatId);
    }

    @NonNull
    @Override
    public LiveData<List<MessageEntity>> getMessagesForChat(@NonNull String chatId) {
        return messageDao.getMessagesForChat(chatId);
    }

    // ── Message Paging 3 (FR-03.02) ────────────────────────────

    @NonNull
    @Override
    public PagingSource<Integer, MessageEntity> getMessagesPagingSource(@NonNull String chatId) {
        return messageDao.getMessagesPagingSource(chatId);
    }

    // ── Firestore Realtime Sync & Reverse Pagination ───────────

    @Nullable
    @Override
    public ListenerRegistration observeChatMessages(@NonNull String chatId) {
        if (firestore == null || isEmpty(chatId)) {
            return null;
        }
        return firestore.collection(COLLECTION_CHATS)
                .document(chatId)
                .collection(SUBCOLLECTION_MESSAGES)
                .orderBy("timestamp", Query.Direction.DESCENDING)
                .limit(PAGE_SIZE)
                .addSnapshotListener((snapshots, error) -> {
                    if (error != null) {
                        Log.w(TAG, "SnapshotListener error for chat=" + chatId, error);
                        return;
                    }
                    if (snapshots == null || snapshots.isEmpty()) {
                        return;
                    }
                    List<DocumentSnapshot> docs = snapshots.getDocuments();
                    executorService.execute(() -> upsertFirestoreMessagesSync(chatId, docs, true));
                });
    }

    @Override
    public void loadOlderMessagesFromFirestore(@NonNull String chatId,
                                               @NonNull OnOlderMessagesLoadedCallback callback) {
        if (firestore == null || isEmpty(chatId)) {
            callback.onLoaded(false);
            return;
        }
        executorService.execute(() -> {
            Long oldestTimestamp = messageDao.getOldestSyncedTimestampSync(chatId);
            if (oldestTimestamp == null || oldestTimestamp <= 0L) {
                callback.onLoaded(false);
                return;
            }
            Timestamp startAfterTs = new Timestamp(new Date(oldestTimestamp));
            firestore.collection(COLLECTION_CHATS)
                    .document(chatId)
                    .collection(SUBCOLLECTION_MESSAGES)
                    .orderBy("timestamp", Query.Direction.DESCENDING)
                    .startAfter(startAfterTs)
                    .limit(PAGE_SIZE)
                    .get()
                    .addOnSuccessListener(executorService, querySnapshot -> {
                        if (querySnapshot == null || querySnapshot.isEmpty()) {
                            callback.onLoaded(false);
                            return;
                        }
                        List<DocumentSnapshot> docs = querySnapshot.getDocuments();
                        upsertFirestoreMessagesSync(chatId, docs, false);
                        callback.onLoaded(docs.size() >= PAGE_SIZE);
                    })
                    .addOnFailureListener(executorService, e -> {
                        Log.w(TAG, "Failed to load older messages for chat=" + chatId, e);
                        callback.onLoaded(false);
                    });
        });
    }

    // ── Outbox Giai đoạn 1: Enqueue Offline-Safe (Tuần 3) ──────

    @NonNull
    @Override
    public String sendTextMessage(@NonNull String chatId, @NonNull String rawContent) {
        String content = rawContent.trim();
        if (isEmpty(chatId) || isEmpty(content)) {
            return "";
        }

        final String clientTempId = UUID.randomUUID().toString();
        final String senderId = getCurrentUserId();
        final String senderName = getCurrentUserDisplayName();
        final long localTimestamp = System.currentTimeMillis();

        MessageEntity message = new MessageEntity(
                clientTempId,
                clientTempId,
                chatId,
                senderId,
                senderName,
                content,
                localTimestamp,
                "PENDING",
                0L,
                0,
                0L
        );

        OutboxEntity outbox = new OutboxEntity(
                clientTempId,
                chatId,
                0L,
                "SEND_TEXT",
                content,
                "PENDING",
                0,
                0L,
                0L
        );

        // Serialize toàn bộ thao tác gửi của cùng 1 chatId trên 1 luồng riêng + @Transaction atomic
        getPerChatSendExecutor(chatId).execute(() -> {
            if (outboxDao != null) {
                messageDao.enqueueOutgoingMessageAtomic(chatDao, outboxDao, message, outbox);
                if (appContext != null) {
                    OutboxScheduler.enqueueOneTimeSync(appContext);
                } else if (onOutboxEnqueued != null) {
                    onOutboxEnqueued.run();
                }
            } else {
                // Fallback cho Unit Test không có OutboxDao
                ensureChatExistsSync(chatId);
                messageDao.insert(message);
                updateLocalChatPreviewSync(chatId, content, senderName, localTimestamp);
            }
        });

        return clientTempId;
    }

    @Override
    public void retryFailedMessage(@NonNull String clientTempId) {
        if (isEmpty(clientTempId) || outboxDao == null) {
            return;
        }
        executorService.execute(() -> {
            OutboxEntity outbox = outboxDao.getByClientTempIdSync(clientTempId);
            if (outbox == null) {
                return;
            }
            getPerChatSendExecutor(outbox.getChatId()).execute(() -> {
                outboxDao.updateAttemptState(clientTempId, "PENDING", 0, 0L, 0L);
                messageDao.updateOutboxAttempt(clientTempId, "PENDING", 0, 0L);
                if (appContext != null) {
                    OutboxScheduler.enqueueOneTimeSync(appContext);
                } else if (onOutboxEnqueued != null) {
                    onOutboxEnqueued.run();
                }
            });
        });
    }

    @Override
    public void markChatMessagesAsSeen(@NonNull String chatId) {
        if (isEmpty(chatId)) {
            return;
        }
        final String currentUserId = getCurrentUserId();
        if (isEmpty(currentUserId)) {
            return;
        }

        executorService.execute(() -> {
            ChatEntity chat = chatDao.getChatByIdSync(chatId);
            boolean isGroupChat = chat != null && "GROUP".equals(chat.getType());
            List<MessageEntity> unseen =
                    messageDao.getUnseenIncomingMessagesSync(chatId, currentUserId);

            if (chat != null && chat.getUnreadCount() > 0) {
                chatDao.updateUnreadCount(chatId, 0);
            }

            if ((unseen == null || unseen.isEmpty()) && (chat == null || chat.getUnreadCount() == 0)) {
                return;
            }

            if (unseen != null && !unseen.isEmpty()) {
                for (MessageEntity msg : unseen) {
                    msg.setStatus("SEEN");
                }
                messageDao.upsertFromFirestoreAtomic(unseen);
            }

            if (firestore == null) {
                return;
            }

            WriteBatch batch = firestore.batch();

            if (unseen != null) {
                for (MessageEntity msg : unseen) {
                    if (isGroupChat) {
                        batch.update(
                                firestore.collection(COLLECTION_CHATS)
                                        .document(chatId)
                                        .collection(SUBCOLLECTION_MESSAGES)
                                        .document(msg.getMessageId()),
                                "seenBy",
                                FieldValue.arrayUnion(currentUserId)
                        );
                    } else {
                        batch.update(
                                firestore.collection(COLLECTION_CHATS)
                                        .document(chatId)
                                        .collection(SUBCOLLECTION_MESSAGES)
                                        .document(msg.getMessageId()),
                                "status",
                                "SEEN"
                        );
                    }
                }
            }

            Map<String, Object> unreadReset = new HashMap<>();
            Map<String, Object> unreadMap = new HashMap<>();
            unreadMap.put(currentUserId, 0);
            unreadReset.put("unreadCount", unreadMap);
            batch.set(
                    firestore.collection(COLLECTION_CHATS).document(chatId),
                    unreadReset,
                    SetOptions.merge()
            );

            batch.commit().addOnFailureListener(e ->
                    Log.w(TAG, "Failed to mark messages SEEN for chat=" + chatId, e));
        });
    }

    @Override
    public void updateMessageStatus(@NonNull String messageId, @NonNull String newStatus) {
        if (isEmpty(messageId) || isEmpty(newStatus)) {
            return;
        }
        executorService.execute(() -> {
            MessageEntity existing = messageDao.getMessageByIdSync(messageId);
            if (existing != null
                    && MessageDao.statusRank(newStatus) > MessageDao.statusRank(existing.getStatus())) {
                messageDao.updateStatus(messageId, newStatus);
            }
        });
    }

    // ── Placeholder cho Dev D & Dev B (Hợp đồng interface MessageRepository) ──

    @NonNull
    @Override
    public String sendMediaMessagePlaceholder(@NonNull String chatId,
                                              @NonNull String localUri,
                                              @NonNull String mediaType) {
        // TODO Dev D: Implement 2-phase Outbox cho IMAGE / FILE / VOICE (Cloudinary upload -> Firestore send)
        throw new UnsupportedOperationException("TODO Dev D: Media Outbox chưa được implement ở Tuần 3.");
    }

    @Override
    public void sendReplyMessage(@NonNull String chatId,
                                 @NonNull String rawContent,
                                 @NonNull String replyToMessageId) {
        // TODO Dev B: Implement Reply message (FR-03.04)
        throw new UnsupportedOperationException("TODO Dev B: Reply message chưa được implement.");
    }

    @Override
    public void toggleReaction(@NonNull String chatId,
                               @NonNull String messageId,
                               @NonNull String emoji) {
        // TODO Dev B: Implement Message Reactions (FR-03.04)
        throw new UnsupportedOperationException("TODO Dev B: Message Reactions chưa được implement.");
    }

    @Override
    public void forwardMessages(@NonNull List<String> messageIds, @NonNull String targetChatId) {
        // TODO Dev B: Implement Forward messages (FR-03.04)
        throw new UnsupportedOperationException("TODO Dev B: Forward messages chưa được implement.");
    }

    @Override
    public void editTextMessage(@NonNull String chatId,
                                @NonNull String messageId,
                                @NonNull String newContent) {
        // TODO Dev B: Implement Edit message trong 24h (FR-03.04)
        throw new UnsupportedOperationException("TODO Dev B: Edit message chưa được implement.");
    }

    @Override
    public void recallMessage(@NonNull String chatId, @NonNull String messageId) {
        // TODO Dev B: Implement Recall message trong 24h (FR-03.04)
        throw new UnsupportedOperationException("TODO Dev B: Recall message chưa được implement.");
    }

    // ── Internal Sync & Mapping Helpers ────────────────────────

    private void upsertFirestoreMessagesSync(@NonNull String chatId,
                                             @NonNull List<DocumentSnapshot> docs,
                                             boolean acknowledgeDelivered) {
        ensureChatExistsSync(chatId);
        ChatEntity chat = chatDao.getChatByIdSync(chatId);
        boolean isGroupChat = chat != null && "GROUP".equals(chat.getType());
        String currentUserId = getCurrentUserId();

        List<MessageEntity> entities = new ArrayList<>(docs.size());
        List<String> toMarkDeliveredIds = new ArrayList<>();
        MessageEntity newest = null;

        for (DocumentSnapshot doc : docs) {
            MessageEntity entity = mapSnapshotToEntity(chatId, doc, isGroupChat, currentUserId);
            if (entity != null) {
                entities.add(entity);
                if (newest == null || entity.getTimestamp() > newest.getTimestamp()) {
                    newest = entity;
                }
                if (acknowledgeDelivered
                        && !doc.getMetadata().hasPendingWrites()
                        && !isEmpty(currentUserId)
                        && !Objects.equals(entity.getSenderId(), currentUserId)
                        && shouldAcknowledgeDelivered(doc, entity.getStatus(), isGroupChat, currentUserId)) {
                    toMarkDeliveredIds.add(entity.getMessageId());
                }
            }
        }

        if (!entities.isEmpty()) {
            messageDao.upsertFromFirestoreAtomic(entities);
        }
        if (newest != null) {
            updateLocalChatPreviewSync(
                    chatId,
                    newest.getContent(),
                    newest.getSenderName(),
                    newest.getTimestamp()
            );
        }
        if (!toMarkDeliveredIds.isEmpty()) {
            acknowledgeDeliveredBatch(chatId, toMarkDeliveredIds, isGroupChat, currentUserId);
        }
    }

    private boolean shouldAcknowledgeDelivered(@NonNull DocumentSnapshot doc,
                                               @NonNull String mappedStatus,
                                               boolean isGroupChat,
                                               @NonNull String currentUserId) {
        if (isGroupChat) {
            List<String> deliveredTo = getStringListField(doc, "deliveredTo");
            return !deliveredTo.contains(currentUserId);
        }
        return "SENT".equals(mappedStatus);
    }

    private void acknowledgeDeliveredBatch(@NonNull String chatId,
                                           @NonNull List<String> messageIds,
                                           boolean isGroupChat,
                                           @NonNull String currentUserId) {
        if (firestore == null || messageIds.isEmpty()) {
            return;
        }
        WriteBatch batch = firestore.batch();
        for (String messageId : messageIds) {
            if (isGroupChat) {
                batch.update(
                        firestore.collection(COLLECTION_CHATS)
                                .document(chatId)
                                .collection(SUBCOLLECTION_MESSAGES)
                                .document(messageId),
                        "deliveredTo",
                        FieldValue.arrayUnion(currentUserId)
                );
            } else {
                batch.update(
                        firestore.collection(COLLECTION_CHATS)
                                .document(chatId)
                                .collection(SUBCOLLECTION_MESSAGES)
                                .document(messageId),
                        "status",
                        "DELIVERED"
                );
            }
        }
        batch.commit().addOnFailureListener(e ->
                Log.w(TAG, "Failed to acknowledge DELIVERED for chat=" + chatId, e));
    }

    @Nullable
    private MessageEntity mapSnapshotToEntity(@NonNull String fallbackChatId,
                                              @NonNull DocumentSnapshot doc,
                                              boolean isGroupChat,
                                              @NonNull String currentUserId) {
        String docId = doc.getId();
        String messageId = doc.getString("messageId");
        if (isEmpty(messageId)) {
            messageId = docId;
        }
        if (isEmpty(messageId)) {
            return null;
        }

        String clientTempId = doc.getString("clientTempId");
        if (isEmpty(clientTempId)) {
            clientTempId = messageId;
        }

        String chatId = doc.getString("chatId");
        if (isEmpty(chatId)) {
            chatId = fallbackChatId;
        }

        String senderId = doc.getString("senderId");
        String senderName = doc.getString("senderName");

        Boolean isRecalled = doc.getBoolean("isRecalled");
        String content = Boolean.TRUE.equals(isRecalled)
                ? "Tin nhắn này đã bị thu hồi"
                : doc.getString("content");
        if (content == null) {
            content = "";
        }

        long timestamp = extractTimestampMillis(doc);

        String status;
        if (doc.getMetadata().hasPendingWrites()) {
            // Tránh ghi đè PENDING thành SENT khi offline local cache chưa sync lên Firestore
            status = "PENDING";
        } else if (isGroupChat) {
            status = resolveGroupMessageStatus(doc, senderId, currentUserId);
        } else {
            status = doc.getString("status");
            if (isEmpty(status)) {
                status = "SENT";
            }
        }

        return new MessageEntity(
                messageId,
                clientTempId,
                chatId,
                senderId != null ? senderId : "",
                senderName != null ? senderName : "",
                content,
                timestamp,
                status,
                0L,
                0,
                0L
        );
    }

    @NonNull
    private String resolveGroupMessageStatus(@NonNull DocumentSnapshot doc,
                                             @Nullable String senderId,
                                             @NonNull String currentUserId) {
        List<String> seenBy = getStringListField(doc, "seenBy");
        List<String> deliveredTo = getStringListField(doc, "deliveredTo");

        // Nếu là tin của mình: chỉ cần ít nhất 1 thành viên khác đã xem/nhận -> SEEN/DELIVERED
        // Nếu là tin người khác: kiểm tra bản thân mình đã xem/nhận chưa
        if (Objects.equals(senderId, currentUserId)) {
            for (String uid : seenBy) {
                if (!Objects.equals(uid, currentUserId)) {
                    return "SEEN";
                }
            }
            for (String uid : deliveredTo) {
                if (!Objects.equals(uid, currentUserId)) {
                    return "DELIVERED";
                }
            }
        } else {
            if (!isEmpty(currentUserId) && seenBy.contains(currentUserId)) {
                return "SEEN";
            }
            if (!isEmpty(currentUserId) && deliveredTo.contains(currentUserId)) {
                return "DELIVERED";
            }
        }

        String rawStatus = doc.getString("status");
        return !isEmpty(rawStatus) ? rawStatus : "SENT";
    }

    @NonNull
    private List<String> getStringListField(@NonNull DocumentSnapshot doc, @NonNull String field) {
        Object raw = doc.get(field);
        List<String> result = new ArrayList<>();
        if (raw instanceof List<?>) {
            for (Object item : (List<?>) raw) {
                if (item instanceof String) {
                    result.add((String) item);
                }
            }
        }
        return result;
    }

    private long extractTimestampMillis(@NonNull DocumentSnapshot doc) {
        Timestamp ts = doc.getTimestamp("timestamp", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE);
        if (ts != null) {
            return ts.toDate().getTime();
        }
        Object raw = doc.get("timestamp");
        if (raw instanceof Number) {
            return ((Number) raw).longValue();
        }
        return System.currentTimeMillis();
    }

    private void ensureChatExistsSync(@NonNull String chatId) {
        if (chatDao.getChatByIdSync(chatId) == null) {
            ChatEntity placeholder = new ChatEntity(
                    chatId,
                    "DIRECT",
                    chatId,
                    null,
                    "",
                    "",
                    0L,
                    0,
                    false,
                    false,
                    false,
                    false,
                    false,
                    false,
                    System.currentTimeMillis()
            );
            chatDao.insert(placeholder);
        }
    }

    private void updateLocalChatPreviewSync(@NonNull String chatId,
                                            @Nullable String preview,
                                            @Nullable String senderName,
                                            long timestamp) {
        ChatEntity chat = chatDao.getChatByIdSync(chatId);
        if (chat != null && timestamp >= chat.getLastMessageTimestamp()) {
            chat.setLastMessagePreview(preview != null ? preview : "");
            chat.setLastMessageSenderName(senderName != null ? senderName : "");
            chat.setLastMessageTimestamp(timestamp);
            chat.setUpdatedAt(timestamp);
            chatDao.update(chat);
        }
    }

    // ── Background Chat Mutations (Tuần 1) ─────────────────────

    public void insertChat(ChatEntity chat) {
        executorService.execute(() -> chatDao.insert(chat));
    }

    public void updateChat(ChatEntity chat) {
        executorService.execute(() -> chatDao.update(chat));
    }

    public void deleteChat(ChatEntity chat) {
        executorService.execute(() -> chatDao.delete(chat));
    }

    public void togglePin(ChatEntity chat) {
        executorService.execute(() -> chatDao.updatePinStatus(chat.getChatId(), !chat.isPinned()));
    }

    public void toggleMute(ChatEntity chat) {
        executorService.execute(() -> chatDao.updateMuteStatus(chat.getChatId(), !chat.isMuted()));
    }

    public void toggleArchive(ChatEntity chat) {
        executorService.execute(() -> chatDao.updateArchiveStatus(chat.getChatId(), !chat.isArchived()));
    }

    public void toggleWorkTab(ChatEntity chat) {
        executorService.execute(() -> chatDao.updateWorkTabStatus(chat.getChatId(), !chat.isWorkTab()));
    }

    public void insertMessage(MessageEntity message) {
        executorService.execute(() -> messageDao.insert(message));
    }
}
