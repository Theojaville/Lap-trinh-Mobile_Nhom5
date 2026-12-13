package com.prosumerchat.app.viewmodel;

import android.app.Application;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.Transformations;

import com.prosumerchat.app.R;
import com.prosumerchat.app.data.local.room.ChatEntity;
import com.prosumerchat.app.data.local.room.FriendEntity;
import com.prosumerchat.app.data.remote.firebase.FriendDataSource;
import com.prosumerchat.app.data.remote.firebase.PresenceModel;
import com.prosumerchat.app.data.remote.firebase.PublicProfileModel;
import com.prosumerchat.app.data.remote.firebase.PublicProfilePolicy;
import com.prosumerchat.app.data.repository.ChatRepository;
import com.prosumerchat.app.data.repository.PublicProfileRepository;

import java.util.Collections;

/**
 * PublicProfileViewModel — Quản lý trạng thái cho PublicProfileActivity (FR-02.03).
 *
 * Phụ trách: Dev B (Friends & Search).
 */
public class PublicProfileViewModel extends AndroidViewModel {

    private final PublicProfileRepository repository;
    private final ChatRepository chatRepository;

    private final MutableLiveData<String> targetUidLiveData = new MutableLiveData<>();
    private final MutableLiveData<PublicProfileModel> profileLiveData = new MutableLiveData<>();
    private final MutableLiveData<Boolean> loadingLiveData = new MutableLiveData<>(false);
    private final MutableLiveData<UiMessage> feedbackMessageLiveData = new MutableLiveData<>(null);
    private final MutableLiveData<Boolean> blockedEventLiveData = new MutableLiveData<>(false);
    private final MutableLiveData<ChatEntity> openChatEventLiveData = new MutableLiveData<>(null);
    private final LiveData<PresenceModel> presenceLiveData;
    private final LiveData<String> currentUserLastSeenPrivacyLiveData;

    public PublicProfileViewModel(@NonNull Application application) {
        super(application);
        this.repository = PublicProfileRepository.getInstance(application);
        this.chatRepository = ChatRepository.getInstance(application);
        this.currentUserLastSeenPrivacyLiveData = repository.observeCurrentUserLastSeenPrivacy();
        this.presenceLiveData = Transformations.switchMap(targetUidLiveData, uid -> {
            if (uid == null || uid.trim().isEmpty()) {
                return new MutableLiveData<>(null);
            }
            return repository.observeUserPresence(uid);
        });
    }

    public LiveData<PublicProfileModel> getProfile() {
        return profileLiveData;
    }

    public LiveData<PresenceModel> getPresence() {
        return presenceLiveData;
    }

    public LiveData<String> getCurrentUserLastSeenPrivacy() {
        return currentUserLastSeenPrivacyLiveData;
    }

    public LiveData<ChatEntity> getOpenChatEvent() {
        return openChatEventLiveData;
    }

    public void consumeOpenChatEvent() {
        openChatEventLiveData.setValue(null);
    }

    /**
     * FR-02.02 / FR-02.03: Kiểm tra trạng thái bạn bè và tạo/mở phòng chat 1-1 thật (/chats/{minUid_maxUid}).
     */
    public void openDirectChat() {
        PublicProfileModel current = profileLiveData.getValue();
        if (current == null || Boolean.TRUE.equals(loadingLiveData.getValue())) {
            return;
        }
        String resolvedTitle = PublicProfilePolicy.resolvePrimaryTitle(
                current.getDisplayName(),
                current.getNickname(),
                current.getUsername(),
                current.getUid()
        );
        loadingLiveData.setValue(true);
        chatRepository.openOrCreateDirectChat(
                current.getUid(),
                resolvedTitle,
                current.getAvatarUrl(),
                new FriendDataSource.ResultCallback<ChatEntity>() {
                    @Override
                    public void onSuccess(@Nullable ChatEntity chat) {
                        loadingLiveData.postValue(false);
                        if (chat != null) {
                            openChatEventLiveData.postValue(chat);
                        }
                    }

                    @Override
                    public void onError(@NonNull Exception error) {
                        loadingLiveData.postValue(false);
                        feedbackMessageLiveData.postValue(
                                UiMessage.fromError(error, R.string.public_profile_message_friends_only)
                        );
                    }
                }
        );
    }

