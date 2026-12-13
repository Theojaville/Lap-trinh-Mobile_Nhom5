package com.prosumerchat.app.viewmodel;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MediatorLiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.ViewModel;

import com.prosumerchat.app.R;
import com.prosumerchat.app.data.local.room.ChatEntity;
import com.prosumerchat.app.data.local.room.FriendEntity;
import com.prosumerchat.app.data.remote.firebase.FriendDataSource;
import com.prosumerchat.app.data.remote.firebase.FriendshipMapper;
import com.prosumerchat.app.data.remote.firebase.PresenceModel;
import com.prosumerchat.app.data.repository.ChatRepository;
import com.prosumerchat.app.data.repository.FriendRepository;
import com.prosumerchat.app.data.repository.PresenceRepository;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * FriendViewModel — Quản lý state cho màn hình Danh sách bạn bè (FriendListFragment)
 * và Lời mời kết bạn (FriendRequestsFragment) theo kiến trúc MVVM.
 *
 * Phụ trách: Dev B (Friends & Search).
 */
public class FriendViewModel extends ViewModel {

    private final FriendRepository repository;
    private final PresenceRepository presenceRepository;

    private final MutableLiveData<String> offlineFilterQuery = new MutableLiveData<>("");
    private final MediatorLiveData<List<FriendEntity>> filteredFriends = new MediatorLiveData<>();
    private Map<String, String> nicknameMap = Collections.emptyMap();
    private final MutableLiveData<Set<String>> pendingActionIds =
            new MutableLiveData<>(Collections.emptySet());
    private final MutableLiveData<UiMessage> feedbackMessage = new MutableLiveData<>(null);
    private final MutableLiveData<ChatEntity> openChatEvent = new MutableLiveData<>(null);

    @Nullable
    private LiveData<List<FriendEntity>> acceptedFriendsSource;
    @Nullable
    private LiveData<List<FriendEntity>> incomingRequestsSource;
    @Nullable
    private LiveData<List<FriendEntity>> outgoingRequestsSource;
    @Nullable
    private LiveData<List<FriendEntity>> blockedUsersSource;
    @Nullable
    private LiveData<Integer> incomingRequestCountSource;

    @Nullable
    private String boundUserId;

    public FriendViewModel() {
        this(FriendRepository.getInstance(), PresenceRepository.getInstance());
    }

    public FriendViewModel(@NonNull FriendRepository repository) {
        this(repository, PresenceRepository.getInstance());
    }

    public FriendViewModel(
            @NonNull FriendRepository repository,
            @NonNull PresenceRepository presenceRepository
    ) {
        this.repository = repository;
        this.presenceRepository = presenceRepository;
        this.filteredFriends.setValue(Collections.emptyList());
        this.filteredFriends.addSource(offlineFilterQuery, q -> applyOfflineFilter());
        bindCurrentUserIfNeeded();
    }

    /**
     * Đảm bảo đồng bộ realtime /friendships được bật cho người dùng đang đăng nhập.
     */
    public void ensureSyncStarted() {
        bindCurrentUserIfNeeded();
        if (boundUserId != null && !boundUserId.isEmpty()) {
            repository.startRealtimeSync(boundUserId);
        }
    }

    private void bindCurrentUserIfNeeded() {
        String uid = repository.getCurrentUserId();
        if (uid == null || uid.isEmpty()) {
            return;
        }
        if (uid.equals(boundUserId)) {
            return;
        }
        boundUserId = uid;

        if (acceptedFriendsSource != null) {
            filteredFriends.removeSource(acceptedFriendsSource);
        }

        acceptedFriendsSource = repository.getAcceptedFriends(uid);
        incomingRequestsSource = repository.getIncomingRequests(uid);
        outgoingRequestsSource = repository.getOutgoingRequests(uid);
        blockedUsersSource = repository.getBlockedUsers(uid);
        incomingRequestCountSource = repository.getIncomingRequestCount(uid);

        filteredFriends.addSource(acceptedFriendsSource, list -> applyOfflineFilter());
        repository.startRealtimeSync(uid);
    }

    private void applyOfflineFilter() {
        List<FriendEntity> allAccepted = acceptedFriendsSource != null
                ? acceptedFriendsSource.getValue()
                : Collections.emptyList();
        if (allAccepted == null || allAccepted.isEmpty()) {
            presenceRepository.setWatchedUserIds(PresenceRepository.SCOPE_FRIENDS, Collections.emptyList());
            filteredFriends.setValue(Collections.emptyList());
            return;
        }

        List<String> friendUids = new ArrayList<>(allAccepted.size());
        for (FriendEntity item : allAccepted) {
            friendUids.add(item.getFriendUserId());
        }
        presenceRepository.setWatchedUserIds(PresenceRepository.SCOPE_FRIENDS, friendUids);

        String normalized = FriendshipMapper.normalizePrefixQuery(offlineFilterQuery.getValue());
        if (normalized.isEmpty()) {
            filteredFriends.setValue(allAccepted);
            return;
        }

        List<FriendEntity> matches = new ArrayList<>();
        Map<String, Integer> scores = new HashMap<>();
        for (FriendEntity item : allAccepted) {
            String nickname = nicknameMap.get(item.getFriendUserId());
            int score = FriendshipMapper.computeOfflineMatchScore(item, nickname, normalized);
            if (score > 0) {
                matches.add(item);
                scores.put(item.getFriendUserId(), score);
            }
        }
        matches.sort((a, b) -> {
            int scoreA = scores.getOrDefault(a.getFriendUserId(), 0);
            int scoreB = scores.getOrDefault(b.getFriendUserId(), 0);
            if (scoreA != scoreB) {
                return Integer.compare(scoreB, scoreA);
            }
            return a.getFriendDisplayName().compareToIgnoreCase(b.getFriendDisplayName());
        });
        filteredFriends.setValue(matches);
    }

