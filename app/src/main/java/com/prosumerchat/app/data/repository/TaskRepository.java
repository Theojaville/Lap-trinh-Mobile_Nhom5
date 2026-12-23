package com.prosumerchat.app.data.repository;

import android.content.Context;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.WorkerThread;
import androidx.lifecycle.LiveData;

import com.google.firebase.Timestamp;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.firestore.DocumentChange;
import com.google.firebase.firestore.DocumentReference;
import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.FieldValue;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.FirebaseFirestoreException;
import com.google.firebase.firestore.ListenerRegistration;
import com.google.firebase.firestore.MetadataChanges;
import com.google.firebase.firestore.Query;
import com.google.firebase.firestore.QuerySnapshot;
import com.google.firebase.firestore.SetOptions;
import com.google.firebase.firestore.WriteBatch;
import com.prosumerchat.app.data.local.room.AppDatabase;
import com.prosumerchat.app.data.local.room.MessageEntity;
import com.prosumerchat.app.data.local.room.TaskDao;
import com.prosumerchat.app.data.local.room.TaskEntity;
import com.prosumerchat.app.notification.MessagePushNotifier;
import com.prosumerchat.app.task.ServerClock;
import com.prosumerchat.app.task.TaskDueReminderWorker;
import com.prosumerchat.app.task.TaskNotifier;
import com.prosumerchat.app.task.TaskStatusPolicy;
import com.prosumerchat.app.task.TaskTimePolicy;
import com.prosumerchat.app.util.AppExecutors;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Thẻ 7 — Giao việc trong chat.
 *
 * <p>Firestore: {@code /chats/{chatId}/tasks/{taskId}} + lịch sử {@code .../events/{eventId}} (giờ server).
 * Trong luồng tin nhắn: tin {@code TASK} (bong bóng thẻ việc) và {@code TASK_EVENT} (dòng nhỏ đổi trạng thái).
 * Mọi thay đổi ghi <b>chung một WriteBatch</b> (chạy được offline); kèm {@code fromStatus} để rules từ chối khi
 * hai người cùng bấm (không dùng transaction vì không chạy offline). Room giữ bản sao để xem offline.</p>
 */
public final class TaskRepository {

    private static final String TAG = "TaskRepository";
    public static final String COLLECTION_TASKS = "tasks";
    public static final String SUBCOLLECTION_EVENTS = "events";
    public static final int EVENTS_PAGE_SIZE = 50;
    private static final int CHAT_TASKS_LIMIT = 300;
    private static final int MY_TASKS_LIMIT = 200;

    public static final String ERR_SIGNED_OUT = "TASK_SIGNED_OUT";
    public static final String ERR_INVALID = "TASK_INVALID";
    public static final String ERR_TOO_MANY = "TASK_TOO_MANY";
    public static final String ERR_NOT_ALLOWED = "TASK_NOT_ALLOWED";
    public static final String ERR_CONFLICT = "TASK_CONFLICT";
    public static final String ERR_FAILED = "TASK_FAILED";

    public interface Callback {
        /** Đã ghi vào hàng đợi (Room + bộ đệm Firestore) — UI đổi ngay, server xác nhận sau. */
        void onQueued();

        /** Server từ chối hoặc kiểm tra phía app không qua; gọi trên Main Thread. */
        void onError(@NonNull String code);
    }

    public interface EventsCallback {
        void onLoaded(@NonNull List<TaskEvent> events);

        void onError();
    }

    /** Một dòng lịch sử tiến độ. {@code atMs == 0} nghĩa là đang chờ server xác nhận giờ. */
    public static final class TaskEvent {
        @Nullable
        public final String fromStatus;
        @NonNull
        public final String toStatus;
        @Nullable
        public final String actorId;
        @Nullable
        public final String actorName;
        @Nullable
        public final String note;
        public final long atMs;

        public TaskEvent(@Nullable String fromStatus, @NonNull String toStatus, @Nullable String actorId,
                         @Nullable String actorName, @Nullable String note, long atMs) {
            this.fromStatus = fromStatus;
            this.toStatus = toStatus;
            this.actorId = actorId;
            this.actorName = actorName;
            this.note = note;
            this.atMs = atMs;
        }
    }

    /** Người nhận khi tạo thẻ. */
    public static final class Assignee {
        @NonNull
        public final String uid;
        @NonNull
        public final String name;

        public Assignee(@NonNull String uid, @NonNull String name) {
            this.uid = uid;
            this.name = name;
        }
    }

    /** Nội dung form "Giao việc". */
    public static final class CreateRequest {
        @NonNull
        public final String chatId;
        @NonNull
        public final String title;
        @Nullable
        public final String description;
        @NonNull
        public final List<Assignee> assignees;
        /** 0 = không có hạn chót. */
        public final long dueAt;
        @Nullable
        public final String dueZoneId;
        @Nullable
        public final String sourceMessageId;
        public final boolean secureChat;

        public CreateRequest(@NonNull String chatId, @NonNull String title, @Nullable String description,
                             @NonNull List<Assignee> assignees, long dueAt, @Nullable String dueZoneId,
                             @Nullable String sourceMessageId, boolean secureChat) {
            this.chatId = chatId;
            this.title = title;
            this.description = description;
            this.assignees = assignees;
            this.dueAt = dueAt;
            this.dueZoneId = dueZoneId;
            this.sourceMessageId = sourceMessageId;
            this.secureChat = secureChat;
        }
    }

