package com.prosumerchat.app.viewmodel;

import android.os.Handler;
import android.os.Looper;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MediatorLiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.ViewModel;

import com.prosumerchat.app.R;
import com.prosumerchat.app.data.local.room.FriendEntity;
import com.prosumerchat.app.data.remote.firebase.FriendDataSource;
import com.prosumerchat.app.data.remote.firebase.FriendshipMapper;
import com.prosumerchat.app.data.remote.firebase.UserSearchModel;
import com.prosumerchat.app.data.repository.FriendRepository;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;

/**
 * SearchViewModel — Quản lý tìm kiếm người dùng theo tiền tố Firestore (startAt / endAt)
 * với cơ chế Debounce 300ms, chống Race Condition (stale response) và đối chiếu tức thời
 * trạng thái quan hệ bạn bè từ Room / FriendRepository.
 *
 * Phụ trách: Dev B (Friends & Search).
 */
public class SearchViewModel extends ViewModel {

    /** Trạng thái giao diện tổng thể của màn hình Tìm kiếm. */
    public enum SearchUiState {
        /** Chưa nhập đủ 2 ký tự — hiển thị hướng dẫn tìm kiếm. */
        IDLE_HINT,
        /** Đang gọi truy vấn Firestore. */
        LOADING,
        /** Có ít nhất 1 kết quả phù hợp. */
        RESULTS,
        /** Đã tìm kiếm xong nhưng không có người dùng phù hợp. */
        EMPTY_RESULT,
        /** Xảy ra lỗi (mạng / cấu hình Firebase / phân quyền). */
        ERROR,
        /** Tài khoản chưa xác minh Email — khóa tìm kiếm & gửi lời mời (FR-01.01 / FR-02.01). */
        EMAIL_NOT_VERIFIED
    }

    private final FriendRepository repository;
    private final Handler debounceHandler = new Handler(Looper.getMainLooper());
    private final AtomicLong requestSeq = new AtomicLong(0);

    private final MutableLiveData<List<UserSearchModel>> rawSearchResults =
            new MutableLiveData<>(Collections.emptyList());
    private final MediatorLiveData<List<UserSearchModel>> mergedSearchResults =
            new MediatorLiveData<>();
    private final MutableLiveData<SearchUiState> uiState =
            new MutableLiveData<>(SearchUiState.IDLE_HINT);
    private final MutableLiveData<Boolean> loading = new MutableLiveData<>(false);
    private final MutableLiveData<UiMessage> errorMessage = new MutableLiveData<>(null);
    private final MutableLiveData<UiMessage> feedbackMessage = new MutableLiveData<>(null);
    private final MutableLiveData<Set<String>> pendingActionUserIds =
            new MutableLiveData<>(Collections.emptySet());
    private final MutableLiveData<Boolean> emailVerified = new MutableLiveData<>(true);

    @Nullable
    private LiveData<List<FriendEntity>> relationshipsSource;
    @Nullable
    private Runnable pendingSearchRunnable;
    @NonNull
    private String lastSubmittedQuery = "";

    public SearchViewModel() {
        this(FriendRepository.getInstance());
    }

    public SearchViewModel(@NonNull FriendRepository repository) {
        this.repository = repository;
        this.mergedSearchResults.setValue(Collections.emptyList());
        this.mergedSearchResults.addSource(rawSearchResults, users -> combineResultsWithRelationships());
        attachRelationshipsSource();
        applyLocalEmailVerificationGate();
    }

    private void applyLocalEmailVerificationGate() {
        boolean verified = repository.getCurrentUserId() == null || repository.isCurrentUserEmailVerified();
        emailVerified.setValue(verified);
        if (!verified) {
            cancelPendingDebounce();
            requestSeq.incrementAndGet();
            loading.setValue(false);
            rawSearchResults.setValue(Collections.emptyList());
            uiState.setValue(SearchUiState.EMAIL_NOT_VERIFIED);
        } else if (uiState.getValue() == SearchUiState.EMAIL_NOT_VERIFIED) {
            uiState.setValue(SearchUiState.IDLE_HINT);
        }
    }

    /**
     * Đồng bộ lại trạng thái xác minh Email từ FirebaseAuth (gọi trong onResume của SearchActivity).
     */
    public void refreshEmailVerificationState() {
        applyLocalEmailVerificationGate();
        if (repository.getCurrentUserId() == null || repository.isCurrentUserEmailVerified()) {
            return;
        }
        repository.refreshEmailVerificationStatus(new FriendDataSource.ResultCallback<Boolean>() {
            @Override
            public void onSuccess(@Nullable Boolean verified) {
                boolean isVerified = Boolean.TRUE.equals(verified);
                emailVerified.postValue(isVerified);
                if (isVerified) {
                    if (uiState.getValue() == SearchUiState.EMAIL_NOT_VERIFIED) {
                        uiState.postValue(SearchUiState.IDLE_HINT);
                    }
                } else {
                    rawSearchResults.postValue(Collections.emptyList());
                    uiState.postValue(SearchUiState.EMAIL_NOT_VERIFIED);
                }
            }

            @Override
            public void onError(@NonNull Exception error) {
                // Giữ nguyên trạng thái hiện tại
            }
        });
    }

