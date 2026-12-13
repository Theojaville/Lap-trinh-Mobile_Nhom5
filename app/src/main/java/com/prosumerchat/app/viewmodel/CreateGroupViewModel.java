package com.prosumerchat.app.viewmodel;

import android.app.Application;
import android.net.Uri;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import com.prosumerchat.app.R;
import com.prosumerchat.app.data.local.room.ChatEntity;
import com.prosumerchat.app.data.local.room.FriendEntity;
import com.prosumerchat.app.data.remote.firebase.FriendDataSource;
import com.prosumerchat.app.data.remote.firebase.GroupRbacPolicy;
import com.prosumerchat.app.data.repository.FriendRepository;
import com.prosumerchat.app.data.repository.GroupRepository;

import java.util.Collections;
import java.util.List;

/**
 * CreateGroupViewModel — Quản lý tạo nhóm chat mới từ danh bạ bạn bè (FR-04.01).
 */
public class CreateGroupViewModel extends AndroidViewModel {

    private final FriendRepository friendRepository;
    private final GroupRepository groupRepository;

    private final MutableLiveData<Boolean> loading = new MutableLiveData<>(false);
    private final MutableLiveData<UiMessage> feedbackMessage = new MutableLiveData<>(null);
    private final MutableLiveData<ChatEntity> createdGroup = new MutableLiveData<>(null);

    public CreateGroupViewModel(@NonNull Application application) {
        super(application);
        this.friendRepository = FriendRepository.getInstance();
        this.groupRepository = GroupRepository.getInstance(application);
    }

    public LiveData<List<FriendEntity>> getAcceptedFriends() {
        String uid = friendRepository.getCurrentUserId();
        if (uid == null) {
            return new MutableLiveData<>(Collections.emptyList());
        }
        friendRepository.startRealtimeSync(uid);
        return friendRepository.getAcceptedFriends(uid);
    }

    public LiveData<Boolean> isLoading() {
        return loading;
    }

    public LiveData<UiMessage> getFeedbackMessage() {
        return feedbackMessage;
    }

    public LiveData<ChatEntity> getCreatedGroup() {
        return createdGroup;
    }

    public void consumeFeedback() {
        feedbackMessage.setValue(null);
    }

    public void createGroup(@Nullable String rawTitle, @NonNull List<String> selectedUids) {
        createGroup(rawTitle, null, selectedUids);
    }

    public void createGroup(
            @Nullable String rawTitle,
            @Nullable Uri avatarUri,
            @NonNull List<String> selectedUids
    ) {
        if (!GroupRbacPolicy.isValidGroupTitle(rawTitle)) {
            feedbackMessage.setValue(UiMessage.of(R.string.group_error_empty_title));
            return;
        }
        if (selectedUids.size() < GroupRbacPolicy.MIN_OTHER_MEMBERS_FOR_CREATE) {
            feedbackMessage.setValue(UiMessage.of(R.string.group_error_min_members));
            return;
        }
        if (Boolean.TRUE.equals(loading.getValue())) {
            return;
        }
        loading.setValue(true);
        groupRepository.createGroupChat(
                rawTitle != null ? rawTitle : "",
                avatarUri,
                selectedUids,
                new FriendDataSource.ResultCallback<ChatEntity>() {
                    @Override
                    public void onSuccess(@Nullable ChatEntity data) {
                        loading.postValue(false);
                        createdGroup.postValue(data);
                    }

                    @Override
                    public void onError(@NonNull Exception error) {
                        loading.postValue(false);
                        feedbackMessage.postValue(UiMessage.fromError(error, R.string.group_error_create));
                    }
                });
    }
}