    private static final long MY_TASKS_RETRY_MIN_MS = 30_000L;
    private static final long MY_TASKS_RETRY_MAX_MS = 15 * 60_000L;

    private static volatile TaskRepository instance;

    private final Context appContext;
    private final TaskDao taskDao;
    @Nullable
    private ListenerRegistration chatListener;
    @Nullable
    private String listeningChatId;
    /** Màn đang giữ {@code chatListener}; chỉ màn này mới được dừng nó. */
    @Nullable
    private Object chatListenerOwner;
    @Nullable
    private ListenerRegistration myTasksListener;
    @Nullable
    private String myTasksUid;
    private long myTasksRetryDelayMs = MY_TASKS_RETRY_MIN_MS;
    private final android.os.Handler retryHandler = new android.os.Handler(android.os.Looper.getMainLooper());
    private final Runnable myTasksRetry = this::startMyTasksListener;

    private TaskRepository(@NonNull Context context) {
        appContext = context.getApplicationContext();
        taskDao = AppDatabase.getInstance(appContext).taskDao();
    }

    @NonNull
    public static TaskRepository getInstance(@NonNull Context context) {
        if (instance == null) {
            synchronized (TaskRepository.class) {
                if (instance == null) {
                    instance = new TaskRepository(context);
                }
            }
        }
        return instance;
    }

    // ── Quan sát Room ─────────────────────────────────────────

    @NonNull
    public LiveData<List<TaskEntity>> observeTasksForChat(@NonNull String chatId) {
        return taskDao.observeTasksForChat(chatId);
    }

    @NonNull
    public LiveData<TaskEntity> observeTask(@NonNull String taskId) {
        return taskDao.observeTask(taskId);
    }

    @NonNull
    public LiveData<List<TaskEntity>> observeBatch(@NonNull String batchId) {
        return taskDao.observeBatch(batchId);
    }

    @Nullable
    public static String currentUid() {
        try {
            FirebaseUser user = FirebaseAuth.getInstance().getCurrentUser();
            return user != null ? user.getUid() : null;
        } catch (IllegalStateException e) {
            return null;
        }
    }

    @NonNull
    public static String currentName() {
        return com.prosumerchat.app.util.CurrentUserName.get();
    }

    @Nullable
    private static FirebaseFirestore firestore() {
        try {
            return FirebaseFirestore.getInstance();
        } catch (IllegalStateException e) {
            return null;
        }
    }

    @NonNull
    private static DocumentReference chatRef(@NonNull FirebaseFirestore db, @NonNull String chatId) {
        return db.collection("chats").document(chatId);
    }

    @NonNull
    private static DocumentReference taskRef(@NonNull FirebaseFirestore db, @NonNull String chatId,
                                             @NonNull String taskId) {
        return chatRef(db, chatId).collection(COLLECTION_TASKS).document(taskId);
    }

    // ── Tạo thẻ việc ─────────────────────────────────────────

