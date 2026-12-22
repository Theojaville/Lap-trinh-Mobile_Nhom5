package com.prosumerchat.app.viewmodel;

import android.app.Application;
import android.net.Uri;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.Transformations;

import com.google.firebase.firestore.ListenerRegistration;
import com.prosumerchat.app.R;
import com.prosumerchat.app.data.local.room.ChatEntity;
import com.prosumerchat.app.data.local.room.ChatMemberEntity;
import com.prosumerchat.app.data.local.room.FriendEntity;
import com.prosumerchat.app.data.remote.firebase.FriendDataSource;
import com.prosumerchat.app.data.remote.firebase.GroupRbacPolicy;
import com.prosumerchat.app.data.repository.FriendRepository;
import com.prosumerchat.app.data.repository.GroupRepository;

import java.util.Collections;
import java.util.List;

/**
 * GroupInfoViewModel — Quản trị nhóm chat & phân quyền RBAC (FR-04.01, FR-04.02).
 */
public class GroupInfoViewModel extends AndroidViewModel {

    private final GroupRepository groupRepository;
    private final FriendRepository friendRepository;

    private final MutableLiveData<String> chatIdLiveData = new MutableLiveData<>();
    private final LiveData<ChatEntity> chatInfo;
    private final LiveData<List<ChatMemberEntity>> members;
    private final LiveData<String> currentUserRole;

    private final MutableLiveData<Boolean> loading = new MutableLiveData<>(false);
    private final MutableLiveData<UiMessage> feedbackMessage = new MutableLiveData<>(null);
    private final MutableLiveData<Boolean> leftGroupEvent = new MutableLiveData<>(false);

    @Nullable
    private ListenerRegistration groupSyncRegistration;

    public GroupInfoViewModel(@NonNull Application application) {
        super(application);
        this.groupRepository = GroupRepository.getInstance(application);
        this.friendRepository = FriendRepository.getInstance();

        this.chatInfo = Transformations.switchMap(chatIdLiveData, id ->
                id != null ? groupRepository.observeChat(id) : new MutableLiveData<>(null));
        this.members = Transformations.switchMap(chatIdLiveData, id ->
                id != null ? groupRepository.observeMembers(id) : new MutableLiveData<>(Collections.emptyList()));
        this.currentUserRole = Transformations.switchMap(chatIdLiveData, id ->
                id != null ? groupRepository.observeCurrentUserRole(id) : new MutableLiveData<>(ChatMemberEntity.ROLE_MEMBER));
    }

    public void init(@NonNull String chatId) {
        if (chatId.equals(chatIdLiveData.getValue()) && groupSyncRegistration != null) {
            return;
        }
        if (groupSyncRegistration != null) {
            groupSyncRegistration.remove();
        }
        chatIdLiveData.setValue(chatId);
        groupSyncRegistration = groupRepository.startGroupSync(chatId);
    }

    @Nullable
    public String getCurrentUserId() {
        return groupRepository.getCurrentUserId();
    }

    public LiveData<ChatEntity> getChatInfo() {
        return chatInfo;
    }

    public LiveData<List<ChatMemberEntity>> getMembers() {
        return members;
    }

    public LiveData<String> getCurrentUserRole() {
        return currentUserRole;
    }

    public LiveData<List<FriendEntity>> getAcceptedFriends() {
        String uid = friendRepository.getCurrentUserId();
        if (uid == null) {
            return new MutableLiveData<>(Collections.emptyList());
        }
        return friendRepository.getAcceptedFriends(uid);
    }

    public LiveData<Boolean> isLoading() {
        return loading;
    }

    public LiveData<UiMessage> getFeedbackMessage() {
        return feedbackMessage;
    }

    public LiveData<Boolean> getLeftGroupEvent() {
        return leftGroupEvent;
    }

    public void consumeFeedback() {
        feedbackMessage.setValue(null);
    }

    public void updateGroupTitle(@NonNull String newTitle) {
        String chatId = chatIdLiveData.getValue();
        if (chatId == null) return;
        loading.setValue(true);
        groupRepository.updateGroupTitle(chatId, newTitle, simpleCallback(R.string.group_feedback_title_updated));
    }

    public void updateGroupAvatar(@NonNull Uri avatarUri) {
        String chatId = chatIdLiveData.getValue();
        if (chatId == null || !GroupRbacPolicy.canEditGroupInfo(currentUserRole.getValue())) return;
        loading.setValue(true);
        groupRepository.updateGroupAvatar(chatId, avatarUri, new FriendDataSource.ResultCallback<String>() {
            @Override
            public void onSuccess(@Nullable String data) {
                loading.postValue(false);
                feedbackMessage.postValue(UiMessage.of(R.string.group_feedback_avatar_updated));
            }

            @Override
            public void onError(@NonNull Exception error) {
                loading.postValue(false);
                feedbackMessage.postValue(UiMessage.fromError(error, R.string.group_error_avatar_upload));
            }
        });
    }

    /**
     * FR-04.01: OWNER giải tán nhóm vĩnh viễn.
     */
    public void disbandGroup() {
        String chatId = chatIdLiveData.getValue();
        if (chatId == null) return;
        String myRole = currentUserRole.getValue();
        if (!GroupRbacPolicy.canDisbandGroup(myRole)) {
            feedbackMessage.setValue(UiMessage.of(R.string.friends_error_not_authorized));
            return;
        }
        loading.setValue(true);
        groupRepository.leaveOrDisbandGroup(chatId, true, new FriendDataSource.ResultCallback<Void>() {
            @Override
            public void onSuccess(@Nullable Void data) {
                loading.postValue(false);
                leftGroupEvent.postValue(true);
            }

            @Override
            public void onError(@NonNull Exception error) {
                loading.postValue(false);
                feedbackMessage.postValue(UiMessage.fromError(error, R.string.error_generic));
            }
        });
    }