    /**
     * Cập nhật map biệt danh (friendUid -> nickname) để bộ lọc offline tìm được theo cả biệt danh lẫn tên gốc.
     */
    public void setNicknameMap(@Nullable Map<String, String> newNicknameMap) {
        this.nicknameMap = newNicknameMap != null ? new HashMap<>(newNicknameMap) : Collections.emptyMap();
        applyOfflineFilter();
    }

    public LiveData<Map<String, PresenceModel>> getFriendsPresence() {
        return presenceRepository.getPresenceMap();
    }

    // ── LiveData cho UI quan sát ────────────────────────────────────────

    public boolean isUserSignedIn() {
        return repository.getCurrentUserId() != null;
    }

    public LiveData<List<FriendEntity>> getAcceptedFriends() {
        bindCurrentUserIfNeeded();
        return filteredFriends;
    }

    public LiveData<List<FriendEntity>> getIncomingRequests() {
        bindCurrentUserIfNeeded();
        if (incomingRequestsSource != null) {
            return incomingRequestsSource;
        }
        return new MutableLiveData<>(Collections.emptyList());
    }

    public LiveData<List<FriendEntity>> getOutgoingRequests() {
        bindCurrentUserIfNeeded();
        if (outgoingRequestsSource != null) {
            return outgoingRequestsSource;
        }
        return new MutableLiveData<>(Collections.emptyList());
    }

    public LiveData<List<FriendEntity>> getBlockedUsers() {
        bindCurrentUserIfNeeded();
        if (blockedUsersSource != null) {
            return blockedUsersSource;
        }
        return new MutableLiveData<>(Collections.emptyList());
    }

    public LiveData<Integer> getIncomingRequestCount() {
        bindCurrentUserIfNeeded();
        if (incomingRequestCountSource != null) {
            return incomingRequestCountSource;
        }
        return new MutableLiveData<>(0);
    }

    public LiveData<Boolean> isSyncing() {
        return repository.getSyncingState();
    }

    public LiveData<String> getSyncError() {
        return repository.getSyncError();
    }

    public LiveData<Set<String>> getPendingActionIds() {
        return pendingActionIds;
    }

    public LiveData<UiMessage> getFeedbackMessage() {
        return feedbackMessage;
    }

    public void consumeFeedbackMessage() {
        feedbackMessage.setValue(null);
    }

    public LiveData<ChatEntity> getOpenChatEvent() {
        return openChatEvent;
    }

    public void consumeOpenChatEvent() {
        openChatEvent.setValue(null);
    }

    /**
     * FR-02.02 / FR-02.03: Kiểm tra trạng thái bạn bè và tạo/mở phòng chat 1-1 thật (/chats/{minUid_maxUid}).
     */
    public void openDirectChat(
            @NonNull Context context,
            @NonNull FriendEntity friend,
            @Nullable String resolvedDisplayName
    ) {
        String key = "chat_" + friend.getFriendUserId();
        if (isActionPending(key)) {
            return;
        }
        markActionPending(key, true);
        String peerName = (resolvedDisplayName != null && !resolvedDisplayName.trim().isEmpty())
                ? resolvedDisplayName.trim()
                : friend.getFriendDisplayName();
        ChatRepository.getInstance(context).openOrCreateDirectChat(
                friend.getFriendUserId(),
                peerName,
                friend.getFriendAvatarUrl(),
                new FriendDataSource.ResultCallback<ChatEntity>() {
                    @Override
                    public void onSuccess(@Nullable ChatEntity chat) {
                        markActionPending(key, false);
                        if (chat != null) {
                            openChatEvent.postValue(chat);
                        }
                    }

                    @Override
                    public void onError(@NonNull Exception error) {
                        markActionPending(key, false);
                        feedbackMessage.postValue(UiMessage.fromError(error, R.string.error_generic));
                    }
                }
        );
    }

    // ── Bộ lọc tìm kiếm cục bộ (Offline Search) ─────────────────────────

    public LiveData<String> getOfflineFilterQuery() {
        return offlineFilterQuery;
    }

    public void setOfflineFilterQuery(@Nullable String query) {
        offlineFilterQuery.setValue(query != null ? query : "");
    }

    // ── Hành động Lời mời kết bạn & Quản lý bạn bè ──────────────────────