    /**
     * Giao việc cho một hoặc nhiều người (giao hàng loạt: mỗi người một thẻ, chung {@code batchId},
     * chat chỉ hiện một bong bóng tổng). Kiểm tra hạn mức chống spam trên luồng nền.
     */
    public void createTasks(@NonNull CreateRequest request, @NonNull Callback callback) {
        String uid = currentUid();
        String title = TaskStatusPolicy.cleanTitle(request.title);
        if (uid == null) {
            postError(callback, ERR_SIGNED_OUT);
            return;
        }
        if (title == null || request.assignees.isEmpty()
                || request.assignees.size() > TaskStatusPolicy.MAX_BATCH_ASSIGNEES) {
            postError(callback, ERR_INVALID);
            return;
        }
        String myName = currentName();
        AppExecutors.getInstance().diskIO().execute(() -> {
            FirebaseFirestore db = firestore();
            if (db == null) {
                postError(callback, ERR_FAILED);
                return;
            }
            List<Assignee> targets = new ArrayList<>();
            for (Assignee a : request.assignees) {
                if (a.uid.equals(uid)) {
                    continue;
                }
                if (!TaskStatusPolicy.canCreateMore(taskDao.countOpenTasksSync(request.chatId, uid, a.uid))) {
                    postError(callback, ERR_TOO_MANY);
                    return;
                }
                targets.add(a);
            }
            if (targets.isEmpty()) {
                postError(callback, ERR_INVALID);
                return;
            }
            String description = TaskStatusPolicy.cleanText(request.description,
                    TaskStatusPolicy.MAX_DESCRIPTION_LENGTH);
            String batchId = targets.size() > 1 ? UUID.randomUUID().toString() : null;
            long now = System.currentTimeMillis();
            WriteBatch batch = db.batch();
            List<TaskEntity> locals = new ArrayList<>();
            String firstTaskId = null;
            for (Assignee a : targets) {
                String taskId = UUID.randomUUID().toString();
                if (firstTaskId == null) {
                    firstTaskId = taskId;
                }
                Map<String, Object> doc = new HashMap<>();
                doc.put("taskId", taskId);
                doc.put("chatId", request.chatId);
                doc.put("title", title);
                doc.put("description", description);
                doc.put("assignerId", uid);
                doc.put("assignerName", myName);
                doc.put("assigneeId", a.uid);
                doc.put("assigneeName", a.name);
                doc.put("participants", Arrays.asList(uid, a.uid));
                doc.put("batchId", batchId);
                doc.put("dueAt", request.dueAt > 0L ? new Timestamp(new Date(request.dueAt)) : null);
                doc.put("dueZoneId", request.dueAt > 0L ? request.dueZoneId : null);
                doc.put("status", TaskStatusPolicy.ASSIGNED);
                doc.put("fromStatus", null);
                doc.put("declineReason", null);
                doc.put("lastActorId", uid);
                doc.put("lastActorName", myName);
                doc.put("sourceMessageId", request.sourceMessageId);
                doc.put("statusChangedAt", FieldValue.serverTimestamp());
                doc.put("createdAt", FieldValue.serverTimestamp());
                doc.put("updatedAt", FieldValue.serverTimestamp());
                DocumentReference ref = taskRef(db, request.chatId, taskId);
                batch.set(ref, doc);
                addEvent(batch, ref, null, TaskStatusPolicy.ASSIGNED, uid, myName, a.name);

                TaskEntity local = new TaskEntity();
                local.setTaskId(taskId);
                local.setChatId(request.chatId);
                local.setTitle(title);
                local.setDescription(description);
                local.setAssignerId(uid);
                local.setAssignerName(myName);
                local.setAssigneeId(a.uid);
                local.setAssigneeName(a.name);
                local.setBatchId(batchId);
                local.setDueAt(Math.max(0L, request.dueAt));
                local.setDueZoneId(request.dueAt > 0L ? request.dueZoneId : null);
                local.setStatus(TaskStatusPolicy.ASSIGNED);
                local.setLastActorId(uid);
                local.setLastActorName(myName);
                local.setSourceMessageId(request.sourceMessageId);
                local.setCreatedAt(now);
                local.setUpdatedAt(now);
                local.setStatusChangedAt(0L);
                local.setPendingSync(true);
                locals.add(local);
            }

            // Tin TASK trong luồng chat (một bong bóng cho cả lô)
            String messageId = UUID.randomUUID().toString();
            String preview = request.secureChat ? "[Việc]" : "[Việc] " + title;
            Map<String, Object> msg = new HashMap<>();
            msg.put("messageId", messageId);
            msg.put("clientTempId", messageId);
            msg.put("chatId", request.chatId);
            msg.put("senderId", uid);
            msg.put("senderName", myName);
            msg.put("type", "TASK");
            msg.put("content", request.secureChat ? "" : title);
            msg.put("taskId", firstTaskId);
            msg.put("taskBatchId", batchId);
            msg.put("reactions", Collections.emptyMap());
            msg.put("status", "SENT");
            msg.put("deliveredTo", Collections.emptyList());
            msg.put("seenBy", Collections.emptyList());
            msg.put("isEdited", false);
            msg.put("isRecalled", false);
            msg.put("timestamp", FieldValue.serverTimestamp());
            DocumentReference chat = chatRef(db, request.chatId);
            batch.set(chat.collection("messages").document(messageId), msg);

            Map<String, Object> lastMsg = new HashMap<>();
            lastMsg.put("messageId", messageId);
            lastMsg.put("senderId", uid);
            lastMsg.put("senderName", myName);
            lastMsg.put("type", "TASK");
            lastMsg.put("content", preview);
            lastMsg.put("contentPreview", preview);
            lastMsg.put("timestamp", FieldValue.serverTimestamp());
            Map<String, Object> chatUpdate = new HashMap<>();
            chatUpdate.put("lastMessage", lastMsg);
            chatUpdate.put("updatedAt", FieldValue.serverTimestamp());
            batch.set(chat, chatUpdate, SetOptions.merge());

            taskDao.upsertAll(locals);
            insertLocalMessage(messageId, request.chatId, uid, myName, "TASK",
                    request.secureChat ? "" : title, firstTaskId, batchId, now);
            AppExecutors.getInstance().mainThread().execute(callback::onQueued);

            String finalMessageId = messageId;
            batch.commit()
                    .addOnSuccessListener(unused -> AppExecutors.getInstance().networkIO().execute(() ->
                            MessagePushNotifier.notifyNewMessage(request.chatId, finalMessageId)))
                    .addOnFailureListener(e -> {
                        Log.w(TAG, "createTasks rejected", e);
                        AppExecutors.getInstance().diskIO().execute(() -> {
                            for (TaskEntity t : locals) {
                                TaskEntity current = taskDao.getTaskSync(t.getTaskId());
                                if (current != null && current.isPendingSync()) {
                                    taskDao.deleteTask(t.getTaskId());
                                }
                            }
                            com.prosumerchat.app.data.local.room.MessageDao messageDao =
                                    AppDatabase.getInstance(appContext).messageDao();
                            MessageEntity pending = messageDao.getMessageByIdSync(finalMessageId);
                            if (pending != null) {
                                messageDao.delete(pending);
                            }
                        });
                        callback.onError(isPermissionDenied(e) ? ERR_NOT_ALLOWED : ERR_FAILED);
                    });
        });
    }

    // ── Đổi trạng thái ───────────────────────────────────────

