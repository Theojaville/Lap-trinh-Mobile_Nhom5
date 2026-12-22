package com.prosumerchat.app.ui.chatdetail;

import android.app.Application;
import android.net.Uri;
import android.text.TextUtils;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MediatorLiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.Transformations;
import androidx.paging.Pager;
import androidx.paging.PagingConfig;
import androidx.paging.PagingData;
import androidx.paging.PagingLiveData;

import com.google.firebase.firestore.ListenerRegistration;
import com.prosumerchat.app.data.local.room.ChatEntity;
import com.prosumerchat.app.data.local.room.ChatMemberEntity;
import com.prosumerchat.app.data.local.room.FriendEntity;
import com.prosumerchat.app.data.local.room.MessageEntity;
import com.prosumerchat.app.data.local.room.PinnedMessageEntity;
import com.prosumerchat.app.data.remote.firebase.FriendDataSource;
import com.prosumerchat.app.data.remote.firebase.GroupRbacPolicy;
import com.prosumerchat.app.data.remote.firebase.PresenceDataSource;
import com.prosumerchat.app.data.remote.firebase.PresenceModel;
import com.prosumerchat.app.data.remote.firebase.PublicProfileModel;
import com.prosumerchat.app.data.remote.firebase.PublicProfilePolicy;
import com.prosumerchat.app.data.repository.ChatRepository;
import com.prosumerchat.app.data.repository.FriendRepository;
import com.prosumerchat.app.data.repository.GroupRepository;
import com.prosumerchat.app.data.repository.MediaRepository;
import com.prosumerchat.app.media.voice.VoiceRecorderManager;
import com.prosumerchat.app.data.repository.MediaRepositoryImpl;
import com.prosumerchat.app.data.repository.MessageRepository;
import com.prosumerchat.app.data.repository.PresenceRepository;
import com.prosumerchat.app.data.repository.PublicProfileRepository;
import com.prosumerchat.app.data.repository.TypingIndicatorManager;

import java.util.Collections;
import java.util.List;

/**
 * ChatDetailViewModel — ViewModel cho màn hình chi tiết cuộc trò chuyện (FR-03.02, FR-03.03, FR-03.05).
 *
 * - Quan sát tin nhắn từ Room DB thông qua Paging 3 (PagingSource + PagingLiveData).
 * - Quản lý vòng đời Firestore SnapshotListener trên /chats/{chatId}/messages (30 tin mới nhất).
 * - Gửi tin nhắn văn bản qua {@link MessageRepository} (Outbox Pattern 2 giai đoạn).
 * - Đánh dấu tin nhắn đã xem (SEEN) và hỗ trợ gửi lại tin FAILED.
 * - Expose hook observeTypingStatus() cho Dev B tích hợp RTDB /typing/{chatId}/{uid}.
 */
public class ChatDetailViewModel extends AndroidViewModel {

    private static final int PAGE_SIZE = 30;
    private static final int PREFETCH_DISTANCE = 10;

    private final ChatRepository chatRepository;
    private final MessageRepository messageRepository;
    private final MediaRepository mediaRepository;
    private final GroupRepository groupRepository;
    private final PresenceRepository presenceRepository;
    private final PublicProfileRepository publicProfileRepository;
    private final FriendRepository friendRepository;
    private final MutableLiveData<String> currentChatId = new MutableLiveData<>();
    private final MutableLiveData<String> directPeerUid = new MutableLiveData<>(null);
    private final LiveData<ChatEntity> chatInfo;
    private final LiveData<PagingData<MessageEntity>> pagedMessages;
    private final LiveData<String> currentUserRole;
    private final LiveData<List<PinnedMessageEntity>> pinnedMessages;
    private final LiveData<PresenceModel> peerPresence;
    private final MediatorLiveData<Boolean> canShowPeerPresence = new MediatorLiveData<>();
    private final MutableLiveData<String> directPeerRelationshipStatus = new MutableLiveData<>(null);

    @NonNull
    private String myLastSeenPrivacy = PublicProfileModel.PRIVACY_EVERYONE;
    @NonNull
    private String peerLastSeenPrivacy = PublicProfileModel.PRIVACY_EVERYONE;
    @NonNull
    private List<FriendEntity> latestRelationships = Collections.emptyList();
    private boolean isFriendWithPeer = false;
    private boolean isBlockedWithPeer = false;