    public LiveData<Boolean> isEmailVerified() {
        return emailVerified;
    }

    private void attachRelationshipsSource() {
        String currentUid = repository.getCurrentUserId();
        if (currentUid == null || currentUid.isEmpty()) {
            return;
        }
        repository.startRealtimeSync(currentUid);
        relationshipsSource = repository.getAllRelationships(currentUid);
        mergedSearchResults.addSource(relationshipsSource, entities -> combineResultsWithRelationships());
    }

    private void combineResultsWithRelationships() {
        List<UserSearchModel> raw = rawSearchResults.getValue();
        if (raw == null || raw.isEmpty()) {
            mergedSearchResults.setValue(Collections.emptyList());
            return;
        }

        Map<String, String> statusByUserId = new HashMap<>();
        List<FriendEntity> relationships = relationshipsSource != null ? relationshipsSource.getValue() : null;
        if (relationships != null) {
            for (FriendEntity rel : relationships) {
                statusByUserId.put(rel.getFriendUserId(), rel.getStatus());
            }
        }

        List<UserSearchModel> merged = new ArrayList<>(raw.size());
        for (UserSearchModel user : raw) {
            String status = statusByUserId.get(user.getUid());
            if (status == null) {
                status = UserSearchModel.STATUS_NONE;
            }
            merged.add(user.withFriendshipStatus(status));
        }
        mergedSearchResults.setValue(merged);
    }

    // ── LiveData cho SearchActivity quan sát ────────────────────────────

    public LiveData<List<UserSearchModel>> getSearchResults() {
        return mergedSearchResults;
    }

    public LiveData<SearchUiState> getUiState() {
        return uiState;
    }

    public LiveData<Boolean> isLoading() {
        return loading;
    }

    public LiveData<UiMessage> getErrorMessage() {
        return errorMessage;
    }

    public LiveData<UiMessage> getFeedbackMessage() {
        return feedbackMessage;
    }

    public LiveData<Set<String>> getPendingActionUserIds() {
        return pendingActionUserIds;
    }

    public void consumeFeedbackMessage() {
        feedbackMessage.setValue(null);
    }

    // ── Tìm kiếm theo tiền tố với Debounce 300ms ────────────────────────

    /**
     * Gọi mỗi khi văn bản trong ô tìm kiếm thay đổi.
     * Hủy lệnh tìm cũ và trì hoãn 300ms trước khi gọi Firestore.
     */
    public void onSearchQueryChanged(@Nullable String rawQuery) {
        cancelPendingDebounce();

        if (!Boolean.TRUE.equals(emailVerified.getValue())) {
            requestSeq.incrementAndGet();
            loading.setValue(false);
            rawSearchResults.setValue(Collections.emptyList());
            uiState.setValue(SearchUiState.EMAIL_NOT_VERIFIED);
            return;
        }

        String trimmed = FriendshipMapper.normalizeDisplayNamePrefix(rawQuery);
        lastSubmittedQuery = trimmed;

        if (!FriendshipMapper.isValidSearchQuery(trimmed)) {
            // Tăng seq để hủy kết quả trễ (nếu có) từ truy vấn trước
            requestSeq.incrementAndGet();
            loading.setValue(false);
            errorMessage.setValue(null);
            rawSearchResults.setValue(Collections.emptyList());
            uiState.setValue(SearchUiState.IDLE_HINT);
            return;
        }

        pendingSearchRunnable = () -> executePrefixSearch(trimmed);
        debounceHandler.postDelayed(pendingSearchRunnable, FriendshipMapper.SEARCH_DEBOUNCE_MS);
    }

    /**
     * Thực thi tìm kiếm ngay lập tức (khi người dùng bấm nút Tìm trên bàn phím).
     */
    public void submitSearchImmediately(@Nullable String rawQuery) {
        cancelPendingDebounce();

        if (!Boolean.TRUE.equals(emailVerified.getValue())) {
            requestSeq.incrementAndGet();
            loading.setValue(false);
            rawSearchResults.setValue(Collections.emptyList());
            uiState.setValue(SearchUiState.EMAIL_NOT_VERIFIED);
            return;
        }

        String trimmed = FriendshipMapper.normalizeDisplayNamePrefix(rawQuery);
        lastSubmittedQuery = trimmed;

        if (!FriendshipMapper.isValidSearchQuery(trimmed)) {
            requestSeq.incrementAndGet();
            loading.setValue(false);
            errorMessage.setValue(null);
            rawSearchResults.setValue(Collections.emptyList());
            uiState.setValue(SearchUiState.IDLE_HINT);
            return;
        }

        executePrefixSearch(trimmed);
    }

    public void retryLastSearch() {
        if (!Boolean.TRUE.equals(emailVerified.getValue())) {
            refreshEmailVerificationState();
            return;
        }
        if (FriendshipMapper.isValidSearchQuery(lastSubmittedQuery)) {
            executePrefixSearch(lastSubmittedQuery);
        }
    }