    public void setAnnouncementOnly(boolean enabled) {
        String chatId = chatIdLiveData.getValue();
        if (chatId == null) return;
        loading.setValue(true);
        groupRepository.setAnnouncementOnly(chatId, enabled,
                simpleCallback(enabled ? R.string.group_feedback_announcement_on : R.string.group_feedback_announcement_off));
    }

    public void setGroupSecureMode(boolean enabled) {
        String chatId = chatIdLiveData.getValue();
        if (chatId == null || !GroupRbacPolicy.canToggleSecureGroup(currentUserRole.getValue())) return;
        loading.setValue(true);
        groupRepository.setGroupSecureMode(chatId, enabled,
                simpleCallback(enabled ? R.string.group_feedback_secure_on : R.string.group_feedback_secure_off));
    }

    public void setGroupAdminOnlyTasks(boolean enabled) {
        String chatId = chatIdLiveData.getValue();
        if (chatId == null || !GroupRbacPolicy.canToggleAdminOnlyTasks(currentUserRole.getValue())) return;
        loading.setValue(true);
        groupRepository.setGroupAdminOnlyTasks(chatId, enabled,
                simpleCallback(enabled ? R.string.group_feedback_admin_only_tasks_on : R.string.group_feedback_admin_only_tasks_off));
    }

    public void setGroupNoForward(boolean enabled) {
        String chatId = chatIdLiveData.getValue();
        if (chatId == null || !GroupRbacPolicy.canToggleNoForward(currentUserRole.getValue())) return;
        loading.setValue(true);
        groupRepository.setGroupNoForward(chatId, enabled,
                simpleCallback(enabled ? R.string.group_feedback_no_forward_on : R.string.group_feedback_no_forward_off));
    }

    public void addMembers(@NonNull List<String> newMemberUids) {
        String chatId = chatIdLiveData.getValue();
        if (chatId == null || newMemberUids.isEmpty()) return;
        loading.setValue(true);
        groupRepository.addMembers(chatId, newMemberUids, simpleCallback(R.string.group_feedback_members_added));
    }

    public void removeMember(@NonNull ChatMemberEntity member) {
        String chatId = chatIdLiveData.getValue();
        if (chatId == null) return;
        loading.setValue(true);
        groupRepository.removeMember(chatId, member.getUserId(), simpleCallback(R.string.group_feedback_member_removed));
    }

    public void toggleModerator(@NonNull ChatMemberEntity member) {
        String chatId = chatIdLiveData.getValue();
        if (chatId == null) return;
        boolean currentlyMod = ChatMemberEntity.ROLE_MODERATOR.equals(member.getRole());
        String targetRole = currentlyMod ? ChatMemberEntity.ROLE_MEMBER : ChatMemberEntity.ROLE_MODERATOR;
        loading.setValue(true);
        groupRepository.updateMemberRole(chatId, member.getUserId(), targetRole,
                simpleCallback(currentlyMod ? R.string.group_feedback_demoted : R.string.group_feedback_promoted));
    }

    public void transferOwnership(@NonNull ChatMemberEntity newOwner) {
        String chatId = chatIdLiveData.getValue();
        if (chatId == null) return;
        loading.setValue(true);
        groupRepository.transferOwnership(chatId, newOwner.getUserId(),
                simpleCallback(R.string.group_feedback_ownership_transferred));
    }

    public void leaveOrDisbandGroup() {
        String chatId = chatIdLiveData.getValue();
        if (chatId == null) return;
        List<ChatMemberEntity> currentMembers = members.getValue();
        int count = currentMembers != null ? currentMembers.size() : 1;
        String myRole = currentUserRole.getValue();
        if (!GroupRbacPolicy.canLeaveGroupDirectly(myRole, count)) {
            feedbackMessage.setValue(UiMessage.of(R.string.group_error_owner_must_transfer));
            return;
        }
        boolean disband = GroupRbacPolicy.isOwner(myRole) && count <= 1;
        loading.setValue(true);
        groupRepository.leaveOrDisbandGroup(chatId, disband, new FriendDataSource.ResultCallback<Void>() {
            @Override
            public void onSuccess(@Nullable Void data) {
                loading.postValue(false);
                leftGroupEvent.postValue(true);
            }

            @Override
            public void onError(@NonNull Exception error) {
                loading.postValue(false);
                feedbackMessage.postValue(UiMessage.fromError(error, R.string.error_generic));
            }
        });
    }

    private FriendDataSource.ResultCallback<Void> simpleCallback(int successResId) {
        return new FriendDataSource.ResultCallback<Void>() {
            @Override
            public void onSuccess(@Nullable Void data) {
                loading.postValue(false);
                feedbackMessage.postValue(UiMessage.of(successResId));
            }

            @Override
            public void onError(@NonNull Exception error) {
                loading.postValue(false);
                feedbackMessage.postValue(UiMessage.fromError(error, R.string.error_generic));
            }
        };
    }

    @Override
    protected void onCleared() {
        super.onCleared();
        if (groupSyncRegistration != null) {
            groupSyncRegistration.remove();
            groupSyncRegistration = null;
        }
    }
}