    /** Người nhận / người giao bấm một nút trên thẻ. */
    public void changeStatus(@NonNull TaskEntity seen, @NonNull TaskStatusPolicy.Action action,
                             @Nullable String declineReason, @NonNull Callback callback) {
        String uid = currentUid();
        if (uid == null) {
            postError(callback, ERR_SIGNED_OUT);
            return;
        }
        TaskStatusPolicy.Actor actor = TaskStatusPolicy.actorOf(uid, seen.getAssignerId(), seen.getAssigneeId(), false);
        String to = action.toStatus;
        if (action == TaskStatusPolicy.Action.REASSIGN
                || !TaskStatusPolicy.canTransition(seen.getStatus(), to, actor, seen.getStatus())) {
            postError(callback, ERR_NOT_ALLOWED);
            return;
        }
        String reason = TaskStatusPolicy.DECLINED.equals(to)
                ? TaskStatusPolicy.cleanText(declineReason, TaskStatusPolicy.MAX_DECLINE_REASON_LENGTH) : null;
        Map<String, Object> extra = new HashMap<>();
        if (TaskStatusPolicy.DECLINED.equals(to)) {
            extra.put("declineReason", reason);
        }
        writeTransition(seen, to, extra, reason, null, callback);
    }

    /** Người giao giao lại thẻ Đã từ chối / Cần giao lại (cho cùng người hoặc người khác). */
    public void reassign(@NonNull TaskEntity seen, @NonNull Assignee newAssignee, @NonNull Callback callback) {
        String uid = currentUid();
        if (uid == null) {
            postError(callback, ERR_SIGNED_OUT);
            return;
        }
        if (newAssignee.uid.equals(uid) || !TaskStatusPolicy.canTransition(seen.getStatus(),
                TaskStatusPolicy.ASSIGNED, TaskStatusPolicy.Actor.ASSIGNER, seen.getStatus())
                || !uid.equals(seen.getAssignerId())) {
            postError(callback, ERR_NOT_ALLOWED);
            return;
        }
        Map<String, Object> extra = new HashMap<>();
        extra.put("assigneeId", newAssignee.uid);
        extra.put("assigneeName", newAssignee.name);
        extra.put("participants", Arrays.asList(seen.getAssignerId(), newAssignee.uid));
        extra.put("declineReason", null);
        writeTransition(seen, TaskStatusPolicy.ASSIGNED, extra, newAssignee.name, newAssignee, callback);
    }

    /** "Huỷ tất cả" của một lần giao hàng loạt: huỷ mọi thẻ chưa kết thúc, chung một batch. */
    public void cancelBatch(@NonNull String batchId, @NonNull Callback callback) {
        String uid = currentUid();
        if (uid == null) {
            postError(callback, ERR_SIGNED_OUT);
            return;
        }
        AppExecutors.getInstance().diskIO().execute(() -> {
            FirebaseFirestore db = firestore();
            if (db == null) {
                postError(callback, ERR_FAILED);
                return;
            }
            List<TaskEntity> tasks = taskDao.getBatchSync(batchId);
            WriteBatch batch = db.batch();
            List<TaskEntity> changed = new ArrayList<>();
            String myName = currentName();
            for (TaskEntity t : tasks) {
                if (!uid.equals(t.getAssignerId()) || !TaskStatusPolicy.canTransition(t.getStatus(),
                        TaskStatusPolicy.CANCELLED, TaskStatusPolicy.Actor.ASSIGNER, t.getStatus())) {
                    continue;
                }
                addTransitionWrites(db, batch, t, TaskStatusPolicy.CANCELLED, new HashMap<>(), null, uid, myName);
                changed.add(applyLocal(t, TaskStatusPolicy.CANCELLED, uid, myName, null));
            }
            if (changed.isEmpty()) {
                postError(callback, ERR_NOT_ALLOWED);
                return;
            }
            commitTransitions(batch, changed, tasks, callback);
        });
    }

    private void writeTransition(@NonNull TaskEntity seen, @NonNull String to, @NonNull Map<String, Object> extra,
                                 @Nullable String note, @Nullable Assignee newAssignee, @NonNull Callback callback) {
        AppExecutors.getInstance().diskIO().execute(() -> {
            FirebaseFirestore db = firestore();
            String uid = currentUid();
            if (db == null || uid == null) {
                postError(callback, ERR_FAILED);
                return;
            }
            TaskEntity before = taskDao.getTaskSync(seen.getTaskId());
            if (before != null && !before.getStatus().equals(seen.getStatus())) {
                // Room đã nhận trạng thái mới hơn trong lúc người dùng bấm
                postError(callback, ERR_CONFLICT);
                return;
            }
            String myName = currentName();
            WriteBatch batch = db.batch();
            addTransitionWrites(db, batch, seen, to, extra, note, uid, myName);
            TaskEntity local = applyLocal(seen, to, uid, myName, newAssignee);
            if (TaskStatusPolicy.DECLINED.equals(to)) {
                local.setDeclineReason(note);
            } else if (newAssignee != null) {
                local.setDeclineReason(null);
            }
            List<TaskEntity> originals = new ArrayList<>();
            originals.add(before != null ? before : seen);
            List<TaskEntity> changed = new ArrayList<>();
            changed.add(local);
            commitTransitions(batch, changed, originals, callback);
        });
    }

