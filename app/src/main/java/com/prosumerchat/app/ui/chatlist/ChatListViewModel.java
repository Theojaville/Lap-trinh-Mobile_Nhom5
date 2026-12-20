package com.prosumerchat.app.ui.chatlist;

import android.app.Application;

import androidx.annotation.ColorInt;
import androidx.annotation.NonNull;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MediatorLiveData;
import androidx.lifecycle.MutableLiveData;

import com.prosumerchat.app.data.local.room.ChatEntity;
import com.prosumerchat.app.data.local.room.ChatTagCrossRef;
import com.prosumerchat.app.data.local.room.ChatTagEntity;
import com.prosumerchat.app.data.local.room.FriendEntity;
import com.prosumerchat.app.data.local.room.MessageEntity;
import com.prosumerchat.app.data.remote.firebase.PresenceModel;
import com.prosumerchat.app.data.remote.firebase.PublicProfileModel;
import com.prosumerchat.app.data.remote.firebase.PublicProfilePolicy;
import com.prosumerchat.app.data.repository.ChatRepository;
import com.prosumerchat.app.data.repository.ChatTagRepository;
import com.prosumerchat.app.data.repository.FriendRepository;
import com.prosumerchat.app.data.repository.PresenceRepository;
import com.prosumerchat.app.data.repository.PublicProfileRepository;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * ChatListViewModel — ViewModel cho màn hình danh sách hội thoại:
 * - Quan sát hội thoại đang hoạt động & hội thoại đã ẩn từ Room DB (ChatRepository).
 * - Quản lý nhãn (ChatTagEntity) & liên kết many-to-many (ChatTagCrossRef) qua ChatTagRepository.
 * - Hỗ trợ lọc theo 1/nhiều nhãn, xem danh sách cuộc trò chuyện đã ẩn, và thao tác đơn lẻ/hàng loạt.
 */
public class ChatListViewModel extends AndroidViewModel {

    private final ChatRepository chatRepository;
    private final ChatTagRepository tagRepository;
    private final PresenceRepository presenceRepository;
    private final PublicProfileRepository publicProfileRepository;
    private final FriendRepository friendRepository;

    private final LiveData<List<ChatEntity>> allActiveChats;
    private final LiveData<List<ChatEntity>> archivedChats;
    private final LiveData<List<ChatTagEntity>> allTags;
    private final LiveData<List<ChatTagCrossRef>> allCrossRefs;

    public static final int FILTER_ALL = 0;
    public static final int FILTER_UNREAD = 1;
    public static final int FILTER_GROUPS = 2;

    private final MutableLiveData<Boolean> showingHiddenChats = new MutableLiveData<>(false);
    private final MutableLiveData<Integer> filterMode = new MutableLiveData<>(FILTER_ALL);
    private final MutableLiveData<String> searchQuery = new MutableLiveData<>("");
    private final MutableLiveData<Set<String>> selectedFilterTagIds =
            new MutableLiveData<>(Collections.emptySet());
    private final MediatorLiveData<Integer> hiddenChatCount = new MediatorLiveData<>();
    private final MediatorLiveData<Integer> unreadChatCount = new MediatorLiveData<>();
    private final MediatorLiveData<Map<String, List<ChatTagEntity>>> chatTagsMap =
            new MediatorLiveData<>();
    private final MediatorLiveData<List<ChatEntity>> filteredChats =
            new MediatorLiveData<>();
    private final MediatorLiveData<Map<String, Boolean>> chatOnlineMap =
            new MediatorLiveData<>();