    // Hook trạng thái "Đang nhập..." cho Dev B (FR-03.05)
    private final MutableLiveData<Boolean> typingStatus = new MutableLiveData<>(false);
    // Thẻ 1: Tin nhắn đang được chọn để Trả lời (giữ qua xoay màn hình)
    private final MutableLiveData<MessageEntity> replyingToMessage = new MutableLiveData<>(null);

    @Nullable
    private ListenerRegistration messageListener;
    @Nullable
    private ListenerRegistration groupSyncRegistration;
    @Nullable
    private ListenerRegistration pinsSyncRegistration;
    @Nullable
    private PresenceDataSource.Registration typingRegistration;
    private boolean isLoadingOlder = false;
    private boolean hasMoreRemoteHistory = true;

    public ChatDetailViewModel(@NonNull Application application) {
        super(application);
        this.chatRepository = ChatRepository.getInstance(application);
        this.messageRepository = this.chatRepository;
        this.mediaRepository = MediaRepositoryImpl.getInstance(application);
        this.groupRepository = GroupRepository.getInstance(application);
        this.presenceRepository = PresenceRepository.getInstance();
        this.publicProfileRepository = PublicProfileRepository.getInstance(application);
        this.friendRepository = FriendRepository.getInstance();

        this.chatInfo = Transformations.switchMap(currentChatId, chatId -> {
            if (TextUtils.isEmpty(chatId)) {
                return new MutableLiveData<>(null);
            }
            return chatRepository.getChatById(chatId);
        });
        this.peerPresence = Transformations.switchMap(directPeerUid, peerUid -> {
            if (TextUtils.isEmpty(peerUid)) {
                return new MutableLiveData<>(null);
            }
            return presenceRepository.observeUserPresence(peerUid);
        });

        LiveData<String> peerPrivacySource = Transformations.switchMap(directPeerUid, peerUid -> {
            if (TextUtils.isEmpty(peerUid)) {
                return new MutableLiveData<>(PublicProfileModel.PRIVACY_EVERYONE);
            }
            return publicProfileRepository.observeUserLastSeenPrivacy(peerUid);
        });

        this.canShowPeerPresence.setValue(false);
        this.canShowPeerPresence.addSource(publicProfileRepository.observeCurrentUserLastSeenPrivacy(), level -> {
            myLastSeenPrivacy = PublicProfilePolicy.normalizePrivacyLevel(level);
            recomputeCanShowPeerPresence();
        });
        this.canShowPeerPresence.addSource(peerPrivacySource, level -> {
            peerLastSeenPrivacy = PublicProfilePolicy.normalizePrivacyLevel(level);
            recomputeCanShowPeerPresence();
        });
        this.canShowPeerPresence.addSource(directPeerUid, peer -> {
            updatePeerRelationshipFlags(latestRelationships);
            recomputeCanShowPeerPresence();
        });

        String myUid = chatRepository.getCurrentUserId();
        if (!TextUtils.isEmpty(myUid)) {
            this.canShowPeerPresence.addSource(friendRepository.getAllRelationships(myUid), relationships -> {
                latestRelationships = relationships != null ? relationships : Collections.emptyList();
                updatePeerRelationshipFlags(latestRelationships);
                recomputeCanShowPeerPresence();
            });
        }
        this.currentUserRole = Transformations.switchMap(currentChatId, chatId -> {
            if (TextUtils.isEmpty(chatId)) {
                return new MutableLiveData<>(ChatMemberEntity.ROLE_MEMBER);
            }
            return groupRepository.observeCurrentUserRole(chatId);
        });
        this.pinnedMessages = Transformations.switchMap(currentChatId, chatId -> {
            if (TextUtils.isEmpty(chatId)) {
                return new MutableLiveData<>(Collections.emptyList());
            }
            return groupRepository.observePins(chatId);
        });

        LiveData<PagingData<MessageEntity>> rawPagedMessages = Transformations.switchMap(
                currentChatId,
                chatId -> {
                    if (TextUtils.isEmpty(chatId)) {
                        return new MutableLiveData<>(PagingData.empty());
                    }
                    PagingConfig config = new PagingConfig(
                            PAGE_SIZE,
                            PREFETCH_DISTANCE,
                            false,
                            PAGE_SIZE
                    );
                    Pager<Integer, MessageEntity> pager = new Pager<>(
                            config,
                            () -> messageRepository.getMessagesPagingSource(chatId)
                    );
                    return PagingLiveData.getLiveData(pager);
                }
        );
        this.pagedMessages = PagingLiveData.cachedIn(rawPagedMessages, this);
    }