    /** Ghi đổi trạng thái + bản ghi lịch sử + dòng TASK_EVENT trong chat vào cùng một batch. */
    private static void addTransitionWrites(@NonNull FirebaseFirestore db, @NonNull WriteBatch batch,
                                            @NonNull TaskEntity seen, @NonNull String to,
                                            @NonNull Map<String, Object> extra, @Nullable String note,
                                            @NonNull String uid, @NonNull String myName) {
        DocumentReference ref = taskRef(db, seen.getChatId(), seen.getTaskId());
        Map<String, Object> update = new HashMap<>(extra);
        update.put("status", to);
        update.put("fromStatus", seen.getStatus());
        update.put("lastActorId", uid);
        update.put("lastActorName", myName);
        update.put("statusChangedAt", FieldValue.serverTimestamp());
        update.put("updatedAt", FieldValue.serverTimestamp());
        batch.update(ref, update);
        addEvent(batch, ref, seen.getStatus(), to, uid, myName, note);

        String messageId = UUID.randomUUID().toString();
        Map<String, Object> msg = new HashMap<>();
        msg.put("messageId", messageId);
        msg.put("clientTempId", messageId);
        msg.put("chatId", seen.getChatId());
        msg.put("senderId", uid);
        msg.put("senderName", myName);
        msg.put("type", "TASK_EVENT");
        msg.put("content", to);
        msg.put("taskId", seen.getTaskId());
        msg.put("taskBatchId", seen.getBatchId());
        msg.put("reactions", Collections.emptyMap());
        msg.put("status", "SENT");
        msg.put("deliveredTo", Collections.emptyList());
        msg.put("seenBy", Collections.emptyList());
        msg.put("isEdited", false);
        msg.put("isRecalled", false);
        msg.put("timestamp", FieldValue.serverTimestamp());
        batch.set(chatRef(db, seen.getChatId()).collection("messages").document(messageId), msg);
    }

    private static void addEvent(@NonNull WriteBatch batch, @NonNull DocumentReference taskRef,
                                 @Nullable String from, @NonNull String to, @NonNull String uid,
                                 @NonNull String name, @Nullable String note) {
        Map<String, Object> event = new HashMap<>();
        event.put("fromStatus", from);
        event.put("toStatus", to);
        event.put("actorId", uid);
        event.put("actorName", name);
        event.put("note", TaskStatusPolicy.cleanText(note, TaskStatusPolicy.MAX_DECLINE_REASON_LENGTH));
        event.put("at", FieldValue.serverTimestamp());
        batch.set(taskRef.collection(SUBCOLLECTION_EVENTS).document(), event);
    }

    @NonNull
    private static TaskEntity applyLocal(@NonNull TaskEntity seen, @NonNull String to, @NonNull String uid,
                                         @NonNull String myName, @Nullable Assignee newAssignee) {
        TaskEntity t = copy(seen);
        t.setStatus(to);
        t.setLastActorId(uid);
        t.setLastActorName(myName);
        t.setStatusChangedAt(0L);
        t.setUpdatedAt(System.currentTimeMillis());
        t.setPendingSync(true);
        if (newAssignee != null) {
            t.setAssigneeId(newAssignee.uid);
            t.setAssigneeName(newAssignee.name);
        }
        return t;
    }

    private void commitTransitions(@NonNull WriteBatch batch, @NonNull List<TaskEntity> changed,
                                   @NonNull List<TaskEntity> originals, @NonNull Callback callback) {
        taskDao.upsertAll(changed);
        AppExecutors.getInstance().mainThread().execute(callback::onQueued);
        batch.commit().addOnFailureListener(e -> {
            Log.w(TAG, "task transition rejected", e);
            // Trả thẻ về trạng thái server: listener sẽ ghi đè; trong lúc chờ, khôi phục bản trước
            AppExecutors.getInstance().diskIO().execute(() -> {
                for (TaskEntity o : originals) {
                    TaskEntity current = taskDao.getTaskSync(o.getTaskId());
                    if (current == null || current.isPendingSync()) {
                        TaskEntity restored = copy(o);
                        restored.setPendingSync(false);
                        taskDao.upsert(restored);
                    }
                }
                refreshFromServer(originals);
            });
            callback.onError(isPermissionDenied(e) ? ERR_CONFLICT : ERR_FAILED);
        });
    }

    private void refreshFromServer(@NonNull List<TaskEntity> tasks) {
        FirebaseFirestore db = firestore();
        String uid = currentUid();
        if (db == null || uid == null) {
            return;
        }
        for (TaskEntity t : tasks) {
            taskRef(db, t.getChatId(), t.getTaskId()).get()
                    .addOnSuccessListener(doc -> AppExecutors.getInstance().diskIO().execute(() -> {
                        TaskEntity fresh = fromSnapshot(doc);
                        if (fresh != null) {
                            persistSync(Collections.singletonList(fresh), uid, false);
                        }
                    }));
        }
    }

    // ── Xoá / rời nhóm: chuyển Cần giao lại ──────────────────

