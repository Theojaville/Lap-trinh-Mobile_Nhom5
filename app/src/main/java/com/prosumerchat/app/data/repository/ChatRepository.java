package com.prosumerchat.app.data.repository;

import android.app.Application;
import android.content.Context;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.lifecycle.LiveData;
import androidx.paging.PagingSource;

import com.google.android.gms.tasks.Tasks;
import com.google.firebase.Timestamp;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.FieldValue;
import com.google.firebase.firestore.FieldPath;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.FirebaseFirestoreException;
import com.google.firebase.firestore.ListenerRegistration;
import com.google.firebase.firestore.Query;
import com.google.firebase.firestore.SetOptions;
import com.google.firebase.firestore.WriteBatch;
import com.prosumerchat.app.data.local.room.AppDatabase;
import com.prosumerchat.app.data.local.room.ChatDao;
import com.prosumerchat.app.data.local.room.ChatEntity;
import com.prosumerchat.app.data.local.room.FriendDao;
import com.prosumerchat.app.data.local.room.FriendEntity;
import com.prosumerchat.app.data.local.room.MessageDao;
import com.prosumerchat.app.data.local.room.MessageEntity;
import com.prosumerchat.app.data.local.room.OutboxDao;
import com.prosumerchat.app.data.local.room.OutboxEntity;
import com.prosumerchat.app.data.local.room.PinnedMessageDao;
import com.prosumerchat.app.data.remote.firebase.FriendDataSource;
import com.prosumerchat.app.data.remote.firebase.FriendshipMapper;
import com.prosumerchat.app.data.remote.firebase.PublicProfilePolicy;
import com.prosumerchat.app.security.TinkKeysetManager;
import com.prosumerchat.app.util.AppExecutors;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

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
    private static final int PAGE_SIZE = 100;
    private static final String COLLECTION_CHATS = "chats";
    private static final String SUBCOLLECTION_MESSAGES = "messages";

    private static volatile ChatRepository INSTANCE;

    @NonNull
    public static ChatRepository getInstance(@NonNull Context context) {
        if (INSTANCE == null) {
            synchronized (ChatRepository.class) {
                if (INSTANCE == null) {
                    INSTANCE = new ChatRepository(context.getApplicationContext());
                }
            }
        }
        return INSTANCE;
    }

    private final ChatDao chatDao;
    private final MessageDao messageDao;
    @Nullable
    private final OutboxDao outboxDao;
    @Nullable
    private final FriendDao friendDao;
    @Nullable
    private final PinnedMessageDao pinnedMessageDao;
    @Nullable
    private final com.prosumerchat.app.data.local.room.HiddenMessageDao hiddenMessageDao;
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
        this((Context) application);
    }

    public ChatRepository(@NonNull Context context) {
        Context appCtx = context.getApplicationContext();
        AppDatabase db = obtainDatabaseSafely(appCtx);
        this.appContext = appCtx;
        this.chatDao = db.chatDao();
        this.messageDao = db.messageDao();
        this.outboxDao = db.outboxDao();
        this.friendDao = db.friendDao();
        this.pinnedMessageDao = db.pinnedMessageDao();
        this.hiddenMessageDao = db.hiddenMessageDao();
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
        this.friendDao = null;
        this.pinnedMessageDao = null;
        this.hiddenMessageDao = null;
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

    // ── Tạo / mở phòng chat 1-1 thật (FR-02.02, FR-02.03) ──────

    /**
     * Kiểm tra quan hệ bạn bè (Room cache trước, fallback Firestore /friendships/{chatId}),
     * sau đó kiểm tra hoặc tạo mới /chats/{chatId} (type = DIRECT, chatId = minUid_maxUid)
     * và đồng bộ ChatEntity vào Room DB.
     */
    public void openOrCreateDirectChat(
            @NonNull String targetUid,
            @Nullable String targetDisplayName,
            @Nullable String targetAvatarUrl,
            @NonNull FriendDataSource.ResultCallback<ChatEntity> callback
    ) {
        String myUid = getCurrentUserId();
        String cleanTargetUid = targetUid.trim();
        if (isEmpty(myUid)) {
            callback.onError(new IllegalStateException(FriendDataSource.ERR_SIGN_IN_REQUIRED));
            return;
        }
        if (cleanTargetUid.isEmpty() || myUid.equals(cleanTargetUid)) {
            callback.onError(new IllegalArgumentException(FriendDataSource.ERR_SELF_REQUEST));
            return;
        }
        if (firestore == null) {
            callback.onError(new IllegalStateException(FriendDataSource.ERR_FIREBASE_UNCONFIGURED));
            return;
        }

        final String chatId = PublicProfilePolicy.buildDirectChatId(myUid, cleanTargetUid);
        final String resolvedPeerName = (targetDisplayName != null && !targetDisplayName.trim().isEmpty())
                ? targetDisplayName.trim()
                : cleanTargetUid;

        executorService.execute(() -> {
            FriendEntity cachedFriend = friendDao != null
                    ? friendDao.getFriendshipWithUserSync(myUid, cleanTargetUid)
                    : null;

            if (cachedFriend != null) {
                if (cachedFriend.isAnyBlocked()) {
                    callback.onError(new IllegalStateException(FriendDataSource.ERR_USER_BLOCKED));
                    return;
                }
                if (cachedFriend.isAccepted()) {
                    String peerName = !isEmpty(targetDisplayName)
                            ? resolvedPeerName
                            : cachedFriend.getFriendDisplayName();
                    String peerAvatar = !isEmpty(targetAvatarUrl)
                            ? targetAvatarUrl
                            : cachedFriend.getFriendAvatarUrl();
                    ensureRemoteAndLocalDirectChat(myUid, cleanTargetUid, chatId, peerName, peerAvatar, callback);
                    return;
                }
            }

            // Fallback kiểm tra trực tiếp trên Firestore /friendships/{chatId}
            firestore.collection(FriendshipMapper.COLLECTION_FRIENDSHIPS)
                    .document(chatId)
                    .get()
                    .addOnSuccessListener(executorService, doc -> {
                        if (doc == null || !doc.exists()) {
                            callback.onError(new IllegalStateException(FriendDataSource.ERR_NOT_FRIENDS));
                            return;
                        }
                        String status = doc.getString(FriendshipMapper.FIELD_STATUS);
                        if (FriendshipMapper.REMOTE_STATUS_BLOCKED.equals(status)) {
                            callback.onError(new IllegalStateException(FriendDataSource.ERR_USER_BLOCKED));
                            return;
                        }
                        boolean isFriendStatus = FriendshipMapper.isRemoteAcceptedStatus(status);
                        List<String> users = getStringListField(doc, FriendshipMapper.FIELD_USERS);
                        if (!isFriendStatus || !users.contains(myUid) || !users.contains(cleanTargetUid)) {
                            callback.onError(new IllegalStateException(FriendDataSource.ERR_NOT_FRIENDS));
                            return;
                        }
                        if (friendDao != null) {
                            long now = System.currentTimeMillis();
                            FriendEntity synced = FriendshipMapper.mapToFriendEntity(myUid, doc.getData(), now, now);
                            if (synced != null) {
                                friendDao.insertOrUpdate(synced);
                            }
                        }
                        ensureRemoteAndLocalDirectChat(
                                myUid, cleanTargetUid, chatId, resolvedPeerName, targetAvatarUrl, callback
                        );
                    })
                    .addOnFailureListener(callback::onError);
        });
    }

    private void ensureRemoteAndLocalDirectChat(
            @NonNull String myUid,
            @NonNull String targetUid,
            @NonNull String chatId,
            @NonNull String peerDisplayName,
            @Nullable String peerAvatarUrl,
            @NonNull FriendDataSource.ResultCallback<ChatEntity> callback
    ) {
        if (firestore == null) {
            callback.onError(new IllegalStateException(FriendDataSource.ERR_FIREBASE_UNCONFIGURED));
            return;
        }

        firestore.collection(COLLECTION_CHATS)
                .document(chatId)
                .get()
                .addOnSuccessListener(executorService, snapshot -> {
                    long now = System.currentTimeMillis();
                    if (snapshot != null && snapshot.exists()) {
                        ChatEntity entity = upsertDirectChatFromSnapshotSync(
                                snapshot, chatId, peerDisplayName, peerAvatarUrl, now
                        );
                        callback.onSuccess(entity);
                        return;
                    }
                    createDirectChatDocument(myUid, targetUid, chatId, peerDisplayName, peerAvatarUrl, true, callback);
                })
                .addOnFailureListener(executorService, error -> {
                    if (isPermissionDenied(error)) {
                        // Khi /chats/{chatId} chưa tồn tại và firestore.rules cũ chặn get(resource == null),
                        // chuyển thẳng sang thao tác create (/chats/{chatId}.set) vốn kiểm tra isValidDirectChatCreate.
                        createDirectChatDocument(
                                myUid, targetUid, chatId, peerDisplayName, peerAvatarUrl, true, callback
                        );
                        return;
                    }
                    callback.onError(error);
                });
    }

    private void createDirectChatDocument(
            @NonNull String myUid,
            @NonNull String targetUid,
            @NonNull String chatId,
            @NonNull String peerDisplayName,
            @Nullable String peerAvatarUrl,
            boolean allowRetryGetOnPermissionDenied,
            @NonNull FriendDataSource.ResultCallback<ChatEntity> callback
    ) {
        if (firestore == null) {
            callback.onError(new IllegalStateException(FriendDataSource.ERR_FIREBASE_UNCONFIGURED));
            return;
        }
        long now = System.currentTimeMillis();

        // Chưa tồn tại /chats/{chatId} -> tạo mới chuẩn schema SRS mục 4.1 / 4.3
        List<String> memberIds = myUid.compareTo(targetUid) <= 0
                ? Arrays.asList(myUid, targetUid)
                : Arrays.asList(targetUid, myUid);

        Map<String, Object> myProfile = new HashMap<>();
        myProfile.put("displayName", getCurrentUserDisplayName());
        FirebaseUser authUser = firebaseAuth != null ? firebaseAuth.getCurrentUser() : null;
        myProfile.put("avatarUrl",
                authUser != null && authUser.getPhotoUrl() != null
                        ? authUser.getPhotoUrl().toString()
                        : null);

        Map<String, Object> peerProfile = new HashMap<>();
        peerProfile.put("displayName", peerDisplayName);
        peerProfile.put("avatarUrl", peerAvatarUrl);

        Map<String, Object> memberProfiles = new HashMap<>();
        memberProfiles.put(myUid, myProfile);
        memberProfiles.put(targetUid, peerProfile);

        Map<String, Object> unreadCount = new HashMap<>();
        unreadCount.put(myUid, 0);
        unreadCount.put(targetUid, 0);

        Map<String, Object> doc = new HashMap<>();
        doc.put("chatId", chatId);
        doc.put("type", "DIRECT");
        doc.put("memberIds", memberIds);
        doc.put("memberProfiles", memberProfiles);
        doc.put("title", peerDisplayName);
        doc.put("avatarUrl", peerAvatarUrl);
        doc.put("lastMessage", null);
        doc.put("lastMessagePreview", "");
        doc.put("lastMessageSenderName", "");
        doc.put("lastMessageTimestamp", now);
        doc.put("unreadCount", unreadCount);
        doc.put("isSecureMode", false);
        doc.put("isAnnouncementOnly", false);
        doc.put("createdBy", myUid);
        doc.put("createdAt", now);
        doc.put("updatedAt", now);

        firestore.collection(COLLECTION_CHATS)
                .document(chatId)
                .set(doc)
                .addOnSuccessListener(executorService, unused -> {
                    ChatEntity entity = upsertDirectChatLocalSync(
                            chatId, peerDisplayName, peerAvatarUrl, "", "", now, false
                    );
                    callback.onSuccess(entity);
                })
                .addOnFailureListener(executorService, error -> {
                    if (allowRetryGetOnPermissionDenied && isPermissionDenied(error)) {
                        // Phòng trường hợp đối phương vừa tạo /chats/{chatId} cùng lúc khiến set() bị xem như update
                        firestore.collection(COLLECTION_CHATS)
                                .document(chatId)
                                .get()
                                .addOnSuccessListener(executorService, retrySnap -> {
                                    if (retrySnap != null && retrySnap.exists()) {
                                        ChatEntity entity = upsertDirectChatFromSnapshotSync(
                                                retrySnap, chatId, peerDisplayName, peerAvatarUrl, System.currentTimeMillis()
                                        );
                                        callback.onSuccess(entity);
                                    } else {
                                        callback.onError(error);
                                    }
                                })
                                .addOnFailureListener(retryErr -> callback.onError(error));
                        return;
                    }
                    callback.onError(error);
                });
    }

    private static boolean isPermissionDenied(@Nullable Exception error) {
        if (error instanceof FirebaseFirestoreException) {
            return ((FirebaseFirestoreException) error).getCode()
                    == FirebaseFirestoreException.Code.PERMISSION_DENIED;
        }
        return false;
    }

    @NonNull
    private ChatEntity upsertDirectChatFromSnapshotSync(
            @NonNull DocumentSnapshot snapshot,
            @NonNull String chatId,
            @NonNull String fallbackTitle,
            @Nullable String fallbackAvatarUrl,
            long fallbackNow
    ) {
        String preview = extractLastMessagePreview(snapshot);
        String senderName = extractLastMessageSenderName(snapshot);
        long lastTs = extractChatTimestamp(snapshot, "lastMessageTimestamp", fallbackNow);
        boolean isSecure = Boolean.TRUE.equals(snapshot.getBoolean("isSecureMode"));
        return upsertDirectChatLocalSync(
                chatId,
                fallbackTitle,
                fallbackAvatarUrl,
                preview,
                senderName,
                lastTs,
                isSecure
        );
    }

    @NonNull
    private ChatEntity upsertDirectChatLocalSync(
            @NonNull String chatId,
            @NonNull String title,
            @Nullable String avatarUrl,
            @NonNull String preview,
            @NonNull String senderName,
            long lastTs,
            boolean isSecure
    ) {
        ChatEntity existing = chatDao.getChatByIdSync(chatId);
        if (existing != null) {
            existing.setType("DIRECT");
            existing.setTitle(title);
            if (!isEmpty(avatarUrl)) {
                existing.setAvatarUrl(avatarUrl);
            }
            if (!preview.isEmpty() && lastTs >= existing.getLastMessageTimestamp()) {
                existing.setLastMessagePreview(preview);
                existing.setLastMessageSenderName(senderName);
                existing.setLastMessageTimestamp(lastTs);
            }
            existing.setSecureMode(isSecure);
            existing.setUpdatedAt(Math.max(existing.getUpdatedAt(), lastTs));
            chatDao.update(existing);
            return existing;
        }
        ChatEntity created = new ChatEntity(
                chatId,
                "DIRECT",
                title,
                avatarUrl,
                preview,
                senderName,
                lastTs,
                0,
                false,
                false,
                false,
                false,
                isSecure,
                false,
                lastTs
        );
        chatDao.insert(created);
        return created;
    }

    /**
     * Lắng nghe realtime toàn bộ hội thoại mà người dùng hiện tại tham gia (/chats where memberIds array-contains myUid)
     * và đồng bộ vào Room DB (bảo toàn các cờ cục bộ isPinned / isMuted / isArchived / isWorkTab).
     */
    @Nullable
    public ListenerRegistration startUserChatsSync() {
        String myUid = getCurrentUserId();
        if (firestore == null || isEmpty(myUid)) {
            return null;
        }
        ListenerRegistration chatsReg = firestore.collection(COLLECTION_CHATS)
                .whereArrayContains("memberIds", myUid)
                .addSnapshotListener((snapshots, error) -> {
                    if (error != null) {
                        Log.w(TAG, "startUserChatsSync listener error", error);
                        return;
                    }
                    if (snapshots == null) {
                        return;
                    }
                    List<DocumentSnapshot> docs = snapshots.getDocuments();
                    executorService.execute(() -> syncRemoteChatsToRoomSync(myUid, docs));
                });

        ListenerRegistration prefsReg = firestore.collection("users")
                .document(myUid)
                .collection("chat_prefs")
                .addSnapshotListener((snapshots, error) -> {
                    if (error != null || snapshots == null) {
                        return;
                    }
                    List<DocumentSnapshot> docs = snapshots.getDocuments();
                    executorService.execute(() -> syncChatPrefsToRoomSync(docs));
                });

        return () -> {
            chatsReg.remove();
            prefsReg.remove();
        };
    }

    @SuppressWarnings("unchecked")
    private void syncChatPrefsToRoomSync(@NonNull List<DocumentSnapshot> docs) {
        if (hiddenMessageDao == null) {
            return;
        }
        long now = System.currentTimeMillis();
        for (DocumentSnapshot doc : docs) {
            String chatId = doc.getId();
            Object rawHidden = doc.get("hiddenMessageIds");
            List<com.prosumerchat.app.data.local.room.HiddenMessageEntity> items = new ArrayList<>();
            if (rawHidden instanceof List<?>) {
                for (Object idObj : (List<?>) rawHidden) {
                    if (idObj instanceof String && !((String) idObj).trim().isEmpty()) {
                        items.add(new com.prosumerchat.app.data.local.room.HiddenMessageEntity(
                                ((String) idObj).trim(), chatId, now));
                    }
                }
            }
            java.util.Set<String> before = new java.util.HashSet<>(hiddenMessageDao.getHiddenIdsForChatSync(chatId));
            java.util.Set<String> after = new java.util.HashSet<>();
            for (com.prosumerchat.app.data.local.room.HiddenMessageEntity item : items) {
                after.add(item.getMessageId());
            }
            if (before.equals(after)) {
                continue; // đổi tắt thông báo/nhãn… không động tới tin ẩn: giữ nguyên xem trước từ Firestore
            }
            hiddenMessageDao.replaceHiddenForChat(chatId, items);
            refreshVisibleChatPreviewSync(chatId);
        }
    }

    private void refreshVisibleChatPreviewSync(@NonNull String chatId) {
        ChatEntity chat = chatDao.getChatByIdSync(chatId);
        if (chat == null) {
            return;
        }
        MessageEntity latestVisible = messageDao.getLatestVisibleMessageSync(chatId);
        if (latestVisible != null) {
            String preview = latestVisible.isRecalled()
                    ? getRecalledPlaceholder()
                    : "TASK".equals(latestVisible.getType())
                    ? (latestVisible.getContent() != null && !latestVisible.getContent().isEmpty()
                    ? "[Việc] " + latestVisible.getContent() : "[Việc]")
                    : (latestVisible.getContent() != null ? latestVisible.getContent() : "");
            chat.setLastMessagePreview(preview);
            chat.setLastMessageSenderName(latestVisible.getSenderName() != null ? latestVisible.getSenderName() : "");
            chat.setLastMessageTimestamp(latestVisible.getTimestamp());
        } else {
            chat.setLastMessagePreview("");
            chat.setLastMessageSenderName("");
        }
        chatDao.update(chat);
    }

    @SuppressWarnings("unchecked")
    private void syncRemoteChatsToRoomSync(@NonNull String myUid, @NonNull List<DocumentSnapshot> docs) {
        for (DocumentSnapshot doc : docs) {
            String chatId = doc.getId();
            String type = doc.getString("type");
            if (isEmpty(type)) {
                type = "DIRECT";
            }
            ChatEntity existing = chatDao.getChatByIdSync(chatId);

            String title = doc.getString("title");
            String avatarUrl = doc.getString("avatarUrl");

            if ("DIRECT".equals(type)) {
                String peerUid = PublicProfilePolicy.extractDirectChatPeerUid(chatId, myUid);
                String memberProfileName = null;
                String memberProfileAvatar = null;
                Object rawProfiles = doc.get("memberProfiles");
                if (rawProfiles instanceof Map<?, ?> && !isEmpty(peerUid)) {
                    Object peerObj = ((Map<?, ?>) rawProfiles).get(peerUid);
                    if (peerObj instanceof Map<?, ?>) {
                        Map<String, Object> peerMap = (Map<String, Object>) peerObj;
                        Object nameObj = peerMap.get("displayName");
                        if (nameObj instanceof String && !((String) nameObj).trim().isEmpty()) {
                            memberProfileName = ((String) nameObj).trim();
                        }
                        Object avatarObj = peerMap.get("avatarUrl");
                        if (avatarObj instanceof String && !((String) avatarObj).trim().isEmpty()) {
                            memberProfileAvatar = ((String) avatarObj).trim();
                        }
                    }
                }
                FriendEntity friend = (!isEmpty(peerUid) && friendDao != null)
                        ? friendDao.getFriendshipWithUserSync(myUid, peerUid)
                        : null;
                com.prosumerchat.app.data.remote.firebase.PublicProfileDataSource.UserSnapshotInfo userInfo =
                        (appContext != null && !isEmpty(peerUid))
                                ? PublicProfileRepository.getInstance(appContext).getCachedUserInfo(peerUid)
                                : null;
                String localNickname = (appContext != null && !isEmpty(peerUid))
                        ? PublicProfileRepository.getInstance(appContext).getLocalNickname(peerUid)
                        : null;

                PublicProfilePolicy.ResolvedDirectIdentity resolved = PublicProfilePolicy.resolveDirectPeerIdentity(
                        localNickname,
                        userInfo != null ? userInfo.displayName : null,
                        userInfo != null ? userInfo.avatarUrl : null,
                        userInfo != null ? userInfo.avatarVisibility : null,
                        friend != null ? friend.getFriendDisplayName() : null,
                        friend != null ? friend.getFriendAvatarUrl() : null,
                        memberProfileName,
                        memberProfileAvatar,
                        friend != null && friend.isAccepted(),
                        chatId
                );
                title = resolved.title;
                avatarUrl = resolved.avatarUrl;
            } else {
                if (isEmpty(title)) {
                    title = existing != null && !isEmpty(existing.getTitle()) ? existing.getTitle() : chatId;
                }
                if ("SAVED".equals(type) && appContext != null) {
                    title = com.prosumerchat.app.util.ChatPreviewLocalizer.savedChatTitle(type, title,
                            com.prosumerchat.app.util.AppLocale.getString(appContext, com.prosumerchat.app.R.string.label_saved_messages));
                }
                if (isEmpty(avatarUrl) && existing != null) {
                    avatarUrl = existing.getAvatarUrl();
                }
            }

            long now = System.currentTimeMillis();
            long updatedAt = extractChatTimestamp(doc, "updatedAt", now);
            long lastTs = extractChatTimestamp(doc, "lastMessageTimestamp", updatedAt);
            String preview = extractLastMessagePreview(doc);
            String senderName = extractLastMessageSenderName(doc);
            if (preview.isEmpty() && existing != null && existing.getLastMessagePreview() != null) {
                preview = existing.getLastMessagePreview();
                senderName = existing.getLastMessageSenderName() != null ? existing.getLastMessageSenderName() : "";
                lastTs = Math.max(lastTs, existing.getLastMessageTimestamp());
            }
            if (hiddenMessageDao != null) {
                Object rawLast = doc.get("lastMessage");
                String lastMsgId = null;
                if (rawLast instanceof Map<?, ?>) {
                    Object idObj = ((Map<?, ?>) rawLast).get("messageId");
                    if (idObj instanceof String) {
                        lastMsgId = (String) idObj;
                    }
                }
                if (!isEmpty(lastMsgId) && hiddenMessageDao.isMessageHiddenSync(lastMsgId) > 0) {
                    MessageEntity latestVisible = messageDao.getLatestVisibleMessageSync(chatId);
                    if (latestVisible != null) {
                        preview = latestVisible.isRecalled()
                                ? getRecalledPlaceholder()
                                : (latestVisible.getContent() != null ? latestVisible.getContent() : "");
                        senderName = latestVisible.getSenderName() != null ? latestVisible.getSenderName() : "";
                        lastTs = latestVisible.getTimestamp();
                    } else {
                        preview = "";
                        senderName = "";
                    }
                }
            }

            int unread = existing != null ? existing.getUnreadCount() : 0;
            Object rawUnread = doc.get("unreadCount");
            if (rawUnread instanceof Map<?, ?>) {
                Object myUnread = ((Map<?, ?>) rawUnread).get(myUid);
                if (myUnread instanceof Number) {
                    unread = ((Number) myUnread).intValue();
                }
            }

            boolean isGroup = "GROUP".equals(type);
            boolean isSecureMode = isGroup
                    ? Boolean.TRUE.equals(doc.getBoolean("isSecureMode"))
                    : (Boolean.TRUE.equals(doc.getBoolean("isSecureMode"))
                    || (existing != null && existing.isSecureMode()));
            boolean isNoForward = isGroup && Boolean.TRUE.equals(doc.getBoolean("isNoForward"));
            boolean isAnnouncementOnly = isGroup
                    && Boolean.TRUE.equals(doc.getBoolean("isAnnouncementOnly"));
            if (isGroup) {
                com.prosumerchat.app.security.SecureModeStore.getInstance(appContext)
                        .syncFlagFromRemote(chatId, isSecureMode);
            }

            boolean preservedMuted = existing != null && existing.isEffectivelyMuted(now);
            long preservedMutedUntil = preservedMuted && existing != null ? existing.getMutedUntil() : 0L;
            ChatEntity merged = new ChatEntity(
                    chatId,
                    type,
                    title,
                    avatarUrl,
                    preview,
                    senderName,
                    lastTs,
                    unread,
                    existing != null ? existing.isPinned() : Boolean.TRUE.equals(doc.getBoolean("isPinned")),
                    preservedMuted,
                    existing != null && existing.isArchived(),
                    existing != null && existing.isWorkTab(),
                    isSecureMode,
                    isAnnouncementOnly,
                    updatedAt
            );
            merged.setNoForward(isNoForward);
            merged.setAdminOnlyTasks(isGroup && Boolean.TRUE.equals(doc.getBoolean("adminOnlyTasks")));
            merged.setMutedUntil(preservedMutedUntil);
            chatDao.upsertPreservingMessages(merged);
        }
    }

    @NonNull
    private String extractLastMessagePreview(@NonNull DocumentSnapshot doc) {
        Object rawLast = doc.get("lastMessage");
        if (rawLast instanceof Map<?, ?>) {
            Object content = ((Map<?, ?>) rawLast).get("content");
            if (content instanceof String && !((String) content).isEmpty()) {
                return (String) content;
            }
        }
        String preview = doc.getString("lastMessagePreview");
        return preview != null ? preview : "";
    }

    @NonNull
    private String extractLastMessageSenderName(@NonNull DocumentSnapshot doc) {
        Object rawLast = doc.get("lastMessage");
        if (rawLast instanceof Map<?, ?>) {
            Object sender = ((Map<?, ?>) rawLast).get("senderName");
            if (sender instanceof String && !((String) sender).isEmpty()) {
                return (String) sender;
            }
        }
        String senderName = doc.getString("lastMessageSenderName");
        return senderName != null ? senderName : "";
    }

    private long extractChatTimestamp(@NonNull DocumentSnapshot doc, @NonNull String field, long fallback) {
        Object rawLast = doc.get("lastMessage");
        if ("lastMessageTimestamp".equals(field) && rawLast instanceof Map<?, ?>) {
            Object tsObj = ((Map<?, ?>) rawLast).get("timestamp");
            if (tsObj instanceof Timestamp) {
                return ((Timestamp) tsObj).toDate().getTime();
            }
            if (tsObj instanceof Number) {
                return ((Number) tsObj).longValue();
            }
        }
        Object raw = doc.get(field);
        if (raw instanceof Timestamp) {
            return ((Timestamp) raw).toDate().getTime();
        }
        if (raw instanceof Number) {
            return ((Number) raw).longValue();
        }
        return fallback;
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
        String content = com.prosumerchat.app.domain.InputSanitizer.sanitizeChatMessage(rawContent);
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

    /**
     * Ghi tin nhắn lịch sử cuộc gọi (type = "CALL", id cố định "call_" + callId) qua Outbox.
     * Chỉ phía người gọi gọi hàm này (thoả mãn rule senderId == auth.uid).
     */
    public void enqueueCallHistoryMessage(@NonNull String chatId,
                                          @NonNull String callId,
                                          @NonNull String callerId,
                                          @NonNull String callerName,
                                          @NonNull String callType,
                                          @NonNull String outcomeStatus,
                                          long durationSec) {
        if (isEmpty(chatId) || isEmpty(callId) || isEmpty(callerId)) {
            return;
        }
        final String messageId = "call_" + callId;
        final String encodedContent = com.prosumerchat.app.call.model.CallMessageCodec.encode(
                callType, outcomeStatus, durationSec);
        final long localTimestamp = System.currentTimeMillis();

        MessageEntity message = new MessageEntity(
                messageId,
                messageId,
                chatId,
                callerId,
                callerName,
                encodedContent,
                localTimestamp,
                "PENDING",
                0L,
                0,
                0L
        );
        message.setType("CALL");

        OutboxEntity outbox = new OutboxEntity(
                messageId,
                chatId,
                0L,
                "SEND_TEXT",
                encodedContent,
                "PENDING",
                0,
                0L,
                0L
        );

        getPerChatSendExecutor(chatId).execute(() -> {
            if (outboxDao != null) {
                messageDao.enqueueOutgoingMessageAtomic(chatDao, outboxDao, message, outbox);
                if (appContext != null) {
                    OutboxScheduler.enqueueOneTimeSync(appContext);
                } else if (onOutboxEnqueued != null) {
                    onOutboxEnqueued.run();
                }
            } else {
                ensureChatExistsSync(chatId);
                messageDao.insert(message);
                updateLocalChatPreviewSync(chatId, encodedContent, callerName, localTimestamp);
            }
        });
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
        String content = com.prosumerchat.app.domain.InputSanitizer.sanitizeChatMessage(rawContent);
        if (isEmpty(chatId) || isEmpty(content) || isEmpty(replyToMessageId)) {
            return;
        }
        final String clientTempId = UUID.randomUUID().toString();
        final String senderId = getCurrentUserId();
        final String senderName = getCurrentUserDisplayName();
        final long localTimestamp = System.currentTimeMillis();
        final boolean isVietnamese = appContext == null
                || com.prosumerchat.app.util.AppLocale.isVietnamese(appContext);

        getPerChatSendExecutor(chatId).execute(() -> {
            MessageEntity original = messageDao.getMessageByIdSync(replyToMessageId);
            String quoteSender = original != null && !isEmpty(original.getSenderName())
                    ? original.getSenderName()
                    : "";
            String quotePreview = original != null
                    ? com.prosumerchat.app.ui.chatdetail.MessageActionPolicy.buildReplyPreview(
                            original.getType(),
                            original.getContent(),
                            original.getFileName(),
                            isVietnamese)
                    : "";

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
            message.setReplyToMessageId(replyToMessageId);
            message.setReplyToSenderName(quoteSender);
            message.setReplyToPreview(quotePreview);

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

            if (outboxDao != null) {
                messageDao.enqueueOutgoingMessageAtomic(chatDao, outboxDao, message, outbox);
                if (appContext != null) {
                    OutboxScheduler.enqueueOneTimeSync(appContext);
                } else if (onOutboxEnqueued != null) {
                    onOutboxEnqueued.run();
                }
            } else {
                ensureChatExistsSync(chatId);
                messageDao.insert(message);
                updateLocalChatPreviewSync(chatId, content, senderName, localTimestamp);
            }
        });
    }

    @Override
    public void toggleReaction(@NonNull String chatId,
                               @NonNull String messageId,
                               @NonNull String emoji) {
        toggleReaction(chatId, messageId, emoji, null);
    }

    /** Kết quả thao tác trên một tin nhắn (thả cảm xúc, sửa tin); gọi trên Main Thread. */
    public interface MessageActionCallback {
        void onSuccess();

        void onError(@NonNull Exception error);
    }

    /**
     * FR-03.04: Thả / đổi / gỡ cảm xúc. Mỗi người 1 cảm xúc trên 1 tin, chạm lại đúng cảm xúc đó thì gỡ.
     * Ghi Room trước cho mượt, ghi Firestore {@code reactions.{uid}}; server từ chối thì trả lại như cũ.
     * Mất mạng: Firestore giữ lệnh ghi trong hàng đợi và gửi khi có mạng.
     */
    public void toggleReaction(@NonNull String chatId,
                               @NonNull String messageId,
                               @NonNull String emoji,
                               @Nullable MessageActionCallback callback) {
        final String myUid = getCurrentUserId();
        if (isEmpty(chatId) || isEmpty(messageId) || isEmpty(myUid)
                || !com.prosumerchat.app.ui.chatdetail.MessageReactionPolicy.isAllowedEmoji(emoji)) {
            postActionError(callback, new IllegalArgumentException("Invalid reaction"));
            return;
        }
        executorService.execute(() -> {
            MessageEntity msg = messageDao.getMessageByIdSync(messageId);
            if (msg == null || msg.isRecalled() || firestore == null) {
                postActionError(callback, new IllegalStateException("Message not available"));
                return;
            }
            final String previousJson = msg.getReactionsJson();
            Map<String, String> current =
                    com.prosumerchat.app.ui.chatdetail.MessageReactionPolicy.decode(previousJson);
            String next = com.prosumerchat.app.ui.chatdetail.MessageReactionPolicy.nextReaction(
                    current.get(myUid), emoji);
            messageDao.updateReactions(messageId,
                    com.prosumerchat.app.ui.chatdetail.MessageReactionPolicy.encode(
                            com.prosumerchat.app.ui.chatdetail.MessageReactionPolicy.apply(current, myUid, next)));

            firestore.collection(COLLECTION_CHATS).document(chatId)
                    .collection(SUBCOLLECTION_MESSAGES).document(messageId)
                    .update(FieldPath.of("reactions", myUid), next != null ? next : FieldValue.delete())
                    .addOnSuccessListener(unused -> {
                        if (callback != null) {
                            callback.onSuccess();
                        }
                    })
                    .addOnFailureListener(e -> {
                        Log.w(TAG, "toggleReaction rejected", e);
                        executorService.execute(() -> messageDao.updateReactions(messageId, previousJson));
                        if (callback != null) {
                            callback.onError(e);
                        }
                    });
        });
    }

    /**
     * FR-03.04: Sửa tin văn bản của chính mình trong 24 giờ. Ghi Room trước, server từ chối thì trả lại.
     */
    public void editTextMessage(@NonNull String chatId,
                                @NonNull String messageId,
                                @NonNull String newContent,
                                @Nullable MessageActionCallback callback) {
        final String myUid = getCurrentUserId();
        if (isEmpty(chatId) || isEmpty(messageId) || isEmpty(myUid)) {
            postActionError(callback, new IllegalArgumentException("Invalid message"));
            return;
        }
        final String content = newContent.trim();
        executorService.execute(() -> {
            MessageEntity msg = messageDao.getMessageByIdSync(messageId);
            if (msg == null || firestore == null
                    || !com.prosumerchat.app.ui.chatdetail.MessageActionPolicy.canEdit(
                    msg.getSenderId(), myUid, msg.getType(), msg.getStatus(), msg.isRecalled(),
                    msg.getTimestamp(), System.currentTimeMillis())
                    || com.prosumerchat.app.ui.chatdetail.MessageActionPolicy.validateEdit(msg.getContent(), content)
                    != com.prosumerchat.app.ui.chatdetail.MessageActionPolicy.EditValidation.OK) {
                postActionError(callback, new IllegalStateException("Message cannot be edited"));
                return;
            }
            final String oldContent = msg.getContent();
            final boolean wasEdited = msg.isEdited();
            final long msgTimestamp = msg.getTimestamp();
            messageDao.updateEditedContent(messageId, content, true);
            chatDao.updateLastMessagePreviewIfLatest(chatId, msgTimestamp, content);

            Map<String, Object> updates = new HashMap<>();
            updates.put("content", content);
            updates.put("isEdited", true);
            updates.put("editedAt", FieldValue.serverTimestamp());
            com.google.firebase.firestore.DocumentReference chatRef =
                    firestore.collection(COLLECTION_CHATS).document(chatId);
            chatRef.collection(SUBCOLLECTION_MESSAGES).document(messageId)
                    .update(updates)
                    .addOnSuccessListener(unused -> {
                        executorService.execute(() -> updateRemoteLastMessageIfLatest(chatRef, messageId, content));
                        if (callback != null) {
                            callback.onSuccess();
                        }
                    })
                    .addOnFailureListener(e -> {
                        Log.w(TAG, "editTextMessage rejected", e);
                        executorService.execute(() -> {
                            messageDao.updateEditedContent(messageId, oldContent, wasEdited);
                            chatDao.updateLastMessagePreviewIfLatest(chatId, msgTimestamp, oldContent);
                        });
                        if (callback != null) {
                            callback.onError(e);
                        }
                    });
        });
    }

    private void updateRemoteLastMessageIfLatest(
            @NonNull com.google.firebase.firestore.DocumentReference chatRef,
            @NonNull String messageId,
            @NonNull String preview) {
        try {
            DocumentSnapshot chatSnap = Tasks.await(chatRef.get(), 5L, TimeUnit.SECONDS);
            Object lastMsgObj = chatSnap.get("lastMessage");
            if (lastMsgObj instanceof Map<?, ?>
                    && messageId.equals(((Map<?, ?>) lastMsgObj).get("messageId"))) {
                Map<String, Object> chatUpdates = new HashMap<>();
                chatUpdates.put("lastMessage.content", preview);
                chatUpdates.put("lastMessage.contentPreview", preview);
                Tasks.await(chatRef.update(chatUpdates), 5L, TimeUnit.SECONDS);
            }
        } catch (Exception e) {
            Log.w(TAG, "update lastMessage after edit skipped", e);
        }
    }

    private static void postActionError(@Nullable MessageActionCallback callback, @NonNull Exception error) {
        if (callback != null) {
            AppExecutors.getInstance().mainThread().execute(() -> callback.onError(error));
        }
    }

    @Override
    public void forwardMessages(@NonNull List<String> messageIds, @NonNull String targetChatId) {
        if (messageIds == null || messageIds.isEmpty() || isEmpty(targetChatId)) {
            return;
        }
        final String senderId = getCurrentUserId();
        final String senderName = getCurrentUserDisplayName();
        final List<String> idsCopy = new ArrayList<>(messageIds);

        getPerChatSendExecutor(targetChatId).execute(() -> {
            boolean anyEnqueued = false;
            for (String sourceId : idsCopy) {
                if (isEmpty(sourceId)) {
                    continue;
                }
                MessageEntity src = messageDao.getMessageByIdSync(sourceId);
                if (src == null || src.isRecalled()) {
                    continue;
                }
                String type = !isEmpty(src.getType()) ? src.getType() : "TEXT";
                String content = src.getContent() != null ? src.getContent() : "";
                if ("TEXT".equals(type)) {
                    if (content.trim().isEmpty()
                            || content.length() > com.prosumerchat.app.domain.InputSanitizer.MAX_MESSAGE_LENGTH) {
                        continue;
                    }
                }

                String clientTempId = UUID.randomUUID().toString();
                long now = System.currentTimeMillis();

                MessageEntity forwarded = new MessageEntity(
                        clientTempId,
                        clientTempId,
                        targetChatId,
                        senderId,
                        senderName,
                        content,
                        now,
                        "PENDING",
                        0L,
                        0,
                        0L
                );
                forwarded.setType(type);
                forwarded.setForwarded(true);
                if (!"TEXT".equals(type)) {
                    forwarded.setMediaId(src.getMediaId());
                    forwarded.setMediaUrl(src.getMediaUrl());
                    forwarded.setThumbnailBase64(src.getThumbnailBase64());
                    forwarded.setFileName(src.getFileName());
                    forwarded.setFileSize(src.getFileSize());
                    forwarded.setMimeType(src.getMimeType());
                    forwarded.setVoiceDurationMs(src.getVoiceDurationMs());
                    forwarded.setWaveformData(src.getWaveformData());
                }

                OutboxEntity outbox = new OutboxEntity(
                        clientTempId,
                        targetChatId,
                        0L,
                        "SEND_TEXT",
                        content,
                        "PENDING",
                        0,
                        0L,
                        0L
                );
                outbox.setMediaId(src.getMediaId());
                outbox.setMediaUrl(src.getMediaUrl());
                outbox.setMimeType(src.getMimeType());

                if (outboxDao != null) {
                    messageDao.enqueueOutgoingMessageAtomic(chatDao, outboxDao, forwarded, outbox);
                } else {
                    ensureChatExistsSync(targetChatId);
                    messageDao.insert(forwarded);
                    updateLocalChatPreviewSync(targetChatId, content, senderName, now);
                }
                anyEnqueued = true;
            }
            if (anyEnqueued) {
                if (appContext != null) {
                    OutboxScheduler.enqueueOneTimeSync(appContext);
                } else if (onOutboxEnqueued != null) {
                    onOutboxEnqueued.run();
                }
            }
        });
    }

    /**
     * Lấy danh sách hội thoại đích hợp lệ để chuyển tiếp (lọc trên SQL + FriendDao).
     */
    @NonNull
    public List<ChatEntity> getForwardableChatsSync(@NonNull String excludeChatId) {
        String myUid = getCurrentUserId();
        if (isEmpty(myUid)) {
            return Collections.emptyList();
        }
        List<ChatEntity> candidates = chatDao.getForwardableChatsSync(myUid, excludeChatId);
        if (candidates == null || candidates.isEmpty()) {
            return Collections.emptyList();
        }
        List<ChatEntity> eligible = new ArrayList<>(candidates.size());
        for (ChatEntity chat : candidates) {
            String peerStatus = null;
            if ("DIRECT".equals(chat.getType()) && friendDao != null) {
                String peerUid = PublicProfilePolicy.extractDirectChatPeerUid(chat.getChatId(), myUid);
                if (!isEmpty(peerUid)) {
                    FriendEntity f = friendDao.getFriendshipWithUserSync(myUid, peerUid);
                    peerStatus = f != null ? f.getStatus() : null;
                }
            }
            if (com.prosumerchat.app.ui.chatdetail.MessageActionPolicy.isEligibleForwardTarget(
                    chat.getChatId(),
                    excludeChatId,
                    chat.getType(),
                    chat.isArchived(),
                    false,
                    null,
                    peerStatus)) {
                eligible.add(chat);
            }
        }
        return eligible;
    }

    @Override
    public void editTextMessage(@NonNull String chatId,
                                @NonNull String messageId,
                                @NonNull String newContent) {
        editTextMessage(chatId, messageId, newContent, null);
    }

    public interface RecallCallback {
        void onSynced();
        default void onNoNetwork() {
            onPendingOffline();
        }
        void onPendingOffline();
        void onError(@NonNull Exception error);
    }

    @Override
    public void recallMessage(@NonNull String chatId, @NonNull String messageId) {
        recallMessage(chatId, messageId, null);
    }

    /**
     * Đợt 7: Gỡ tin nhắn ở phía tôi (lưu Room hidden_messages + Firestore /users/{uid}/chat_prefs/{chatId}).
     */
    public void hideMessageForMe(@NonNull String chatId, @NonNull String messageId) {
        if (isEmpty(chatId) || isEmpty(messageId)) {
            return;
        }
        executorService.execute(() -> {
            if (hiddenMessageDao != null) {
                hiddenMessageDao.hideMessage(new com.prosumerchat.app.data.local.room.HiddenMessageEntity(
                        messageId, chatId, System.currentTimeMillis()));
            }
            refreshVisibleChatPreviewSync(chatId);
            String myUid = getCurrentUserId();
            if (firestore != null && !isEmpty(myUid)) {
                Map<String, Object> data = new HashMap<>();
                data.put("hiddenMessageIds", FieldValue.arrayUnion(messageId));
                data.put("updatedAt", FieldValue.serverTimestamp());
                firestore.collection("users")
                        .document(myUid)
                        .collection("chat_prefs")
                        .document(chatId)
                        .set(data, SetOptions.merge());
            }
        });
    }

    public void unhideMessageForMe(@NonNull String chatId, @NonNull String messageId) {
        if (isEmpty(chatId) || isEmpty(messageId)) {
            return;
        }
        executorService.execute(() -> {
            if (hiddenMessageDao != null) {
                hiddenMessageDao.unhideMessage(messageId);
            }
            refreshVisibleChatPreviewSync(chatId);
            String myUid = getCurrentUserId();
            if (firestore != null && !isEmpty(myUid)) {
                Map<String, Object> data = new HashMap<>();
                data.put("hiddenMessageIds", FieldValue.arrayRemove(messageId));
                data.put("updatedAt", FieldValue.serverTimestamp());
                firestore.collection("users")
                        .document(myUid)
                        .collection("chat_prefs")
                        .document(chatId)
                        .set(data, SetOptions.merge());
            }
        });
    }

    public void recallMessage(@NonNull String chatId,
                              @NonNull String messageId,
                              @Nullable RecallCallback callback) {
        if (isEmpty(chatId) || isEmpty(messageId)) {
            if (callback != null) {
                AppExecutors.getInstance().mainThread().execute(() ->
                        callback.onError(new IllegalArgumentException("Invalid chatId or messageId")));
            }
            return;
        }
        executorService.execute(() -> {
            MessageEntity msg = messageDao.getMessageByIdSync(messageId);
            if (msg == null || msg.isRecalled()) {
                if (callback != null) {
                    AppExecutors.getInstance().mainThread().execute(callback::onSynced);
                }
                return;
            }
            String mediaId = msg.getMediaId();
            String localPath = msg.getLocalCachePath();
            long msgTimestamp = msg.getTimestamp();
            String recalledText = getRecalledPlaceholder();

            if (firestore == null) {
                if (callback != null) {
                    AppExecutors.getInstance().mainThread().execute(callback::onNoNetwork);
                }
                return;
            }

            try {
                com.google.firebase.firestore.DocumentReference chatRef = firestore.collection(COLLECTION_CHATS)
                        .document(chatId);
                com.google.firebase.firestore.DocumentReference msgRef = chatRef.collection(SUBCOLLECTION_MESSAGES)
                        .document(messageId);

                Map<String, Object> updates = new HashMap<>();
                updates.put("content", "");
                updates.put("isRecalled", true);
                updates.put("recalledAt", FieldValue.serverTimestamp());

                // Transaction chỉ báo thay đổi cho listener sau khi server xác nhận -> tránh lệch trạng thái 2 máy
                Tasks.await(firestore.runTransaction(transaction -> {
                    DocumentSnapshot snap = transaction.get(msgRef);
                    if (!snap.exists()) {
                        throw new IllegalStateException("Message not found");
                    }
                    transaction.update(msgRef, updates);
                    return null;
                }), 10L, TimeUnit.SECONDS);

                // Chỉ cập nhật Room và xoá file cục bộ SAU KHI server đã đồng ý
                messageDao.markRecalled(messageId);
                messageDao.updateReplyPreviewForRecalledMessage(chatId, messageId, recalledText);
                if (pinnedMessageDao != null) {
                    pinnedMessageDao.updatePreviewForRecalledMessage(chatId, messageId, recalledText);
                }
                chatDao.updateLastMessagePreviewIfLatest(chatId, msgTimestamp, recalledText);

                if (!isEmpty(localPath)) {
                    try {
                        java.io.File file = new java.io.File(localPath);
                        if (file.exists() && (isEmpty(mediaId) || messageDao.countActiveReferencesByMediaId(mediaId) == 0)) {
                            //noinspection ResultOfMethodCallIgnored
                            file.delete();
                        }
                    } catch (Exception ignored) {
                    }
                }

                try {
                    DocumentSnapshot chatSnap = Tasks.await(chatRef.get(), 5L, TimeUnit.SECONDS);
                    Object lastMsgObj = chatSnap.get("lastMessage");
                    if (lastMsgObj instanceof Map<?, ?>) {
                        Object lastId = ((Map<?, ?>) lastMsgObj).get("messageId");
                        if (messageId.equals(lastId)) {
                            Map<String, Object> chatUpdates = new HashMap<>();
                            chatUpdates.put("lastMessage.content", recalledText);
                            chatUpdates.put("lastMessage.contentPreview", recalledText);
                            Tasks.await(chatRef.update(chatUpdates), 5L, TimeUnit.SECONDS);
                        }
                    }
                } catch (Exception ignored) {
                }

                if (!isEmpty(mediaId)) {
                    try {
                        new com.prosumerchat.app.data.remote.MediaDeduplicationRepository(firestore)
                                .decrementRefCountBlocking(mediaId);
                    } catch (Exception ignored) {
                    }
                }

                if (callback != null) {
                    AppExecutors.getInstance().mainThread().execute(callback::onSynced);
                }
            } catch (Exception e) {
                com.prosumerchat.app.ui.chatdetail.RecallResultPolicy.Outcome outcome =
                        com.prosumerchat.app.ui.chatdetail.RecallResultPolicy.classify(e);
                if (callback != null) {
                    AppExecutors.getInstance().mainThread().execute(() -> {
                        if (outcome == com.prosumerchat.app.ui.chatdetail.RecallResultPolicy.Outcome.NO_NETWORK) {
                            callback.onNoNetwork();
                        } else if (outcome == com.prosumerchat.app.ui.chatdetail.RecallResultPolicy.Outcome.TIMEOUT) {
                            callback.onPendingOffline();
                        } else {
                            callback.onError(e);
                        }
                    });
                }
            }
        });
    }

    @NonNull
    private String getRecalledPlaceholder() {
        if (appContext != null) {
            return com.prosumerchat.app.util.AppLocale.getString(appContext, com.prosumerchat.app.R.string.msg_recalled);
        }
        return "Tin nhắn đã thu hồi";
    }

    private static boolean isOfflineRecallException(@NonNull Throwable error) {
        Throwable cur = error;
        while (cur != null) {
            if (cur instanceof java.util.concurrent.TimeoutException || cur instanceof java.io.IOException) {
                return true;
            }
            if (cur instanceof com.google.firebase.firestore.FirebaseFirestoreException) {
                com.google.firebase.firestore.FirebaseFirestoreException.Code code =
                        ((com.google.firebase.firestore.FirebaseFirestoreException) cur).getCode();
                if (code == com.google.firebase.firestore.FirebaseFirestoreException.Code.UNAVAILABLE
                        || code == com.google.firebase.firestore.FirebaseFirestoreException.Code.DEADLINE_EXCEEDED) {
                    return true;
                }
            }
            cur = cur.getCause();
        }
        return false;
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
                        && !doc.getMetadata().isFromCache()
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
            boolean isNewestHidden = hiddenMessageDao != null
                    && hiddenMessageDao.isMessageHiddenSync(newest.getMessageId()) > 0;
            if (isNewestHidden) {
                refreshVisibleChatPreviewSync(chatId);
            } else {
                String preview = newest.isRecalled() ? getRecalledPlaceholder() : newest.getContent();
                updateLocalChatPreviewSync(
                        chatId,
                        preview,
                        newest.getSenderName(),
                        newest.getTimestamp()
                );
            }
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
        if (isGroupChat) {
            WriteBatch batch = firestore.batch();
            for (String messageId : messageIds) {
                batch.update(
                        firestore.collection(COLLECTION_CHATS)
                                .document(chatId)
                                .collection(SUBCOLLECTION_MESSAGES)
                                .document(messageId),
                        "deliveredTo",
                        FieldValue.arrayUnion(currentUserId)
                );
            }
            batch.commit().addOnFailureListener(e ->
                    Log.w(TAG, "Failed to acknowledge DELIVERED for group chat=" + chatId, e));
            return;
        }
        // Chat 1-1: dùng transaction kiểm tra trạng thái trên server còn là SENT mới nâng lên DELIVERED
        // để tránh ghi đè ngược khi tin đã được đánh dấu SEEN.
        for (String messageId : messageIds) {
            com.google.firebase.firestore.DocumentReference msgRef = firestore.collection(COLLECTION_CHATS)
                    .document(chatId)
                    .collection(SUBCOLLECTION_MESSAGES)
                    .document(messageId);
            firestore.runTransaction(tx -> {
                DocumentSnapshot snap = tx.get(msgRef);
                if (!snap.exists()) {
                    return null;
                }
                String serverStatus = snap.getString("status");
                if (com.prosumerchat.app.data.remote.firebase.BlockPolicy
                        .canUpgradeMessageStatus(serverStatus, "DELIVERED")) {
                    tx.update(msgRef, "status", "DELIVERED");
                }
                return null;
            }).addOnFailureListener(e ->
                    Log.w(TAG, "Failed to acknowledge DELIVERED for msg=" + messageId, e));
        }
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
                ? getRecalledPlaceholder()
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

        MessageEntity entity = new MessageEntity(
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
        String type = doc.getString("type");
        if (!isEmpty(type)) {
            entity.setType(type);
        }
        entity.setMediaId(doc.getString("mediaId"));
        entity.setMediaUrl(doc.getString("mediaUrl"));
        entity.setThumbnailBase64(doc.getString("thumbnailBase64"));
        entity.setFileName(doc.getString("fileName"));
        Long fileSize = doc.getLong("fileSize");
        if (fileSize != null && fileSize > 0L) {
            entity.setFileSize(fileSize);
        }
        entity.setMimeType(doc.getString("mimeType"));
        Long voiceDuration = doc.getLong("voiceDurationMs");
        if (voiceDuration != null && voiceDuration > 0L) {
            entity.setVoiceDurationMs(voiceDuration);
        }
        entity.setWaveformData(doc.getString("waveformData"));
        entity.setReplyToMessageId(doc.getString("replyToMessageId"));
        entity.setReplyToSenderName(doc.getString("replyToSenderName"));
        entity.setReplyToPreview(doc.getString("replyToPreview"));
        entity.setForwarded(Boolean.TRUE.equals(doc.getBoolean("forwarded")));
        entity.setEdited(Boolean.TRUE.equals(doc.getBoolean("isEdited")));
        entity.setReactionsJson(com.prosumerchat.app.ui.chatdetail.MessageReactionPolicy.encode(
                com.prosumerchat.app.ui.chatdetail.MessageReactionPolicy.sanitize(doc.get("reactions"))));
        entity.setRecalled(Boolean.TRUE.equals(isRecalled));
        entity.setAlbumId(doc.getString("albumId"));
        entity.setDocPinned(Boolean.TRUE.equals(doc.getBoolean("docPinned")));
        entity.setTaskId(doc.getString("taskId"));
        entity.setTaskBatchId(doc.getString("taskBatchId"));
        Long albumIndex = doc.getLong("albumIndex");
        if (albumIndex != null) {
            entity.setAlbumIndex(albumIndex.intValue());
        }
        Long albumCount = doc.getLong("albumCount");
        if (albumCount != null) {
            entity.setAlbumCount(albumCount.intValue());
        }
        Long mediaWidth = doc.getLong("mediaWidth");
        Long mediaHeight = doc.getLong("mediaHeight");
        if (mediaWidth != null && mediaHeight != null && mediaWidth > 0L && mediaHeight > 0L) {
            entity.setMediaWidth(mediaWidth.intValue());
            entity.setMediaHeight(mediaHeight.intValue());
        }
        return entity;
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
        executorService.execute(() -> chatDao.upsertPreservingMessages(chat));
    }

    public void updateChat(ChatEntity chat) {
        executorService.execute(() -> chatDao.update(chat));
    }

    public void deleteChat(ChatEntity chat) {
        deleteChatsLocal(Collections.singletonList(chat.getChatId()));
    }

    public void deleteChatsLocal(@NonNull List<String> chatIds) {
        if (chatIds.isEmpty()) {
            return;
        }
        List<String> copy = new ArrayList<>(chatIds);
        executorService.execute(() -> {
            for (String chatId : copy) {
                chatDao.deleteById(chatId);
            }
        });
    }

    public void togglePin(ChatEntity chat) {
        setPinned(Collections.singletonList(chat.getChatId()), !chat.isPinned());
    }

    public void setPinned(@NonNull List<String> chatIds, boolean pinned) {
        if (chatIds.isEmpty()) {
            return;
        }
        List<String> copy = new ArrayList<>(chatIds);
        executorService.execute(() -> {
            for (String chatId : copy) {
                chatDao.updatePinStatus(chatId, pinned);
                syncUserChatPref(chatId, "isPinned", pinned, null);
            }
        });
    }

    public void toggleMute(ChatEntity chat) {
        boolean nextMuted = !chat.isEffectivelyMuted(System.currentTimeMillis());
        setMuted(Collections.singletonList(chat.getChatId()), nextMuted, 0L);
    }

    public void setMuted(@NonNull List<String> chatIds, boolean muted, long mutedUntilMs) {
        if (chatIds.isEmpty()) {
            return;
        }
        List<String> copy = new ArrayList<>(chatIds);
        long normalizedUntil = muted ? Math.max(0L, mutedUntilMs) : 0L;
        executorService.execute(() -> {
            for (String chatId : copy) {
                chatDao.updateMuteWithExpiry(chatId, muted, normalizedUntil);
                syncUserChatPref(chatId, "isMuted", muted, normalizedUntil);
            }
        });
        if (muted && normalizedUntil > 0L && appContext != null) {
            long delayMs = normalizedUntil - System.currentTimeMillis();
            if (delayMs > 0L) {
                MuteExpiryWorker.schedule(appContext, String.valueOf(normalizedUntil), delayMs);
            }
        }
    }

    public void unmuteExpiredChatsNow() {
        executorService.execute(() -> chatDao.unmuteExpiredChats(System.currentTimeMillis()));
    }

    public void setReadStatus(@NonNull List<String> chatIds, boolean markAsRead) {
        if (chatIds.isEmpty()) {
            return;
        }
        List<String> copy = new ArrayList<>(chatIds);
        int unreadVal = markAsRead ? 0 : 1;
        executorService.execute(() -> {
            for (String chatId : copy) {
                chatDao.updateUnreadCount(chatId, unreadVal);
                syncUserChatPref(chatId, "unreadCount", unreadVal, null);
            }
        });
    }

    public void toggleArchive(ChatEntity chat) {
        setArchived(Collections.singletonList(chat.getChatId()), !chat.isArchived());
    }

    public void setArchived(@NonNull List<String> chatIds, boolean archived) {
        if (chatIds.isEmpty()) {
            return;
        }
        List<String> copy = new ArrayList<>(chatIds);
        executorService.execute(() -> {
            for (String chatId : copy) {
                chatDao.updateArchiveStatus(chatId, archived);
                syncUserChatPref(chatId, "isArchived", archived, null);
            }
        });
    }

    public void toggleWorkTab(ChatEntity chat) {
        executorService.execute(() -> chatDao.updateWorkTabStatus(chat.getChatId(), !chat.isWorkTab()));
    }

    private void syncUserChatPref(@NonNull String chatId,
                                  @NonNull String field,
                                  @NonNull Object value,
                                  @Nullable Long mutedUntil) {
        if (firestore == null || firebaseAuth == null) {
            return;
        }
        FirebaseUser user = firebaseAuth.getCurrentUser();
        if (user == null) {
            return;
        }
        Map<String, Object> data = new HashMap<>();
        data.put(field, value);
        if (mutedUntil != null) {
            data.put("mutedUntil", mutedUntil);
        }
        data.put("updatedAt", System.currentTimeMillis());
        firestore.collection("users")
                .document(user.getUid())
                .collection("chat_prefs")
                .document(chatId)
                .set(data, SetOptions.merge())
                .addOnFailureListener(e -> Log.w(TAG, "Skip Firestore chat pref sync for " + chatId, e));
    }

    public void insertMessage(MessageEntity message) {
        executorService.execute(() -> messageDao.insert(message));
    }
}
