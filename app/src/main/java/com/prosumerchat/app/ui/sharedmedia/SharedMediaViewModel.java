package com.prosumerchat.app.ui.sharedmedia;

import android.app.Application;
import android.os.Handler;
import android.os.Looper;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.prosumerchat.app.data.local.room.AppDatabase;
import com.prosumerchat.app.data.local.room.ChatEntity;
import com.prosumerchat.app.data.repository.MediaRepository;
import com.prosumerchat.app.data.repository.MediaRepositoryImpl;

/**
 * Thẻ 5 — ViewModel dùng chung cho 4 tab Kho media: ô tìm kiếm (trễ 300ms), bộ lọc, quyền ghim tài liệu.
 */
public class SharedMediaViewModel extends AndroidViewModel {

    private final MutableLiveData<SharedMediaFilterPolicy.FilterState> filter =
            new MutableLiveData<>(SharedMediaFilterPolicy.FilterState.initial());
    private final MutableLiveData<String> senderName = new MutableLiveData<>(null);
    private final MutableLiveData<Long> clearSearchEvent = new MutableLiveData<>(0L);
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final MediaRepository repository;

    @Nullable
    private String chatId;
    @Nullable
    private LiveData<String> myRole;
    @Nullable
    private LiveData<ChatEntity> chat;
    @Nullable
    private Runnable pendingQuery;

    public SharedMediaViewModel(@NonNull Application application) {
        super(application);
        repository = MediaRepositoryImpl.getInstance(application);
    }

    public void init(@NonNull String chatId) {
        if (chatId.equals(this.chatId)) {
            return;
        }
        this.chatId = chatId;
        AppDatabase db = AppDatabase.getInstance(getApplication());
        String uid = currentUid();
        myRole = db.chatMemberDao().observeUserRole(chatId, uid != null ? uid : "");
        chat = db.chatDao().getChatById(chatId);
    }

    @NonNull
    public String getChatId() {
        return chatId != null ? chatId : "";
    }

    @NonNull
    public LiveData<SharedMediaFilterPolicy.FilterState> getFilter() {
        return filter;
    }

    @NonNull
    public SharedMediaFilterPolicy.FilterState currentFilter() {
        SharedMediaFilterPolicy.FilterState s = filter.getValue();
        return s != null ? s : SharedMediaFilterPolicy.FilterState.initial();
    }

    @NonNull
    public LiveData<Long> getClearSearchEvent() {
        return clearSearchEvent;
    }

    public void consumeClearSearch() {
        clearSearchEvent.setValue(0L);
    }

    @NonNull
    public LiveData<String> getSenderName() {
        return senderName;
    }

    @NonNull
    public LiveData<String> getMyRole() {
        return myRole != null ? myRole : new MutableLiveData<>(null);
    }

    @NonNull
    public LiveData<ChatEntity> getChat() {
        return chat != null ? chat : new MutableLiveData<>(null);
    }

    /** Gõ tìm kiếm: chỉ áp dụng sau 300ms ngừng gõ. */
    public void onQueryTyped(@Nullable String raw) {
        if (pendingQuery != null) {
            handler.removeCallbacks(pendingQuery);
        }
        pendingQuery = () -> {
            SharedMediaFilterPolicy.FilterState next = currentFilter().withQuery(raw);
            if (!next.equals(currentFilter())) {
                filter.setValue(next);
            }
        };
        handler.postDelayed(pendingQuery, SharedMediaFilterPolicy.SEARCH_DEBOUNCE_MS);
    }

    public void setDocType(@NonNull SharedMediaFilterPolicy.DocType type) {
        filter.setValue(currentFilter().withDocType(type));
    }

    public void setSender(@Nullable String uid, @Nullable String name) {
        senderName.setValue(uid != null ? name : null);
        filter.setValue(currentFilter().withSender(uid));
    }

    public void setSort(@NonNull SharedMediaFilterPolicy.SortOrder order) {
        filter.setValue(currentFilter().withSort(order));
    }

    /** Nút "Xoá bộ lọc": bỏ từ khoá, loại tệp, người gửi (giữ cách sắp xếp). */
    public void clearFilters() {
        if (pendingQuery != null) {
            handler.removeCallbacks(pendingQuery);
            pendingQuery = null;
        }
        senderName.setValue(null);
        filter.setValue(currentFilter().cleared());
        clearSearchEvent.setValue(System.currentTimeMillis());
    }

    public void setDocumentPinned(@NonNull String messageId, boolean pinned,
                                  @NonNull MediaRepository.DocPinCallback callback) {
        if (chatId == null) {
            callback.onError(MediaRepository.PIN_ERROR_FAILED);
            return;
        }
        repository.setDocumentPinned(chatId, messageId, pinned, callback);
    }

    @Nullable
    private static String currentUid() {
        try {
            FirebaseUser user = FirebaseAuth.getInstance().getCurrentUser();
            return user != null ? user.getUid() : null;
        } catch (IllegalStateException e) {
            return null;
        }
    }

    @Override
    protected void onCleared() {
        if (pendingQuery != null) {
            handler.removeCallbacks(pendingQuery);
        }
        super.onCleared();
    }
}