    @NonNull
    private List<ChatEntity> rawActiveChats = Collections.emptyList();
    @NonNull
    private List<ChatEntity> rawArchivedChats = Collections.emptyList();
    @NonNull
    private List<ChatTagEntity> latestTags = Collections.emptyList();
    @NonNull
    private List<ChatTagCrossRef> latestCrossRefs = Collections.emptyList();
    @NonNull
    private Map<String, Set<String>> chatIdToTagIds = Collections.emptyMap();
    @NonNull
    private List<ChatEntity> latestVisibleChats = Collections.emptyList();
    @NonNull
    private Map<String, PresenceModel> latestPresenceMap = Collections.emptyMap();
    @NonNull
    private Map<String, String> latestPrivacyMap = Collections.emptyMap();
    @NonNull
    private String myLastSeenPrivacy = PublicProfileModel.PRIVACY_EVERYONE;
    @NonNull
    private Set<String> acceptedFriendUids = Collections.emptySet();
    private boolean presenceObservingActive = false;

    public ChatListViewModel(@NonNull Application application) {
        super(application);
        this.chatRepository = ChatRepository.getInstance(application);
        this.tagRepository = ChatTagRepository.getInstance(application);
        this.presenceRepository = PresenceRepository.getInstance();
        this.publicProfileRepository = PublicProfileRepository.getInstance(application);
        this.friendRepository = FriendRepository.getInstance();

        this.allActiveChats = chatRepository.getAllActiveChats();
        this.archivedChats = chatRepository.getArchivedChats();
        this.allTags = tagRepository.observeAllTags();
        this.allCrossRefs = tagRepository.observeAllCrossRefs();

        // 0. Đếm số lượng cuộc trò chuyện đã ẩn
        this.hiddenChatCount.setValue(0);
        this.hiddenChatCount.addSource(archivedChats, list -> {
            rawArchivedChats = list != null ? list : Collections.emptyList();
            hiddenChatCount.setValue(rawArchivedChats.size());
            if (Boolean.TRUE.equals(showingHiddenChats.getValue())) {
                recomputeFilteredChats();
            }
        });

        // 1. Xây dựng map chatId -> List<ChatTagEntity> & tự dọn filter tag nếu tag bị xóa
        this.chatTagsMap.setValue(Collections.emptyMap());
        this.chatTagsMap.addSource(allTags, tags -> {
            latestTags = tags != null ? tags : Collections.emptyList();
            pruneDeletedFilterTags();
            recomputeChatTagsAndFilter();
        });
        this.chatTagsMap.addSource(allCrossRefs, refs -> {
            latestCrossRefs = refs != null ? refs : Collections.emptyList();
            recomputeChatTagsAndFilter();
        });

        // 2. Lọc danh sách hội thoại theo chế độ xem (chính / đã ẩn), filter pill (All/Unread/Groups), search query, và tập tag đang chọn
        this.unreadChatCount.setValue(0);
        this.unreadChatCount.addSource(allActiveChats, list -> {
            int count = 0;
            if (list != null) {
                for (ChatEntity c : list) {
                    if (c.getUnreadCount() > 0) {
                        count++;
                    }
                }
            }
            unreadChatCount.setValue(count);
        });

        this.filteredChats.setValue(Collections.emptyList());
        this.filteredChats.addSource(allActiveChats, list -> {
            rawActiveChats = list != null ? list : Collections.emptyList();
            recomputeFilteredChats();
        });
        this.filteredChats.addSource(showingHiddenChats, ignored -> recomputeFilteredChats());
        this.filteredChats.addSource(filterMode, ignored -> recomputeFilteredChats());
        this.filteredChats.addSource(searchQuery, ignored -> recomputeFilteredChats());
        this.filteredChats.addSource(selectedFilterTagIds, ids -> recomputeFilteredChats());
        this.filteredChats.addSource(chatTagsMap, ignored -> recomputeFilteredChats());

        // 3. Quan sát chấm xanh Online
        this.chatOnlineMap.setValue(Collections.emptyMap());
        this.chatOnlineMap.addSource(filteredChats, list -> {
            latestVisibleChats = list != null ? list : Collections.emptyList();
            if (presenceObservingActive) {
                syncWatchedDirectPeers();
            }
            recomputeOnlineMap();
        });
        this.chatOnlineMap.addSource(presenceRepository.getPresenceMap(), map -> {
            latestPresenceMap = map != null ? map : Collections.emptyMap();
            recomputeOnlineMap();
        });
        this.chatOnlineMap.addSource(publicProfileRepository.observeCurrentUserLastSeenPrivacy(), level -> {
            myLastSeenPrivacy = PublicProfilePolicy.normalizePrivacyLevel(level);
            recomputeOnlineMap();
        });
        this.chatOnlineMap.addSource(publicProfileRepository.getUsersLastSeenPrivacyMap(), map -> {
            latestPrivacyMap = map != null ? map : Collections.emptyMap();
            recomputeOnlineMap();
        });

        String myUid = chatRepository.getCurrentUserId();
        if (!myUid.isEmpty()) {
            this.chatOnlineMap.addSource(friendRepository.getAcceptedFriends(myUid), friends -> {
                Set<String> ids = new HashSet<>();
                if (friends != null) {
                    for (FriendEntity f : friends) {
                        ids.add(f.getFriendUserId());
                    }
                }
                acceptedFriendUids = ids;
                recomputeOnlineMap();
            });
        }
    }