    /**
     * Tìm thẻ đang mở của {@code assigneeUid} trong chat (server, rơi về bộ đệm khi offline) rồi trả về
     * phần ghi "Cần giao lại" để gộp vào cùng batch xoá thành viên. Không có thẻ nào → writer null.
     */
    public void prepareReassignOnRemoval(@NonNull String chatId, @NonNull String assigneeUid,
                                         @NonNull java.util.function.Consumer<com.prosumerchat.app.data.remote.firebase.GroupDataSource.ExtraWrites> onReady) {
        FirebaseFirestore db = firestore();
        String uid = currentUid();
        if (db == null || uid == null) {
            onReady.accept(null);
            return;
        }
        chatRef(db, chatId).collection(COLLECTION_TASKS)
                .whereEqualTo("assigneeId", assigneeUid)
                .get()
                .addOnCompleteListener(result -> {
                    List<TaskEntity> open = new ArrayList<>();
                    if (result.isSuccessful() && result.getResult() != null) {
                        for (DocumentSnapshot doc : result.getResult().getDocuments()) {
                            TaskEntity t = fromSnapshot(doc);
                            if (t != null && TaskStatusPolicy.isOpen(t.getStatus())
                                    && open.size() < TaskStatusPolicy.MAX_REASSIGN_PER_BATCH) {
                                open.add(t);
                            }
                        }
                    } else {
                        Log.w(TAG, "prepareReassignOnRemoval query failed", result.getException());
                    }
                    if (open.isEmpty()) {
                        onReady.accept(null);
                        return;
                    }
                    String myName = currentName();
                    onReady.accept((firestore, batch) -> {
                        for (TaskEntity t : open) {
                            addTransitionWrites(firestore, batch, t, TaskStatusPolicy.NEEDS_REASSIGN,
                                    new HashMap<>(), null, uid, myName);
                        }
                        AppExecutors.getInstance().diskIO().execute(() -> {
                            List<TaskEntity> locals = new ArrayList<>();
                            for (TaskEntity t : open) {
                                locals.add(applyLocal(t, TaskStatusPolicy.NEEDS_REASSIGN, uid, myName, null));
                            }
                            taskDao.upsertAll(locals);
                        });
                    });
                });
    }

    // ── Lịch sử tiến độ ──────────────────────────────────────

    public void loadEvents(@NonNull String chatId, @NonNull String taskId, @NonNull EventsCallback callback) {
        FirebaseFirestore db = firestore();
        if (db == null) {
            callback.onError();
            return;
        }
        taskRef(db, chatId, taskId).collection(SUBCOLLECTION_EVENTS)
                .orderBy("at", Query.Direction.DESCENDING)
                .limit(EVENTS_PAGE_SIZE)
                .get()
                .addOnSuccessListener(snap -> {
                    List<TaskEvent> events = new ArrayList<>();
                    for (DocumentSnapshot doc : snap.getDocuments()) {
                        String to = doc.getString("toStatus");
                        if (to == null) {
                            continue;
                        }
                        Timestamp at = doc.getTimestamp("at");
                        events.add(new TaskEvent(doc.getString("fromStatus"), to, doc.getString("actorId"),
                                doc.getString("actorName"), doc.getString("note"),
                                at != null ? at.toDate().getTime() : 0L));
                    }
                    callback.onLoaded(events);
                })
                .addOnFailureListener(e -> callback.onError());
    }

    // ── Đồng bộ Firestore → Room ─────────────────────────────

    /**
     * Nghe các thẻ của một chat khi đang mở màn chat (mọi thành viên xem được).
     * Khi đổi chat, màn mới bắt đầu nghe trước khi màn cũ bị huỷ nên phải biết {@code owner} là ai.
     */
    public synchronized void startChatListener(@NonNull Object owner, @NonNull String chatId) {
        chatListenerOwner = owner;
        if (chatId.equals(listeningChatId) && chatListener != null) {
            return;
        }
        removeChatListener();
        FirebaseFirestore db = firestore();
        String uid = currentUid();
        if (db == null || uid == null) {
            return;
        }
        listeningChatId = chatId;
        chatListener = chatRef(db, chatId).collection(COLLECTION_TASKS)
                .orderBy("createdAt", Query.Direction.DESCENDING)
                .limit(CHAT_TASKS_LIMIT)
                .addSnapshotListener(MetadataChanges.INCLUDE, (snap, error) -> {
                    if (error != null || snap == null) {
                        if (error != null) {
                            Log.w(TAG, "chat tasks listener failed", error);
                            onChatListenerFailed(chatId);
                        }
                        return;
                    }
                    List<TaskEntity> tasks = mapAll(snap);
                    AppExecutors.getInstance().diskIO().execute(() -> persistSync(tasks, uid, false));
                });
    }

    /** Màn cũ gọi muộn (đã có màn khác nghe) thì bỏ qua. */
    public synchronized void stopChatListener(@NonNull Object owner) {
        if (owner == chatListenerOwner) {
            chatListenerOwner = null;
            removeChatListener();
        }
    }

    /** Firestore tự ngắt listener khi lỗi: bỏ đăng ký hỏng để lần mở chat sau nghe lại được. */
    private synchronized void onChatListenerFailed(@NonNull String chatId) {
        if (chatId.equals(listeningChatId)) {
            removeChatListener();
        }
    }

    private void removeChatListener() {
        if (chatListener != null) {
            chatListener.remove();
            chatListener = null;
        }
        listeningChatId = null;
    }

