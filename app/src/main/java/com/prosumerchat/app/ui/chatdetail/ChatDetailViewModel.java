package com.prosumerchat.app.ui.chatdetail;

import android.app.Application;
import android.text.TextUtils;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.Transformations;
import androidx.paging.Pager;
import androidx.paging.PagingConfig;
import androidx.paging.PagingData;
import androidx.paging.PagingLiveData;

import com.google.firebase.firestore.ListenerRegistration;
import com.prosumerchat.app.data.local.room.ChatEntity;
import com.prosumerchat.app.data.local.room.ChatMemberEntity;
import com.prosumerchat.app.data.local.room.MessageEntity;
import com.prosumerchat.app.data.local.room.PinnedMessageEntity;
import com.prosumerchat.app.data.remote.firebase.FriendDataSource;
import com.prosumerchat.app.data.remote.firebase.PresenceDataSource;
import com.prosumerchat.app.data.repository.ChatRepository;
import com.prosumerchat.app.data.repository.GroupRepository;
import com.prosumerchat.app.data.repository.MessageRepository;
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
    private final GroupRepository groupRepository;
    private final MutableLiveData<String> currentChatId = new MutableLiveData<>();
    private final LiveData<ChatEntity> chatInfo;
    private final LiveData<PagingData<MessageEntity>> pagedMessages;
    private final LiveData<String> currentUserRole;
    private final LiveData<List<PinnedMessageEntity>> pinnedMessages;

    // Hook trạng thái "Đang nhập..." cho Dev B (FR-03.05)
    private final MutableLiveData<Boolean> typingStatus = new MutableLiveData<>(false);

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
        this.chatRepository = new ChatRepository(application);
        this.messageRepository = this.chatRepository;
        this.groupRepository = GroupRepository.getInstance(application);

        this.chatInfo = Transformations.switchMap(currentChatId, chatId -> {
            if (TextUtils.isEmpty(chatId)) {
                return new MutableLiveData<>(null);
            }
            return chatRepository.getChatById(chatId);
        });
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
        currentChatId.setValue(chatId);
        messageListener = messageRepository.observeChatMessages(chatId);
        groupSyncRegistration = groupRepository.startGroupSync(chatId);
        pinsSyncRegistration = groupRepository.startPinsSync(chatId);

        observeTypingStatus(chatId);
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

    public void unpinMessage(@NonNull String messageId, @NonNull FriendDataSource.ResultCallback<Void> callback) {
        String chatId = currentChatId.getValue();
        if (!TextUtils.isEmpty(chatId)) {
            groupRepository.unpinMessage(chatId, messageId, callback);
        }
    }

    @NonNull
    public String getCurrentUserId() {
        return chatRepository.getCurrentUserId();
    }

    /**
     * Gửi tin nhắn văn bản qua Outbox Pattern 2 giai đoạn (FR-03.03).
     */
    public void sendTextMessage(@NonNull String content) {
        String chatId = currentChatId.getValue();
        if (TextUtils.isEmpty(chatId)) {
            return;
        }
        TypingIndicatorManager.getInstance().onLocalUserStoppedTyping(chatId);
        messageRepository.sendTextMessage(chatId, content);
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
