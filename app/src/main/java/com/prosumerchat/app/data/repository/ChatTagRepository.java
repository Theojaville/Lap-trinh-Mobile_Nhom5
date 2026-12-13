package com.prosumerchat.app.data.repository;

import android.content.Context;
import android.graphics.Color;
import android.util.Log;

import androidx.annotation.ColorInt;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.lifecycle.LiveData;

import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.ListenerRegistration;
import com.google.firebase.firestore.SetOptions;
import com.prosumerchat.app.R;
import com.prosumerchat.app.data.local.room.AppDatabase;
import com.prosumerchat.app.data.local.room.ChatDao;
import com.prosumerchat.app.data.local.room.ChatTagCrossRef;
import com.prosumerchat.app.data.local.room.ChatTagDao;
import com.prosumerchat.app.data.local.room.ChatTagEntity;
import com.prosumerchat.app.util.AppExecutors;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * ChatTagRepository — Quản lý nhãn hội thoại (Tags) theo kiến trúc Offline-First:
 * - Room (chat_tags & chat_tag_cross_ref) là nguồn chân lý cục bộ (SSOT).
 * - Tự động seed 3 nhãn mặc định (Công việc, Gia đình, Bạn bè) ở lần sử dụng đầu tiên.
 * - Đồng bộ đa thiết bị (best-effort) lên Firestore /users/{uid}/chat_tags & /chat_tag_assignments.
 */
public class ChatTagRepository {

    private static final String TAG = "ChatTagRepository";
    private static final String COL_USERS = "users";
    private static final String SUBCOL_CHAT_TAGS = "chat_tags";
    private static final String SUBCOL_TAG_ASSIGNMENTS = "chat_tag_assignments";

    public static final String DEFAULT_TAG_WORK = "tag_work";
    public static final String DEFAULT_TAG_FAMILY = "tag_family";
    public static final String DEFAULT_TAG_FRIENDS = "tag_friends";

    public static final int[] TAG_COLOR_PALETTE = {
            Color.parseColor("#1976D2"), // Xanh dương
            Color.parseColor("#2E7D32"), // Xanh lá
            Color.parseColor("#F57C00"), // Cam
            Color.parseColor("#7B1FA2"), // Tím
            Color.parseColor("#D32F2F"), // Đỏ
            Color.parseColor("#00897B"), // Xanh ngọc
            Color.parseColor("#EC407A"), // Hồng
            Color.parseColor("#546E7A")  // Xám xanh
    };

    private static volatile ChatTagRepository INSTANCE;

    private final Context appContext;
    private final ChatTagDao tagDao;
    private final ChatDao chatDao;
    private final FirebaseFirestore firestore;
    private final FirebaseAuth firebaseAuth;

    @Nullable
    private ListenerRegistration tagsListener;
    @Nullable
    private ListenerRegistration assignmentsListener;
    private volatile boolean defaultsChecked = false;

    private ChatTagRepository(@NonNull Context context) {
        this.appContext = context.getApplicationContext();
        AppDatabase db = AppDatabase.getInstance(this.appContext);
        this.tagDao = db.chatTagDao();
        this.chatDao = db.chatDao();
        this.firestore = FirebaseFirestore.getInstance();
        this.firebaseAuth = FirebaseAuth.getInstance();
    }

    @NonNull
    public static ChatTagRepository getInstance(@NonNull Context context) {
        if (INSTANCE == null) {
            synchronized (ChatTagRepository.class) {
                if (INSTANCE == null) {
                    INSTANCE = new ChatTagRepository(context.getApplicationContext());
                }
            }
        }
        return INSTANCE;
    }

    public LiveData<List<ChatTagEntity>> observeAllTags() {
        ensureDefaultTagsSeeded();
        return tagDao.observeAllTags();
    }

    public LiveData<List<ChatTagCrossRef>> observeAllCrossRefs() {
        return tagDao.observeAllCrossRefs();
    }

    public void ensureDefaultTagsSeeded() {
        if (defaultsChecked) {
            return;
        }
        defaultsChecked = true;
        AppExecutors.getInstance().diskIO().execute(() -> {
            try {
                if (tagDao.countTagsSync() == 0) {
                    long now = System.currentTimeMillis();
                    List<ChatTagEntity> defaults = Arrays.asList(
                            new ChatTagEntity(
                                    DEFAULT_TAG_WORK,
                                    appContext.getString(R.string.chat_tag_default_work),
                                    TAG_COLOR_PALETTE[0],
                                    now
                            ),
                            new ChatTagEntity(
                                    DEFAULT_TAG_FAMILY,
                                    appContext.getString(R.string.chat_tag_default_family),
                                    TAG_COLOR_PALETTE[1],
                                    now + 1
                            ),
                            new ChatTagEntity(
                                    DEFAULT_TAG_FRIENDS,
                                    appContext.getString(R.string.chat_tag_default_friends),
                                    TAG_COLOR_PALETTE[2],
                                    now + 2
                            )
                    );
                    tagDao.insertTagsIfMissing(defaults);
                }
            } catch (Exception e) {
                Log.w(TAG, "Failed seeding default chat tags", e);
            }
        });
    }

    public void createTag(@NonNull String rawName, @ColorInt int colorInt) {
        String name = rawName.trim();
        if (name.isEmpty()) {
            return;
        }
        String tagId = "tag_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        long now = System.currentTimeMillis();
        ChatTagEntity tag = new ChatTagEntity(tagId, name, colorInt, now);

        AppExecutors.getInstance().diskIO().execute(() -> tagDao.upsertTagPreservingRefs(tag));
        pushTagToFirestore(tag);
    }