    private void pruneDeletedFilterTags() {
        Set<String> activeFilter = selectedFilterTagIds.getValue();
        if (activeFilter == null || activeFilter.isEmpty()) {
            return;
        }
        Set<String> existingIds = new HashSet<>();
        for (ChatTagEntity t : latestTags) {
            existingIds.add(t.getTagId());
        }
        Set<String> cleaned = new HashSet<>();
        for (String id : activeFilter) {
            if (existingIds.contains(id)) {
                cleaned.add(id);
            }
        }
        if (cleaned.size() != activeFilter.size()) {
            selectedFilterTagIds.setValue(cleaned);
        }
    }

    private void recomputeChatTagsAndFilter() {
        Map<String, ChatTagEntity> tagById = new HashMap<>();
        for (ChatTagEntity tag : latestTags) {
            tagById.put(tag.getTagId(), tag);
        }

        Map<String, Set<String>> idSetMap = new HashMap<>();
        for (ChatTagCrossRef ref : latestCrossRefs) {
            if (!tagById.containsKey(ref.getTagId())) {
                continue;
            }
            idSetMap.computeIfAbsent(ref.getChatId(), k -> new HashSet<>()).add(ref.getTagId());
        }
        chatIdToTagIds = idSetMap;

        Map<String, List<ChatTagEntity>> resolvedMap = new HashMap<>();
        for (Map.Entry<String, Set<String>> entry : idSetMap.entrySet()) {
            List<ChatTagEntity> ordered = new ArrayList<>();
            for (ChatTagEntity tag : latestTags) {
                if (entry.getValue().contains(tag.getTagId())) {
                    ordered.add(tag);
                }
            }
            if (!ordered.isEmpty()) {
                resolvedMap.put(entry.getKey(), ordered);
            }
        }
        chatTagsMap.setValue(resolvedMap);
    }