    public void acceptRequest(@NonNull FriendEntity request) {
        String key = request.getFriendshipId();
        if (isActionPending(key)) {
            return;
        }
        markActionPending(key, true);
        repository.acceptFriendRequest(request.getFriendUserId(), new FriendDataSource.ResultCallback<Void>() {
            @Override
            public void onSuccess(@Nullable Void data) {
                markActionPending(key, false);
                feedbackMessage.postValue(UiMessage.of(
                        R.string.friends_feedback_request_accepted, request.getFriendDisplayName()));
            }

            @Override
            public void onError(@NonNull Exception error) {
                markActionPending(key, false);
                feedbackMessage.postValue(UiMessage.fromError(
                        error, R.string.friends_error_accept_request));
            }
        });
    }

    public void declineRequest(@NonNull FriendEntity request) {
        String key = request.getFriendshipId();
        if (isActionPending(key)) {
            return;
        }
        markActionPending(key, true);
        repository.declineOrCancelRequest(request.getFriendUserId(), new FriendDataSource.ResultCallback<Void>() {
            @Override
            public void onSuccess(@Nullable Void data) {
                markActionPending(key, false);
                feedbackMessage.postValue(UiMessage.of(
                        R.string.friends_feedback_request_declined, request.getFriendDisplayName()));
            }

            @Override
            public void onError(@NonNull Exception error) {
                markActionPending(key, false);
                feedbackMessage.postValue(UiMessage.fromError(
                        error, R.string.friends_error_decline_request));
            }
        });
    }

    public void cancelOutgoingRequest(@NonNull FriendEntity request) {
        String key = request.getFriendshipId();
        if (isActionPending(key)) {
            return;
        }
        markActionPending(key, true);
        repository.declineOrCancelRequest(request.getFriendUserId(), new FriendDataSource.ResultCallback<Void>() {
            @Override
            public void onSuccess(@Nullable Void data) {
                markActionPending(key, false);
                feedbackMessage.postValue(UiMessage.of(
                        R.string.friends_feedback_request_canceled, request.getFriendDisplayName()));
            }

            @Override
            public void onError(@NonNull Exception error) {
                markActionPending(key, false);
                feedbackMessage.postValue(UiMessage.fromError(
                        error, R.string.friends_error_cancel_request));
            }
        });
    }

    public void unfriend(@NonNull FriendEntity friend) {
        String key = friend.getFriendshipId();
        if (isActionPending(key)) {
            return;
        }
        markActionPending(key, true);
        repository.unfriend(friend.getFriendUserId(), new FriendDataSource.ResultCallback<Void>() {
            @Override
            public void onSuccess(@Nullable Void data) {
                markActionPending(key, false);
                feedbackMessage.postValue(UiMessage.of(
                        R.string.friends_feedback_unfriended, friend.getFriendDisplayName()));
            }

            @Override
            public void onError(@NonNull Exception error) {
                markActionPending(key, false);
                feedbackMessage.postValue(UiMessage.fromError(
                        error, R.string.friends_error_unfriend));
            }
        });
    }

    public void blockUser(@NonNull FriendEntity friend) {
        String key = friend.getFriendshipId();
        if (isActionPending(key)) {
            return;
        }
        markActionPending(key, true);
        repository.blockUser(friend, new FriendDataSource.ResultCallback<Void>() {
            @Override
            public void onSuccess(@Nullable Void data) {
                markActionPending(key, false);
                feedbackMessage.postValue(UiMessage.of(
                        R.string.friends_feedback_blocked, friend.getFriendDisplayName()));
            }

            @Override
            public void onError(@NonNull Exception error) {
                markActionPending(key, false);
                feedbackMessage.postValue(UiMessage.fromError(
                        error, R.string.friends_error_block));
            }
        });
    }

    public void unblockUser(@NonNull FriendEntity blockedUser) {
        String key = blockedUser.getFriendshipId();
        if (isActionPending(key)) {
            return;
        }
        markActionPending(key, true);
        repository.unblockUser(blockedUser.getFriendUserId(), new FriendDataSource.ResultCallback<Void>() {
            @Override
            public void onSuccess(@Nullable Void data) {
                markActionPending(key, false);
                feedbackMessage.postValue(UiMessage.of(
                        R.string.friends_feedback_unblocked, blockedUser.getFriendDisplayName()));
            }

            @Override
            public void onError(@NonNull Exception error) {
                markActionPending(key, false);
                feedbackMessage.postValue(UiMessage.fromError(
                        error, R.string.friends_error_unblock));
            }
        });
    }

    private boolean isActionPending(@NonNull String key) {
        Set<String> current = pendingActionIds.getValue();
        return current != null && current.contains(key);
    }

    private void markActionPending(@NonNull String key, boolean pending) {
        Set<String> current = pendingActionIds.getValue();
        Set<String> updated = current != null ? new HashSet<>(current) : new HashSet<>();
        if (pending) {
            updated.add(key);
        } else {
            updated.remove(key);
        }
        pendingActionIds.postValue(updated);
    }

    @Override
    protected void onCleared() {
        super.onCleared();
        presenceRepository.clearWatchedUserIds(PresenceRepository.SCOPE_FRIENDS);
    }
}