    public LiveData<Boolean> getLoading() {
        return loadingLiveData;
    }

    public LiveData<UiMessage> getFeedbackMessage() {
        return feedbackMessageLiveData;
    }

    public LiveData<Boolean> getBlockedEvent() {
        return blockedEventLiveData;
    }

    public void clearFeedbackMessage() {
        feedbackMessageLiveData.setValue(null);
    }

    @Nullable
    public String getCurrentUserId() {
        return repository.getCurrentUserId();
    }

    /**
     * Tải hồ sơ người dùng; hiển thị trước dữ liệu fallback để tránh màn hình trống khi mở.
     */
    public void loadProfile(
            @NonNull String targetUid,
            @Nullable String fallbackDisplayName,
            @Nullable String fallbackAvatarUrl,
            @Nullable String fallbackBio
    ) {
        targetUidLiveData.setValue(targetUid);

        // Hiển thị dữ liệu fallback tức thì (kèm biệt danh local nếu đã lưu)
        if (profileLiveData.getValue() == null) {
            String initialName = (fallbackDisplayName != null && !fallbackDisplayName.trim().isEmpty())
                    ? fallbackDisplayName.trim()
                    : targetUid;
            profileLiveData.setValue(new PublicProfileModel(
                    targetUid,
                    null,
                    initialName,
                    repository.getLocalNickname(targetUid),
                    null,
                    fallbackAvatarUrl,
                    fallbackBio,
                    PublicProfileModel.PRIVACY_EVERYONE,
                    PublicProfileModel.PRIVACY_EVERYONE,
                    PublicProfileModel.RELATION_NONE,
                    Collections.emptyList()
            ));
        }

        loadingLiveData.setValue(true);
        repository.loadPublicProfile(
                targetUid,
                fallbackDisplayName,
                fallbackAvatarUrl,
                fallbackBio,
                new FriendDataSource.ResultCallback<PublicProfileModel>() {
                    @Override
                    public void onSuccess(@Nullable PublicProfileModel data) {
                        loadingLiveData.postValue(false);
                        if (data != null) {
                            profileLiveData.postValue(data);
                        }
                    }

                    @Override
                    public void onError(@NonNull Exception error) {
                        loadingLiveData.postValue(false);
                        feedbackMessageLiveData.postValue(
                                UiMessage.fromError(error, R.string.public_profile_error_load)
                        );
                    }
                }
        );
    }

    public void saveNickname(@Nullable String rawNickname) {
        PublicProfileModel current = profileLiveData.getValue();
        if (current == null) {
            return;
        }
        String normalized = PublicProfilePolicy.normalizeNickname(rawNickname);
        // Cập nhật UI ngay (Optimistic)
        profileLiveData.setValue(current.withNickname(normalized.isEmpty() ? null : normalized));

        repository.saveNickname(current.getUid(), normalized, new FriendDataSource.ResultCallback<String>() {
            @Override
            public void onSuccess(@Nullable String saved) {
                if (saved == null || saved.isEmpty()) {
                    feedbackMessageLiveData.postValue(UiMessage.of(R.string.public_profile_feedback_nickname_cleared));
                } else {
                    feedbackMessageLiveData.postValue(UiMessage.of(R.string.public_profile_feedback_nickname_saved, saved));
                }
            }

            @Override
            public void onError(@NonNull Exception error) {
                feedbackMessageLiveData.postValue(
                        UiMessage.fromError(error, R.string.public_profile_error_save_nickname)
                );
            }
        });
    }

    public void sendFriendRequest() {
        PublicProfileModel current = profileLiveData.getValue();
        if (current == null || Boolean.TRUE.equals(loadingLiveData.getValue())) {
            return;
        }
        loadingLiveData.setValue(true);
        repository.sendFriendRequest(current, new FriendDataSource.ResultCallback<FriendEntity>() {
            @Override
            public void onSuccess(@Nullable FriendEntity entity) {
                loadingLiveData.postValue(false);
                if (entity != null && entity.isAccepted()) {
                    profileLiveData.postValue(current.withRelationStatus(PublicProfileModel.RELATION_ACCEPTED));
                    feedbackMessageLiveData.postValue(
                            UiMessage.of(R.string.friends_feedback_now_friends, current.getDisplayName())
                    );
                } else {
                    profileLiveData.postValue(current.withRelationStatus(PublicProfileModel.RELATION_PENDING_OUT));
                    feedbackMessageLiveData.postValue(
                            UiMessage.of(R.string.friends_feedback_request_sent, current.getDisplayName())
                    );
                }
            }

            @Override
            public void onError(@NonNull Exception error) {
                loadingLiveData.postValue(false);
                feedbackMessageLiveData.postValue(
                        UiMessage.fromError(error, R.string.friends_error_send_request)
                );
            }
        });
    }