    public void initChat(@NonNull String chatId) {
        if (TextUtils.isEmpty(chatId)) {
            return;
        }
        if (chatId.equals(currentChatId.getValue()) && messageListener != null) {
            return;
        }

        String previousChatId = currentChatId.getValue();
        if (!TextUtils.isEmpty(previousChatId) && !chatId.equals(previousChatId)) {
            TypingIndicatorManager.getInstance().onLocalUserStoppedTyping(previousChatId);
        }

        if (messageListener != null) {
            messageListener.remove();
            messageListener = null;
        }
        if (groupSyncRegistration != null) {
            groupSyncRegistration.remove();
            groupSyncRegistration = null;
        }
        if (pinsSyncRegistration != null) {
            pinsSyncRegistration.remove();
            pinsSyncRegistration = null;
        }
        if (typingRegistration != null) {
            typingRegistration.remove();
            typingRegistration = null;
        }

        isLoadingOlder = false;
        hasMoreRemoteHistory = true;
        typingStatus.setValue(false);
        replyingToMessage.setValue(null);
        currentChatId.setValue(chatId);

        String extractedPeer = PublicProfilePolicy.extractDirectChatPeerUid(chatId, getCurrentUserId());
        directPeerUid.setValue(extractedPeer);

        messageListener = messageRepository.observeChatMessages(chatId);
        if (extractedPeer == null) {
            groupSyncRegistration = groupRepository.startGroupSync(chatId);
        }
        pinsSyncRegistration = groupRepository.startPinsSync(chatId);

        observeTypingStatus(chatId);
    }

    @Nullable
    public String getDirectPeerUid() {
        return directPeerUid.getValue();
    }

    @NonNull
    public LiveData<PresenceModel> getPeerPresence() {
        return peerPresence;
    }

    @NonNull
    public LiveData<Boolean> getCanShowPeerPresence() {
        return canShowPeerPresence;
    }

    @NonNull
    public LiveData<String> getDirectPeerRelationshipStatus() {
        return directPeerRelationshipStatus;
    }

    public void unblockDirectPeer(@NonNull com.prosumerchat.app.data.remote.firebase.FriendDataSource.ResultCallback<Void> callback) {
        String peer = directPeerUid.getValue();
        if (TextUtils.isEmpty(peer)) {
            callback.onError(new IllegalStateException("Missing peerUid"));
            return;
        }
        friendRepository.unblockUser(peer, callback);
    }

    private void updatePeerRelationshipFlags(@Nullable List<FriendEntity> relationships) {
        String peer = directPeerUid.getValue();
        if (TextUtils.isEmpty(peer) || relationships == null) {
            isFriendWithPeer = false;
            isBlockedWithPeer = false;
            directPeerRelationshipStatus.postValue(null);
            return;
        }
        isFriendWithPeer = false;
        isBlockedWithPeer = false;
        String foundStatus = null;
        for (FriendEntity item : relationships) {
            if (peer.equals(item.getFriendUserId())) {
                isFriendWithPeer = item.isAccepted();
                isBlockedWithPeer = item.isAnyBlocked();
                foundStatus = item.getStatus();
                break;
            }
        }
        directPeerRelationshipStatus.postValue(foundStatus);
    }

    private void recomputeCanShowPeerPresence() {
        String peer = directPeerUid.getValue();
        if (TextUtils.isEmpty(peer) || isBlockedWithPeer) {
            canShowPeerPresence.setValue(false);
            return;
        }
        boolean allowed = PublicProfilePolicy.canViewPresence(
                myLastSeenPrivacy,
                peerLastSeenPrivacy,
                isFriendWithPeer
        );
        canShowPeerPresence.setValue(allowed);
    }