    private void executePrefixSearch(@NonNull String trimmedQuery) {
        final long currentSeq = requestSeq.incrementAndGet();
        loading.setValue(true);
        errorMessage.setValue(null);
        uiState.setValue(SearchUiState.LOADING);

        String excludeUid = repository.getCurrentUserId();
        repository.searchUsersByPrefix(trimmedQuery, excludeUid, new FriendDataSource.ResultCallback<List<UserSearchModel>>() {
            @Override
            public void onSuccess(@Nullable List<UserSearchModel> data) {
                // Chống race condition: bỏ qua kết quả của truy vấn cũ hơn
                if (requestSeq.get() != currentSeq) {
                    return;
                }
                loading.postValue(false);
                List<UserSearchModel> safeList = data != null ? data : Collections.emptyList();
                rawSearchResults.postValue(safeList);
                uiState.postValue(safeList.isEmpty() ? SearchUiState.EMPTY_RESULT : SearchUiState.RESULTS);
            }

            @Override
            public void onError(@NonNull Exception error) {
                if (requestSeq.get() != currentSeq) {
                    return;
                }
                loading.postValue(false);
                rawSearchResults.postValue(Collections.emptyList());
                errorMessage.postValue(UiMessage.fromError(error, R.string.search_error_default));
                uiState.postValue(SearchUiState.ERROR);
            }
        });
    }

    // ── Hành động Kết bạn trực tiếp từ kết quả tìm kiếm ─────────────────

    public void sendFriendRequest(@NonNull UserSearchModel targetUser) {
        if (!Boolean.TRUE.equals(emailVerified.getValue())) {
            feedbackMessage.setValue(UiMessage.of(R.string.friends_error_email_not_verified));
            uiState.setValue(SearchUiState.EMAIL_NOT_VERIFIED);
            return;
        }
        if (isActionPending(targetUser.getUid())) {
            return;
        }
        markActionPending(targetUser.getUid(), true);
        repository.sendFriendRequest(targetUser, new FriendDataSource.ResultCallback<FriendEntity>() {
            @Override
            public void onSuccess(@Nullable FriendEntity entity) {
                markActionPending(targetUser.getUid(), false);
                if (entity != null && entity.isAccepted()) {
                    feedbackMessage.postValue(UiMessage.of(
                            R.string.friends_feedback_now_friends, targetUser.getDisplayName()));
                } else {
                    feedbackMessage.postValue(UiMessage.of(
                            R.string.friends_feedback_request_sent, targetUser.getDisplayName()));
                }
            }

            @Override
            public void onError(@NonNull Exception error) {
                markActionPending(targetUser.getUid(), false);
                feedbackMessage.postValue(UiMessage.fromError(
                        error, R.string.friends_error_send_request));
            }
        });
    }

    public void cancelFriendRequest(@NonNull UserSearchModel targetUser) {
        if (isActionPending(targetUser.getUid())) {
            return;
        }
        markActionPending(targetUser.getUid(), true);
        repository.declineOrCancelRequest(targetUser.getUid(), new FriendDataSource.ResultCallback<Void>() {
            @Override
            public void onSuccess(@Nullable Void data) {
                markActionPending(targetUser.getUid(), false);
                feedbackMessage.postValue(UiMessage.of(
                        R.string.friends_feedback_request_canceled, targetUser.getDisplayName()));
            }

            @Override
            public void onError(@NonNull Exception error) {
                markActionPending(targetUser.getUid(), false);
                feedbackMessage.postValue(UiMessage.fromError(
                        error, R.string.friends_error_cancel_request));
            }
        });
    }

    public void acceptFriendRequest(@NonNull UserSearchModel requesterUser) {
        if (isActionPending(requesterUser.getUid())) {
            return;
        }
        markActionPending(requesterUser.getUid(), true);
        repository.acceptFriendRequest(requesterUser.getUid(), new FriendDataSource.ResultCallback<Void>() {
            @Override
            public void onSuccess(@Nullable Void data) {
                markActionPending(requesterUser.getUid(), false);
                feedbackMessage.postValue(UiMessage.of(
                        R.string.friends_feedback_request_accepted, requesterUser.getDisplayName()));
            }

            @Override
            public void onError(@NonNull Exception error) {
                markActionPending(requesterUser.getUid(), false);
                feedbackMessage.postValue(UiMessage.fromError(
                        error, R.string.friends_error_accept_request));
            }
        });
    }

    private boolean isActionPending(@NonNull String uid) {
        Set<String> current = pendingActionUserIds.getValue();
        return current != null && current.contains(uid);
    }

    private void markActionPending(@NonNull String uid, boolean pending) {
        Set<String> current = pendingActionUserIds.getValue();
        Set<String> updated = current != null ? new HashSet<>(current) : new HashSet<>();
        if (pending) {
            updated.add(uid);
        } else {
            updated.remove(uid);
        }
        pendingActionUserIds.postValue(updated);
    }

    private void cancelPendingDebounce() {
        if (pendingSearchRunnable != null) {
            debounceHandler.removeCallbacks(pendingSearchRunnable);
            pendingSearchRunnable = null;
        }
    }

    @Override
    protected void onCleared() {
        super.onCleared();
        debounceHandler.removeCallbacksAndMessages(null);
    }
}