    /**
     * Nghe mọi thẻ mình liên quan (collection group, cần index participants + updatedAt — link tạo index in ra
     * Logcat ở lần chạy đầu). Báo thông báo khi người khác đổi trạng thái lúc app đang chạy; đặt lịch nhắc hạn.
     */
    public synchronized void startMyTasksListener() {
        String uid = currentUid();
        FirebaseFirestore db = firestore();
        if (uid == null || db == null) {
            return;
        }
        if (uid.equals(myTasksUid) && myTasksListener != null) {
            return;
        }
        stopMyTasksListener();
        ServerClock.getInstance(appContext).start();
        myTasksUid = uid;
        myTasksListener = db.collectionGroup(COLLECTION_TASKS)
                .whereArrayContains("participants", uid)
                .orderBy("updatedAt", Query.Direction.DESCENDING)
                .limit(MY_TASKS_LIMIT)
                .addSnapshotListener(MetadataChanges.INCLUDE, new com.google.firebase.firestore.EventListener<QuerySnapshot>() {
                    private boolean first = true;

                    @Override
                    public void onEvent(@Nullable QuerySnapshot snap, @Nullable FirebaseFirestoreException error) {
                        if (error != null || snap == null) {
                            if (error != null) {
                                Log.w(TAG, "my tasks listener failed (tạo index theo link nếu có)", error);
                                retryMyTasksLater(uid);
                            }
                            return;
                        }
                        List<TaskEntity> tasks = mapAll(snap);
                        myTasksRetryDelayMs = MY_TASKS_RETRY_MIN_MS;
                        boolean notify = !first;
                        first = false;
                        AppExecutors.getInstance().diskIO().execute(() -> persistSync(tasks, uid, notify));
                    }
                });
    }

    /** Listener đã chết sau lỗi (index chưa xong, rules chưa Publish…): tự nghe lại, giãn dần tới 15 phút. */
    private synchronized void retryMyTasksLater(@NonNull String uid) {
        if (!uid.equals(myTasksUid)) {
            return; // đã đăng xuất hoặc đổi tài khoản
        }
        myTasksListener = null;
        retryHandler.removeCallbacks(myTasksRetry);
        retryHandler.postDelayed(myTasksRetry, myTasksRetryDelayMs);
        myTasksRetryDelayMs = Math.min(myTasksRetryDelayMs * 2, MY_TASKS_RETRY_MAX_MS);
    }

    public synchronized void stopMyTasksListener() {
        retryHandler.removeCallbacks(myTasksRetry);
        if (myTasksListener != null) {
            myTasksListener.remove();
            myTasksListener = null;
        }
        myTasksUid = null;
    }

    /** Dùng cho TaskSyncWorker: thẻ mình liên quan đổi sau mốc {@code sinceMs} (đọc thẳng server). */
    @WorkerThread
    public int syncChangedSinceBlocking(long sinceMs) throws Exception {
        String uid = currentUid();
        FirebaseFirestore db = firestore();
        if (uid == null || db == null) {
            return 0;
        }
        QuerySnapshot snap = com.google.android.gms.tasks.Tasks.await(db.collectionGroup(COLLECTION_TASKS)
                .whereArrayContains("participants", uid)
                .whereGreaterThan("updatedAt", new Timestamp(new Date(sinceMs)))
                .orderBy("updatedAt", Query.Direction.DESCENDING)
                .limit(MY_TASKS_LIMIT)
                .get(com.google.firebase.firestore.Source.SERVER), 30, java.util.concurrent.TimeUnit.SECONDS);
        List<TaskEntity> tasks = mapAll(snap);
        persistSync(tasks, uid, true);
        return tasks.size();
    }

    @NonNull
    private static List<TaskEntity> mapAll(@NonNull QuerySnapshot snap) {
        List<TaskEntity> out = new ArrayList<>();
        for (DocumentSnapshot doc : snap.getDocuments()) {
            TaskEntity t = fromSnapshot(doc);
            if (t != null) {
                out.add(t);
            }
        }
        return out;
    }

    /** Ghi Room, đặt / gỡ lịch nhắc hạn của mình, báo thông báo thay đổi do người khác làm. */
    @WorkerThread
    void persistSync(@NonNull List<TaskEntity> tasks, @NonNull String myUid, boolean notify) {
        if (tasks.isEmpty()) {
            return;
        }
        long serverNow = ServerClock.getInstance(appContext).nowMs();
        for (TaskEntity t : tasks) {
            TaskEntity prev = taskDao.getTaskSync(t.getTaskId());
            taskDao.upsert(t);
            boolean mine = myUid.equals(t.getAssigneeId()) || (prev != null && myUid.equals(prev.getAssigneeId()));
            if (mine) {
                boolean changed = prev == null || prev.getDueAt() != t.getDueAt()
                        || !prev.getStatus().equals(t.getStatus())
                        || !prev.getAssigneeId().equals(t.getAssigneeId());
                if (changed) {
                    if (myUid.equals(t.getAssigneeId())) {
                        TaskDueReminderWorker.schedule(appContext, t,
                                TaskTimePolicy.reminderTimes(t.getDueAt(), serverNow, t.getStatus()), serverNow);
                    } else {
                        TaskDueReminderWorker.cancel(appContext, t.getTaskId());
                    }
                }
            }
            // Thẻ mới tạo đã có push "Việc mới" từ /api/message-notify, không báo trùng
            boolean freshCreation = prev == null && TaskStatusPolicy.ASSIGNED.equals(t.getStatus())
                    && Math.abs(t.getStatusChangedAt() - t.getCreatedAt()) < 5_000L;
            if (notify && !freshCreation
                    && (prev == null || prev.getStatusChangedAt() != t.getStatusChangedAt())) {
                TaskNotifier.notifyTaskChange(appContext, t, myUid);
            }
        }
    }