    public void acceptFriendRequest() {
        PublicProfileModel current = profileLiveData.getValue();
        if (current == null || Boolean.TRUE.equals(loadingLiveData.getValue())) {
            return;
        }
        loadingLiveData.setValue(true);
        repository.acceptFriendRequest(current.getUid(), new FriendDataSource.ResultCallback<Void>() {
            @Override
            public void onSuccess(@Nullable Void data) {
                loadingLiveData.postValue(false);
                profileLiveData.postValue(current.withRelationStatus(PublicProfileModel.RELATION_ACCEPTED));
                feedbackMessageLiveData.postValue(
                        UiMessage.of(R.string.friends_feedback_request_accepted, current.getDisplayName())
                );
            }

            @Override
            public void onError(@NonNull Exception error) {
                loadingLiveData.postValue(false);
                feedbackMessageLiveData.postValue(
                        UiMessage.fromError(error, R.string.friends_error_accept_request)
                );
            }
        });
    }

    public void cancelFriendRequest() {
        PublicProfileModel current = profileLiveData.getValue();
        if (current == null || Boolean.TRUE.equals(loadingLiveData.getValue())) {
            return;
        }
        loadingLiveData.setValue(true);
        repository.cancelOrDeclineFriendRequest(current.getUid(), new FriendDataSource.ResultCallback<Void>() {
            @Override
            public void onSuccess(@Nullable Void data) {
                loadingLiveData.postValue(false);
                profileLiveData.postValue(current.withRelationStatus(PublicProfileModel.RELATION_NONE));
                feedbackMessageLiveData.postValue(
                        UiMessage.of(R.string.friends_feedback_request_canceled, current.getDisplayName())
                );
            }

            @Override
            public void onError(@NonNull Exception error) {
                loadingLiveData.postValue(false);
                feedbackMessageLiveData.postValue(
                        UiMessage.fromError(error, R.string.friends_error_cancel_request)
                );
            }
        });
    }

    public void blockUser() {
        PublicProfileModel current = profileLiveData.getValue();
        if (current == null) {
            return;
        }
        loadingLiveData.setValue(true);
        repository.blockUser(current, new FriendDataSource.ResultCallback<Void>() {
            @Override
            public void onSuccess(@Nullable Void data) {
                loadingLiveData.postValue(false);
                profileLiveData.postValue(current.withRelationStatus(PublicProfileModel.RELATION_BLOCKED));
                feedbackMessageLiveData.postValue(
                        UiMessage.of(R.string.friends_feedback_blocked, current.getDisplayName())
                );
                blockedEventLiveData.postValue(true);
            }

            @Override
            public void onError(@NonNull Exception error) {
                loadingLiveData.postValue(false);
                feedbackMessageLiveData.postValue(
                        UiMessage.fromError(error, R.string.friends_error_block)
                );
            }
        });
    }

    public void reportUser(@NonNull String reason, @Nullable String details) {
        PublicProfileModel current = profileLiveData.getValue();
        if (current == null) {
            return;
        }
        loadingLiveData.setValue(true);
        repository.reportUser(current.getUid(), reason, details, new FriendDataSource.ResultCallback<Void>() {
            @Override
            public void onSuccess(@Nullable Void data) {
                loadingLiveData.postValue(false);
                feedbackMessageLiveData.postValue(UiMessage.of(R.string.public_profile_feedback_reported));
            }

            @Override
            public void onError(@NonNull Exception error) {
                loadingLiveData.postValue(false);
                feedbackMessageLiveData.postValue(
                        UiMessage.fromError(error, R.string.public_profile_error_report)
                );
            }
        });
    }
}
