package com.prosumerchat.app.ui.task;

import android.app.Application;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import com.prosumerchat.app.data.local.room.AppDatabase;
import com.prosumerchat.app.data.local.room.ChatEntity;
import com.prosumerchat.app.data.local.room.ChatMemberEntity;
import com.prosumerchat.app.data.local.room.TaskEntity;
import com.prosumerchat.app.data.remote.firebase.PublicProfilePolicy;
import com.prosumerchat.app.data.repository.TaskRepository;
import com.prosumerchat.app.task.TaskStatusPolicy;
import com.prosumerchat.app.util.AppExecutors;

import java.util.ArrayList;
import java.util.List;

/**
 * Thẻ 7 — ViewModel cho bong bóng / màn tạo / màn chi tiết thẻ việc (gắn với ChatDetailFragment).
 * Mọi đọc Room đồng bộ chạy trên diskIO; kết quả và lỗi trả qua LiveData sự kiện.
 */
public class TaskViewModel extends AndroidViewModel {

    /** Sự kiện một lần: mã lỗi TaskRepository.ERR_* hoặc "OK_*". */
    public static final class Event {
        @NonNull
        public final String code;
        private boolean handled;

        Event(@NonNull String code) {
            this.code = code;
        }

        @Nullable
        public String consume() {
            if (handled) {
                return null;
            }
            handled = true;
            return code;
        }
    }

    public static final String OK_CREATED = "OK_CREATED";
    public static final String OK_UPDATED = "OK_UPDATED";

    private final TaskRepository repository;
    private final MutableLiveData<Event> events = new MutableLiveData<>();

    public TaskViewModel(@NonNull Application application) {
        super(application);
        repository = TaskRepository.getInstance(application);
    }

    @NonNull
    public LiveData<Event> getEvents() {
        return events;
    }

    @NonNull
    public LiveData<List<TaskEntity>> observeTasksForChat(@NonNull String chatId) {
        return repository.observeTasksForChat(chatId);
    }

    @NonNull
    public LiveData<TaskEntity> observeTask(@NonNull String taskId) {
        return repository.observeTask(taskId);
    }

    @NonNull
    public LiveData<List<TaskEntity>> observeBatch(@NonNull String batchId) {
        return repository.observeBatch(batchId);
    }

    public void startListening(@NonNull String chatId) {
        repository.startChatListener(this, chatId);
    }

    public void stopListening() {
        repository.stopChatListener(this);
    }

    @Nullable
    public String currentUid() {
        return TaskRepository.currentUid();
    }

    private TaskRepository.Callback callback(@NonNull String okCode) {
        return new TaskRepository.Callback() {
            @Override
            public void onQueued() {
                events.setValue(new Event(okCode));
            }

            @Override
            public void onError(@NonNull String code) {
                events.setValue(new Event(code));
            }
        };
    }

    public void createTasks(@NonNull TaskRepository.CreateRequest request) {
        repository.createTasks(request, callback(OK_CREATED));
    }

    public void changeStatus(@NonNull TaskEntity task, @NonNull TaskStatusPolicy.Action action,
                             @Nullable String declineReason) {
        repository.changeStatus(task, action, declineReason, callback(OK_UPDATED));
    }

    public void reassign(@NonNull TaskEntity task, @NonNull TaskRepository.Assignee assignee) {
        repository.reassign(task, assignee, callback(OK_UPDATED));
    }

    public void cancelBatch(@NonNull String batchId) {
        repository.cancelBatch(batchId, callback(OK_UPDATED));
    }

    public void loadEvents(@NonNull String chatId, @NonNull String taskId,
                           @NonNull TaskRepository.EventsCallback cb) {
        repository.loadEvents(chatId, taskId, cb);
    }

    /** Ai có thể nhận việc trong chat (trừ mình): nhóm → thành viên; 1-1 → người kia. Trả về trên Main Thread. */
    public void loadAssignableMembers(@NonNull String chatId,
                                      @NonNull java.util.function.Consumer<List<TaskRepository.Assignee>> onLoaded) {
        String myUid = currentUid();
        AppExecutors.getInstance().diskIO().execute(() -> {
            List<TaskRepository.Assignee> out = new ArrayList<>();
            AppDatabase db = AppDatabase.getInstance(getApplication());
            ChatEntity chat = db.chatDao().getChatByIdSync(chatId);
            if (chat != null && "DIRECT".equals(chat.getType())) {
                String peer = myUid != null ? PublicProfilePolicy.extractDirectChatPeerUid(chatId, myUid) : null;
                if (peer != null && !peer.isEmpty()) {
                    out.add(new TaskRepository.Assignee(peer, chat.getTitle() != null ? chat.getTitle() : peer));
                }
            } else {
                for (ChatMemberEntity m : db.chatMemberDao().getMembersForChatSync(chatId)) {
                    if (m.getUserId() == null || m.getUserId().equals(myUid)) {
                        continue;
                    }
                    String name = m.getDisplayName() != null && !m.getDisplayName().trim().isEmpty()
                            ? m.getDisplayName().trim() : m.getUserId();
                    out.add(new TaskRepository.Assignee(m.getUserId(), name));
                }
            }
            AppExecutors.getInstance().mainThread().execute(() -> onLoaded.accept(out));
        });
    }

    @Override
    protected void onCleared() {
        repository.stopChatListener(this);
        super.onCleared();
    }
}