    @NonNull
    public LiveData<ChatEntity> getChatInfo() {
        return chatInfo;
    }

    @NonNull
    public LiveData<PagingData<MessageEntity>> getPagedMessages() {
        return pagedMessages;
    }

    @NonNull
    public LiveData<String> getCurrentUserRole() {
        return currentUserRole;
    }

    @NonNull
    public LiveData<List<PinnedMessageEntity>> getPinnedMessages() {
        return pinnedMessages;
    }

    public void pinMessage(
            @NonNull MessageEntity message,
            @NonNull FriendDataSource.ResultCallback<Void> callback
    ) {
        String chatId = currentChatId.getValue();
        String role = currentUserRole.getValue();
        if (TextUtils.isEmpty(chatId)) {
            return;
        }
        if (!GroupRbacPolicy.canPinMessages(role)) {
            callback.onError(new IllegalStateException(FriendDataSource.ERR_NOT_AUTHORIZED));
            return;
        }
        groupRepository.pinMessage(
                chatId,
                message.getMessageId(),
                message.getContent() != null ? message.getContent() : "",
                callback
        );
    }

    public void unpinMessage(@NonNull String messageId, @NonNull FriendDataSource.ResultCallback<Void> callback) {
        String chatId = currentChatId.getValue();
        String role = currentUserRole.getValue();
        if (TextUtils.isEmpty(chatId)) {
            return;
        }
        if (!GroupRbacPolicy.canPinMessages(role)) {
            callback.onError(new IllegalStateException(FriendDataSource.ERR_NOT_AUTHORIZED));
            return;
        }
        groupRepository.unpinMessage(chatId, messageId, callback);
    }

    /**
     * FR-04.01: OWNER / MODERATOR xóa tin nhắn vi phạm trong nhóm.
     */
    public void deleteViolatingMessage(
            @NonNull MessageEntity message,
            @NonNull String recalledPlaceholder,
            @NonNull FriendDataSource.ResultCallback<Void> callback
    ) {
        String chatId = currentChatId.getValue();
        String role = currentUserRole.getValue();
        if (TextUtils.isEmpty(chatId)) {
            return;
        }
        if (!GroupRbacPolicy.canDeleteViolatingMessage(role)) {
            callback.onError(new IllegalStateException(FriendDataSource.ERR_NOT_AUTHORIZED));
            return;
        }
        groupRepository.deleteViolatingMessage(chatId, message.getMessageId(), recalledPlaceholder, callback);
    }

    @NonNull
    public String getCurrentUserId() {
        return chatRepository.getCurrentUserId();
    }

    @NonNull
    public String getCurrentUserDisplayName() {
        return chatRepository.getCurrentUserDisplayName();
    }

    private boolean canCurrentUserSend() {
        String chatId = currentChatId.getValue();
        if (TextUtils.isEmpty(chatId)) {
            return false;
        }
        ChatEntity chat = chatInfo.getValue();
        return !(chat != null && "GROUP".equals(chat.getType())
                && !GroupRbacPolicy.canSendMessage(chat.isAnnouncementOnly(), currentUserRole.getValue()));
    }

    /**
     * Gửi tin nhắn văn bản qua Outbox Pattern 2 giai đoạn (FR-03.03).
     * Cưỡng chế Announcement Mode ở tầng ViewModel (bổ sung cho UI & firestore.rules).
     */
    public void sendTextMessage(@NonNull String content) {
        String chatId = currentChatId.getValue();
        if (TextUtils.isEmpty(chatId) || !canCurrentUserSend()) {
            return;
        }
        TypingIndicatorManager.getInstance().onLocalUserStoppedTyping(chatId);
        messageRepository.sendTextMessage(chatId, content);
    }

    public void sendImages(@NonNull List<Uri> imageUris, @NonNull MediaRepository.EnqueueCallback callback) {
        String chatId = currentChatId.getValue();
        if (TextUtils.isEmpty(chatId) || !canCurrentUserSend()) {
            return;
        }
        mediaRepository.sendImages(
                chatId,
                getCurrentUserId(),
                getCurrentUserDisplayName(),
                imageUris,
                false,
                callback
        );
    }