    private void recomputeFilteredChats() {
        boolean isHiddenMode = Boolean.TRUE.equals(showingHiddenChats.getValue());
        List<ChatEntity> source = isHiddenMode ? rawArchivedChats : rawActiveChats;
        Set<String> activeFilter = selectedFilterTagIds.getValue();
        int mode = filterMode.getValue() != null ? filterMode.getValue() : FILTER_ALL;
        String query = searchQuery.getValue() != null ? searchQuery.getValue().trim().toLowerCase() : "";

        boolean hasTagFilter = !isHiddenMode && activeFilter != null && !activeFilter.isEmpty();
        boolean hasModeFilter = !isHiddenMode && mode != FILTER_ALL;
        boolean hasSearchFilter = !isHiddenMode && !query.isEmpty();

        if (!hasTagFilter && !hasModeFilter && !hasSearchFilter) {
            filteredChats.setValue(source);
            return;
        }
        List<ChatEntity> matched = new ArrayList<>();
        for (ChatEntity chat : source) {
            if (hasModeFilter) {
                if (mode == FILTER_UNREAD && chat.getUnreadCount() <= 0) {
                    continue;
                }
                if (mode == FILTER_GROUPS && !"GROUP".equals(chat.getType())) {
                    continue;
                }
            }
            if (hasSearchFilter) {
                String title = chat.getTitle() != null ? chat.getTitle().toLowerCase() : "";
                String preview = chat.getLastMessagePreview() != null ? chat.getLastMessagePreview().toLowerCase() : "";
                if (!title.contains(query) && !preview.contains(query)) {
                    continue;
                }
            }
            if (hasTagFilter) {
                Set<String> assigned = chatIdToTagIds.get(chat.getChatId());
                if (assigned == null || assigned.isEmpty()) {
                    continue;
                }
                boolean tagHit = false;
                for (String requiredTagId : activeFilter) {
                    if (assigned.contains(requiredTagId)) {
                        tagHit = true;
                        break;
                    }
                }
                if (!tagHit) {
                    continue;
                }
            }
            matched.add(chat);
        }
        filteredChats.setValue(matched);
    }

    public LiveData<Integer> getUnreadChatCount() {
        return unreadChatCount;
    }

    public LiveData<Integer> getFilterMode() {
        return filterMode;
    }

    public void setFilterMode(int mode) {
        if (!Integer.valueOf(mode).equals(filterMode.getValue())) {
            filterMode.setValue(mode);
        }
    }

    public void setSearchQuery(@NonNull String query) {
        if (!query.equals(searchQuery.getValue())) {
            searchQuery.setValue(query);
        }
    }

    public LiveData<List<ChatEntity>> getChats() {
        return filteredChats;
    }

    public LiveData<Integer> getHiddenChatCount() {
        return hiddenChatCount;
    }

    public LiveData<Boolean> isShowingHiddenChats() {
        return showingHiddenChats;
    }

    public void setShowingHiddenChats(boolean showHidden) {
        showingHiddenChats.setValue(showHidden);
    }

    public LiveData<List<ChatTagEntity>> getAllTags() {
        return allTags;
    }

    public LiveData<Map<String, List<ChatTagEntity>>> getChatTagsMap() {
        return chatTagsMap;
    }

    public LiveData<Set<String>> getSelectedFilterTagIds() {
        return selectedFilterTagIds;
    }

    public void setSelectedFilterTagIds(@NonNull Set<String> tagIds) {
        selectedFilterTagIds.setValue(new HashSet<>(tagIds));
    }

    public void clearTagFilter() {
        selectedFilterTagIds.setValue(Collections.emptySet());
    }

    public void createTag(@NonNull String name, @ColorInt int colorInt) {
        tagRepository.createTag(name, colorInt);
    }

    public void updateTag(@NonNull ChatTagEntity existing, @NonNull String newName, @ColorInt int newColorInt) {
        tagRepository.updateTag(existing, newName, newColorInt);
    }

    public void deleteTag(@NonNull String tagId) {
        tagRepository.deleteTag(tagId);
    }

    public void setTagsForChat(@NonNull String chatId, @NonNull List<String> tagIds) {
        tagRepository.setTagsForChat(chatId, tagIds);
    }

    public void setTagsForChats(@NonNull List<String> chatIds, @NonNull List<String> tagIds) {
        for (String chatId : chatIds) {
            tagRepository.setTagsForChat(chatId, tagIds);
        }
    }

    public void startTagSync() {
        tagRepository.ensureDefaultTagsSeeded();
        tagRepository.startRealtimeSync();
    }

    public void stopTagSync() {
        tagRepository.stopRealtimeSync();
    }