    public void updateTag(@NonNull ChatTagEntity existing, @NonNull String rawName, @ColorInt int colorInt) {
        String name = rawName.trim();
        if (name.isEmpty()) {
            return;
        }
        ChatTagEntity updated = new ChatTagEntity(existing.getTagId(), name, colorInt, existing.getCreatedAt());
        AppExecutors.getInstance().diskIO().execute(() -> tagDao.upsertTagPreservingRefs(updated));
        pushTagToFirestore(updated);
    }

    public void deleteTag(@NonNull String tagId) {
        AppExecutors.getInstance().diskIO().execute(() -> tagDao.deleteTagById(tagId));
        FirebaseUser user = firebaseAuth.getCurrentUser();
        if (user != null) {
            firestore.collection(COL_USERS)
                    .document(user.getUid())
                    .collection(SUBCOL_CHAT_TAGS)
                    .document(tagId)
                    .delete()
                    .addOnFailureListener(e -> Log.w(TAG, "Skip Firestore tag delete sync", e));
        }
    }

    public void setTagsForChat(@NonNull String chatId, @NonNull List<String> tagIds) {
        List<String> safeTagIds = new ArrayList<>(tagIds);
        AppExecutors.getInstance().diskIO().execute(() -> {
            if (chatDao.getChatByIdSync(chatId) == null) {
                return;
            }
            tagDao.replaceTagsForChat(chatId, safeTagIds);
        });

        FirebaseUser user = firebaseAuth.getCurrentUser();
        if (user != null) {
            Map<String, Object> data = new HashMap<>();
            data.put("chatId", chatId);
            data.put("tagIds", safeTagIds);
            data.put("updatedAt", System.currentTimeMillis());
            firestore.collection(COL_USERS)
                    .document(user.getUid())
                    .collection(SUBCOL_TAG_ASSIGNMENTS)
                    .document(chatId)
                    .set(data, SetOptions.merge())
                    .addOnFailureListener(e -> Log.w(TAG, "Skip Firestore tag assignment sync", e));
        }
    }

    public void startRealtimeSync() {
        FirebaseUser user = firebaseAuth.getCurrentUser();
        if (user == null) {
            return;
        }
        stopRealtimeSync();
        String uid = user.getUid();

        tagsListener = firestore.collection(COL_USERS)
                .document(uid)
                .collection(SUBCOL_CHAT_TAGS)
                .addSnapshotListener((snap, error) -> {
                    if (error != null || snap == null || snap.isEmpty()) {
                        return;
                    }
                    List<ChatTagEntity> remoteTags = new ArrayList<>();
                    for (DocumentSnapshot doc : snap.getDocuments()) {
                        String id = doc.getId();
                        String name = doc.getString("name");
                        Long colorVal = doc.getLong("colorInt");
                        Long createdAt = doc.getLong("createdAt");
                        if (name != null && !name.trim().isEmpty()) {
                            int color = colorVal != null ? colorVal.intValue() : TAG_COLOR_PALETTE[0];
                            long ts = createdAt != null ? createdAt : System.currentTimeMillis();
                            remoteTags.add(new ChatTagEntity(id, name.trim(), color, ts));
                        }
                    }
                    if (!remoteTags.isEmpty()) {
                        AppExecutors.getInstance().diskIO().execute(() -> {
                            for (ChatTagEntity t : remoteTags) {
                                tagDao.upsertTagPreservingRefs(t);
                            }
                        });
                    }
                });

        assignmentsListener = firestore.collection(COL_USERS)
                .document(uid)
                .collection(SUBCOL_TAG_ASSIGNMENTS)
                .addSnapshotListener((snap, error) -> {
                    if (error != null || snap == null || snap.isEmpty()) {
                        return;
                    }
                    List<DocumentSnapshot> docs = snap.getDocuments();
                    AppExecutors.getInstance().diskIO().execute(() -> {
                        for (DocumentSnapshot doc : docs) {
                            String chatId = doc.getId();
                            if (chatDao.getChatByIdSync(chatId) == null) {
                                continue;
                            }
                            Object raw = doc.get("tagIds");
                            if (!(raw instanceof List<?>)) {
                                continue;
                            }
                            List<String> validTagIds = new ArrayList<>();
                            for (Object entry : (List<?>) raw) {
                                if (entry instanceof String) {
                                    String tagId = (String) entry;
                                    if (tagDao.getTagByIdSync(tagId) != null) {
                                        validTagIds.add(tagId);
                                    }
                                }
                            }
                            tagDao.replaceTagsForChat(chatId, validTagIds);
                        }
                    });
                });
    }

    public void stopRealtimeSync() {
        if (tagsListener != null) {
            tagsListener.remove();
            tagsListener = null;
        }
        if (assignmentsListener != null) {
            assignmentsListener.remove();
            assignmentsListener = null;
        }
    }

    private void pushTagToFirestore(@NonNull ChatTagEntity tag) {
        FirebaseUser user = firebaseAuth.getCurrentUser();
        if (user == null) {
            return;
        }
        Map<String, Object> data = new HashMap<>();
        data.put("tagId", tag.getTagId());
        data.put("name", tag.getName());
        data.put("colorInt", tag.getColorInt());
        data.put("createdAt", tag.getCreatedAt());
        firestore.collection(COL_USERS)
                .document(user.getUid())
                .collection(SUBCOL_CHAT_TAGS)
                .document(tag.getTagId())
                .set(data, SetOptions.merge())
                .addOnFailureListener(e -> Log.w(TAG, "Skip Firestore tag push sync", e));
    }
}