    public void sendVideo(@NonNull Uri videoUri, @NonNull MediaRepository.EnqueueCallback callback) {
        String chatId = currentChatId.getValue();
        if (TextUtils.isEmpty(chatId) || !canCurrentUserSend()) {
            return;
        }
        mediaRepository.sendVideo(
                chatId,
                getCurrentUserId(),
                getCurrentUserDisplayName(),
                videoUri,
                callback
        );
    }

    public void sendVoiceNote(@NonNull VoiceRecorderManager.RecordingResult recording,
                              @NonNull MediaRepository.EnqueueCallback callback) {
        String chatId = currentChatId.getValue();
        if (TextUtils.isEmpty(chatId) || !canCurrentUserSend()) {
            return;
        }
        mediaRepository.sendVoiceNote(chatId, getCurrentUserId(), getCurrentUserDisplayName(), recording, callback);
    }

    public void sendDocument(@NonNull Uri documentUri, @NonNull MediaRepository.EnqueueCallback callback) {
        String chatId = currentChatId.getValue();
        if (TextUtils.isEmpty(chatId) || !canCurrentUserSend()) {
            return;
        }
        mediaRepository.sendDocument(
                chatId,
                getCurrentUserId(),
                getCurrentUserDisplayName(),
                documentUri,
                callback
        );
    }

    /**
     * Thử gửi lại một tin nhắn đang ở trạng thái FAILED.
     */
    public void retryFailedMessage(@NonNull String clientTempId) {
        messageRepository.retryFailedMessage(clientTempId);
    }

    /**
     * Đánh dấu các tin nhắn đến trong hội thoại hiện tại là đã xem (SEEN).
     */
    public void markChatMessagesAsSeen() {
        String chatId = currentChatId.getValue();
        if (!TextUtils.isEmpty(chatId)) {
            messageRepository.markChatMessagesAsSeen(chatId);
        }
    }

    public void loadOlderMessages() {
        String chatId = currentChatId.getValue();
        if (TextUtils.isEmpty(chatId) || isLoadingOlder || !hasMoreRemoteHistory) {
            return;
        }
        isLoadingOlder = true;
        messageRepository.loadOlderMessagesFromFirestore(chatId, hasMore -> {
            isLoadingOlder = false;
            hasMoreRemoteHistory = hasMore;
        });
    }

    // ── Hook cho Dev B: Typing Indicator (FR-03.05) ───────────────────────

    @NonNull
    public LiveData<Boolean> getTypingStatus() {
        return typingStatus;
    }

    public LiveData<MessageEntity> getReplyingToMessage() {
        return replyingToMessage;
    }

    public void setReplyingToMessage(@Nullable MessageEntity message) {
        replyingToMessage.setValue(message);
    }

    public void clearReplyingToMessage() {
        replyingToMessage.setValue(null);
    }

    public void sendMessageOrReply(@NonNull String rawContent) {
        String chatId = currentChatId.getValue();
        if (TextUtils.isEmpty(chatId)) {
            return;
        }
        MessageEntity replyTarget = replyingToMessage.getValue();
        if (replyTarget != null && !TextUtils.isEmpty(replyTarget.getMessageId())) {
            messageRepository.sendReplyMessage(chatId, rawContent, replyTarget.getMessageId());
            replyingToMessage.setValue(null);
        } else {
            messageRepository.sendTextMessage(chatId, rawContent);
        }
        onLocalUserStoppedTyping();
    }

    public void forwardMessageToChat(@NonNull String messageId, @NonNull String targetChatId) {
        messageRepository.forwardMessages(Collections.singletonList(messageId), targetChatId);
    }

    public void recallMessage(@NonNull String messageId,
                              @Nullable ChatRepository.RecallCallback callback) {
        String chatId = currentChatId.getValue();
        if (TextUtils.isEmpty(chatId) || TextUtils.isEmpty(messageId)) {
            return;
        }
        chatRepository.recallMessage(chatId, messageId, callback);
    }

    public void toggleReaction(@NonNull String messageId,
                               @NonNull String emoji,
                               @Nullable ChatRepository.MessageActionCallback callback) {
        String chatId = currentChatId.getValue();
        if (!TextUtils.isEmpty(chatId) && !TextUtils.isEmpty(messageId)) {
            chatRepository.toggleReaction(chatId, messageId, emoji, callback);
        }
    }