    public void unmuteExpiredChatsNow() {
        chatRepository.unmuteExpiredChatsNow();
    }

    public LiveData<Map<String, Boolean>> getChatOnlineMap() {
        return chatOnlineMap;
    }

    public void startPresenceObservation() {
        presenceObservingActive = true;
        syncWatchedDirectPeers();
        recomputeOnlineMap();
    }

    public void stopPresenceObservation() {
        presenceObservingActive = false;
        presenceRepository.clearWatchedUserIds(PresenceRepository.SCOPE_CHAT_LIST);
    }

    private void syncWatchedDirectPeers() {
        String myUid = chatRepository.getCurrentUserId();
        if (myUid.isEmpty() || latestVisibleChats.isEmpty()) {
            presenceRepository.clearWatchedUserIds(PresenceRepository.SCOPE_CHAT_LIST);
            return;
        }
        List<String> peerUids = new ArrayList<>();
        for (ChatEntity chat : latestVisibleChats) {
            if (peerUids.size() >= PresenceRepository.MAX_WATCHED_USERS_PER_SCOPE) {
                break;
            }
            if (!"DIRECT".equals(chat.getType())) {
                continue;
            }
            String peerUid = PublicProfilePolicy.extractDirectChatPeerUid(chat.getChatId(), myUid);
            if (peerUid != null && !peerUids.contains(peerUid)) {
                peerUids.add(peerUid);
            }
        }
        presenceRepository.setWatchedUserIds(PresenceRepository.SCOPE_CHAT_LIST, peerUids);
        publicProfileRepository.refreshUsersLastSeenPrivacy(peerUids);
    }

    private void recomputeOnlineMap() {
        String myUid = chatRepository.getCurrentUserId();
        if (myUid.isEmpty() || latestVisibleChats.isEmpty()) {
            chatOnlineMap.setValue(Collections.emptyMap());
            return;
        }
        Map<String, Boolean> result = new HashMap<>();
        for (ChatEntity chat : latestVisibleChats) {
            if (!"DIRECT".equals(chat.getType())) {
                continue;
            }
            String peerUid = PublicProfilePolicy.extractDirectChatPeerUid(chat.getChatId(), myUid);
            if (peerUid == null) {
                continue;
            }
            PresenceModel presence = latestPresenceMap.get(peerUid);
            String peerPrivacy = latestPrivacyMap.get(peerUid);
            boolean isFriend = acceptedFriendUids.contains(peerUid);
            boolean canView = PublicProfilePolicy.canViewPresence(myLastSeenPrivacy, peerPrivacy, isFriend);
            boolean isOnline = canView && presence != null && presence.isOnline();
            result.put(chat.getChatId(), isOnline);
        }
        chatOnlineMap.setValue(result);
    }

    @Override
    protected void onCleared() {
        super.onCleared();
        stopPresenceObservation();
        stopTagSync();
    }

    public LiveData<List<MessageEntity>> getMessagesForChat(@NonNull String chatId) {
        return chatRepository.getMessagesForChat(chatId);
    }

    // ── Thao tác đơn lẻ & hàng loạt trên hội thoại (Optimistic Room + Firestore sync) ──

    public void setPinned(@NonNull List<String> chatIds, boolean pinned) {
        chatRepository.setPinned(chatIds, pinned);
    }

    public void setMuted(@NonNull List<String> chatIds, boolean muted, long mutedUntilMs) {
        chatRepository.setMuted(chatIds, muted, mutedUntilMs);
    }

    public void setReadStatus(@NonNull List<String> chatIds, boolean markAsRead) {
        chatRepository.setReadStatus(chatIds, markAsRead);
    }

    public void setArchived(@NonNull List<String> chatIds, boolean archived) {
        chatRepository.setArchived(chatIds, archived);
    }

    public void deleteChatsLocal(@NonNull List<String> chatIds) {
        chatRepository.deleteChatsLocal(chatIds);
    }
}
