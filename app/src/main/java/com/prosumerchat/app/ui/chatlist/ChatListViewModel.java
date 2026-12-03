package com.prosumerchat.app.ui.chatlist;

import android.app.Application;

import androidx.annotation.NonNull;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.Transformations;

import com.prosumerchat.app.data.local.room.ChatEntity;
import com.prosumerchat.app.data.local.room.MessageEntity;
import com.prosumerchat.app.data.repository.ChatRepository;

import java.util.List;

/**
 * ChatListViewModel — ViewModel cho màn hình danh sách hội thoại (FR-03.01).
 *
 * Quan sát dữ liệu từ Room DB (ChatDao & MessageDao) thông qua ChatRepository.
 * Hỗ trợ 2 Focus Tabs theo đúng SRS FR-03.01:
 *   - ALL  : [Tất cả] hội thoại chưa lưu trữ (ghim lên đầu, sắp theo thời gian giảm dần)
 *   - WORK : [Công việc] hội thoại có gắn nhãn isWorkTab = true
 */
public class ChatListViewModel extends AndroidViewModel {

    public enum FocusTab {
        ALL,
        WORK
    }

    private final ChatRepository chatRepository;
    private final MutableLiveData<FocusTab> currentTab = new MutableLiveData<>(FocusTab.ALL);
    private final LiveData<List<ChatEntity>> chats;

    public ChatListViewModel(@NonNull Application application) {
        super(application);
        this.chatRepository = new ChatRepository(application);
        this.chats = Transformations.switchMap(currentTab, tab -> {
            if (tab == FocusTab.WORK) {
                return chatRepository.getWorkChats();
            }
            return chatRepository.getAllActiveChats();
        });
    }

    public LiveData<List<ChatEntity>> getChats() {
        return chats;
    }

    public LiveData<FocusTab> getCurrentTab() {
        return currentTab;
    }

    public void setFocusTab(@NonNull FocusTab tab) {
        if (currentTab.getValue() != tab) {
            currentTab.setValue(tab);
        }
    }

    public LiveData<List<MessageEntity>> getMessagesForChat(@NonNull String chatId) {
        return chatRepository.getMessagesForChat(chatId);
    }

    // ── Thao tác ngữ cảnh trên hội thoại (FR-03.01) ────────────

    public void togglePin(@NonNull ChatEntity chat) {
        chatRepository.togglePin(chat);
    }

    public void toggleMute(@NonNull ChatEntity chat) {
        chatRepository.toggleMute(chat);
    }

    public void toggleArchive(@NonNull ChatEntity chat) {
        chatRepository.toggleArchive(chat);
    }

    public void toggleWorkTab(@NonNull ChatEntity chat) {
        chatRepository.toggleWorkTab(chat);
    }
}