    public void editMessage(@NonNull String messageId,
                            @NonNull String newContent,
                            @Nullable ChatRepository.MessageActionCallback callback) {
        String chatId = currentChatId.getValue();
        if (!TextUtils.isEmpty(chatId) && !TextUtils.isEmpty(messageId)) {
            chatRepository.editTextMessage(chatId, messageId, newContent, callback);
        }
    }

    public void hideMessageForMe(@NonNull String messageId) {
        String chatId = currentChatId.getValue();
        if (!TextUtils.isEmpty(chatId) && !TextUtils.isEmpty(messageId)) {
            chatRepository.hideMessageForMe(chatId, messageId);
        }
    }

    public void unhideMessageForMe(@NonNull String messageId) {
        String chatId = currentChatId.getValue();
        if (!TextUtils.isEmpty(chatId) && !TextUtils.isEmpty(messageId)) {
            chatRepository.unhideMessageForMe(chatId, messageId);
        }
    }

    public interface ForwardTargetsCallback {
        void onLoaded(@NonNull List<ChatEntity> targets);
    }

    public void loadForwardTargets(@NonNull ForwardTargetsCallback callback) {
        String chatId = currentChatId.getValue();
        String exclude = chatId != null ? chatId : "";
        com.prosumerchat.app.util.AppExecutors.getInstance().diskIO().execute(() -> {
            List<ChatEntity> targets = chatRepository.getForwardableChatsSync(exclude);
            com.prosumerchat.app.util.AppExecutors.getInstance().mainThread().execute(() ->
                    callback.onLoaded(targets));
        });
    }

    public void setTypingStatus(boolean isTyping) {
        typingStatus.postValue(isTyping);
    }

    /**
     * Điểm nối (Hook) để Dev B gắn listener Typing Indicator theo RTDB /typing/{chatId}/{uid}.
     *
     * // Dev B sẽ gọi/implement observeTypingStatus() ở đây — xem SRS phần Typing Indicator
     *
     * Tên method : observeTypingStatus(@NonNull String chatId)
     * Input      : chatId (String) — ID cuộc trò chuyện đang mở (node RTDB: /typing/{chatId}/{uid}).
     * Output     : Cập nhật LiveData<Boolean> qua setTypingStatus(true/false) (hoặc typingStatus.postValue(...)).
     *              ChatDetailFragment đang observe getTypingStatus() sẽ tự động hiện/ẩn "Đang soạn tin..."
     *              ngay phía trên thanh nhập liệu.
     */
    public void observeTypingStatus(@NonNull String chatId) {
        if (typingRegistration != null) {
            typingRegistration.remove();
            typingRegistration = null;
        }
        typingRegistration = TypingIndicatorManager.getInstance().observeTypingUsers(
                chatId,
                activeTypingUids -> setTypingStatus(!activeTypingUids.isEmpty())
        );
    }

    /**
     * Thông báo người dùng hiện tại đang gõ (RTDB /typing/{chatId}/{uid}, throttle 2s — Dev B).
     */
    public void onLocalUserTyping() {
        String chatId = currentChatId.getValue();
        if (!TextUtils.isEmpty(chatId)) {
            TypingIndicatorManager.getInstance().onLocalUserTyping(chatId);
        }
    }

    /**
     * Xóa trạng thái đang gõ khi ô nhập rỗng, đã gửi tin hoặc rời phòng chat (Dev B).
     */
    public void onLocalUserStoppedTyping() {
        String chatId = currentChatId.getValue();
        if (!TextUtils.isEmpty(chatId)) {
            TypingIndicatorManager.getInstance().onLocalUserStoppedTyping(chatId);
        }
    }

    @Override
    protected void onCleared() {
        super.onCleared();
        onLocalUserStoppedTyping();
        if (messageListener != null) {
            messageListener.remove();
            messageListener = null;
        }
        if (groupSyncRegistration != null) {
            groupSyncRegistration.remove();
            groupSyncRegistration = null;
        }
        if (pinsSyncRegistration != null) {
            pinsSyncRegistration.remove();
            pinsSyncRegistration = null;
        }
        if (typingRegistration != null) {
            typingRegistration.remove();
            typingRegistration = null;
        }
    }
}