    /** Mở app: đặt lại lịch nhắc cho mọi thẻ mình đang làm (đồng hồ máy có thể đã bị chỉnh). */
    public void rescheduleMyRemindersAsync() {
        String uid = currentUid();
        if (uid == null) {
            return;
        }
        AppExecutors.getInstance().diskIO().execute(() -> {
            long serverNow = ServerClock.getInstance(appContext).nowMs();
            for (TaskEntity t : taskDao.getMyDueTasksSync(uid)) {
                TaskDueReminderWorker.schedule(appContext, t,
                        TaskTimePolicy.reminderTimes(t.getDueAt(), serverNow, t.getStatus()), serverNow);
            }
        });
    }

    @Nullable
    static TaskEntity fromSnapshot(@NonNull DocumentSnapshot doc) {
        if (!doc.exists()) {
            return null;
        }
        String chatId = doc.getString("chatId");
        String title = doc.getString("title");
        String assignerId = doc.getString("assignerId");
        String assigneeId = doc.getString("assigneeId");
        String status = doc.getString("status");
        if (chatId == null || title == null || assignerId == null || assigneeId == null
                || !TaskStatusPolicy.isKnown(status)) {
            return null;
        }
        TaskEntity t = new TaskEntity();
        t.setTaskId(doc.getId());
        t.setChatId(chatId);
        t.setTitle(title);
        t.setDescription(doc.getString("description"));
        t.setAssignerId(assignerId);
        t.setAssignerName(doc.getString("assignerName"));
        t.setAssigneeId(assigneeId);
        t.setAssigneeName(doc.getString("assigneeName"));
        t.setBatchId(doc.getString("batchId"));
        Timestamp due = doc.getTimestamp("dueAt");
        t.setDueAt(due != null ? due.toDate().getTime() : 0L);
        t.setDueZoneId(doc.getString("dueZoneId"));
        t.setStatus(status);
        t.setDeclineReason(doc.getString("declineReason"));
        t.setLastActorId(doc.getString("lastActorId"));
        t.setLastActorName(doc.getString("lastActorName"));
        t.setSourceMessageId(doc.getString("sourceMessageId"));
        // Mốc tiến độ dùng giờ server: chưa xác nhận → 0 ("Đang đồng bộ")
        Timestamp changed = doc.getTimestamp("statusChangedAt");
        t.setStatusChangedAt(changed != null ? changed.toDate().getTime() : 0L);
        Timestamp created = doc.getTimestamp("createdAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE);
        t.setCreatedAt(created != null ? created.toDate().getTime() : System.currentTimeMillis());
        Timestamp updated = doc.getTimestamp("updatedAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE);
        t.setUpdatedAt(updated != null ? updated.toDate().getTime() : t.getCreatedAt());
        t.setPendingSync(doc.getMetadata().hasPendingWrites());
        return t;
    }

    @NonNull
    private static TaskEntity copy(@NonNull TaskEntity s) {
        TaskEntity t = new TaskEntity();
        t.setTaskId(s.getTaskId());
        t.setChatId(s.getChatId());
        t.setTitle(s.getTitle());
        t.setDescription(s.getDescription());
        t.setAssignerId(s.getAssignerId());
        t.setAssignerName(s.getAssignerName());
        t.setAssigneeId(s.getAssigneeId());
        t.setAssigneeName(s.getAssigneeName());
        t.setBatchId(s.getBatchId());
        t.setDueAt(s.getDueAt());
        t.setDueZoneId(s.getDueZoneId());
        t.setStatus(s.getStatus());
        t.setDeclineReason(s.getDeclineReason());
        t.setLastActorId(s.getLastActorId());
        t.setLastActorName(s.getLastActorName());
        t.setSourceMessageId(s.getSourceMessageId());
        t.setStatusChangedAt(s.getStatusChangedAt());
        t.setCreatedAt(s.getCreatedAt());
        t.setUpdatedAt(s.getUpdatedAt());
        t.setPendingSync(s.isPendingSync());
        return t;
    }

    @WorkerThread
    private void insertLocalMessage(@NonNull String messageId, @NonNull String chatId, @NonNull String uid,
                                    @NonNull String name, @NonNull String type, @NonNull String content,
                                    @Nullable String taskId, @Nullable String batchId, long now) {
        MessageEntity m = new MessageEntity();
        m.setMessageId(messageId);
        m.setClientTempId(messageId);
        m.setChatId(chatId);
        m.setSenderId(uid);
        m.setSenderName(name);
        m.setType(type);
        m.setContent(content);
        m.setTaskId(taskId);
        m.setTaskBatchId(batchId);
        m.setTimestamp(now);
        m.setStatus("PENDING");
        AppDatabase.getInstance(appContext).messageDao().insert(m);
    }

    private static boolean isPermissionDenied(@NonNull Exception e) {
        return e instanceof FirebaseFirestoreException
                && ((FirebaseFirestoreException) e).getCode() == FirebaseFirestoreException.Code.PERMISSION_DENIED;
    }

    private static void postError(@NonNull Callback callback, @NonNull String code) {
        AppExecutors.getInstance().mainThread().execute(() -> callback.onError(code));
    }
}
