package com.prosumerchat.app.data.remote;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.android.gms.tasks.Tasks;
import com.google.firebase.firestore.DocumentReference;
import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.FieldValue;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.SetOptions;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * Quản lý chống trùng lặp tệp (Deduplication) & đếm tham chiếu refCount trong Firestore /media_objects/{sha256}
 * theo SRS FR-05.02 & mục 4.1:
 * - Nếu sha256 đã tồn tại (chưa orphan) -> tái sử dụng downloadUrl & tăng refCount + 1, KHÔNG upload lại Cloudinary.
 * - Khi Forward tin media -> gọi incrementRefCount(sha256).
 * - Khi Recall tin media -> gọi decrementRefCount(sha256) (nếu refCount == 0 đánh dấu isOrphan = true).
 */
public final class MediaDeduplicationRepository {
    private static final String COLLECTION_MEDIA_OBJECTS = "media_objects";
    private static final long TIMEOUT_SECONDS = 15L;

    public static final class MediaObjectRecord {
        @NonNull
        public final String hash;
        @NonNull
        public final String cloudinaryPublicId;
        @NonNull
        public final String downloadUrl;
        @Nullable
        public final String fileName;
        public final long fileSize;
        @Nullable
        public final String mimeType;
        public final long refCount;
        public final boolean isOrphan;

        public MediaObjectRecord(@NonNull String hash,
                                 @NonNull String cloudinaryPublicId,
                                 @NonNull String downloadUrl,
                                 @Nullable String fileName,
                                 long fileSize,
                                 @Nullable String mimeType,
                                 long refCount,
                                 boolean isOrphan) {
            this.hash = hash;
            this.cloudinaryPublicId = cloudinaryPublicId;
            this.downloadUrl = downloadUrl;
            this.fileName = fileName;
            this.fileSize = fileSize;
            this.mimeType = mimeType;
            this.refCount = refCount;
            this.isOrphan = isOrphan;
        }
    }

    private final FirebaseFirestore firestore;

    public MediaDeduplicationRepository() {
        this(FirebaseFirestore.getInstance());
    }

    public MediaDeduplicationRepository(@NonNull FirebaseFirestore firestore) {
        this.firestore = firestore;
    }

    /**
     * Tìm bản ghi media_objects/{sha256} và nếu đã tồn tại bản ghi hợp lệ thì tăng refCount + 1 ngay trong transaction.
     * Trả về null nếu chưa có trên Firestore (cần upload lên Cloudinary).
     */
    @Nullable
    public MediaObjectRecord tryClaimExistingMediaBlocking(@NonNull String sha256) throws Exception {
        DocumentReference docRef = firestore.collection(COLLECTION_MEDIA_OBJECTS).document(sha256);
        return Tasks.await(
                firestore.runTransaction(transaction -> {
                    DocumentSnapshot snap = transaction.get(docRef);
                    if (!snap.exists()) {
                        return null;
                    }
                    String url = snap.getString("downloadUrl");
                    String publicId = snap.getString("cloudinaryPublicId");
                    Boolean orphan = snap.getBoolean("isOrphan");
                    if (url == null || !url.startsWith("https://res.cloudinary.com/")
                            || Boolean.TRUE.equals(orphan)) {
                        return null;
                    }
                    long currentRef = snap.getLong("refCount") != null ? snap.getLong("refCount") : 0L;
                    long newRef = currentRef + 1L;
                    transaction.update(docRef, "refCount", newRef, "isOrphan", false);

                    return new MediaObjectRecord(
                            sha256,
                            publicId != null ? publicId : "",
                            url,
                            snap.getString("fileName"),
                            snap.getLong("fileSize") != null ? snap.getLong("fileSize") : 0L,
                            snap.getString("mimeType"),
                            newRef,
                            false
                    );
                }),
                TIMEOUT_SECONDS,
                TimeUnit.SECONDS
        );
    }

    /**
     * Tạo hoặc tăng refCount cho /media_objects/{sha256} sau khi upload Cloudinary thành công.
     */
    public void registerUploadedMediaBlocking(@NonNull String sha256,
                                            @NonNull String cloudinaryPublicId,
                                            @NonNull String downloadUrl,
                                            @Nullable String fileName,
                                            long fileSize,
                                            @Nullable String mimeType,
                                            @NonNull String uploaderId) throws Exception {
        DocumentReference docRef = firestore.collection(COLLECTION_MEDIA_OBJECTS).document(sha256);
        Tasks.await(
                firestore.runTransaction(transaction -> {
                    DocumentSnapshot snap = transaction.get(docRef);
                    if (snap.exists()) {
                        long currentRef = snap.getLong("refCount") != null ? snap.getLong("refCount") : 0L;
                        Map<String, Object> updates = new HashMap<>();
                        updates.put("refCount", currentRef + 1L);
                        updates.put("isOrphan", false);
                        updates.put("downloadUrl", downloadUrl);
                        updates.put("cloudinaryPublicId", cloudinaryPublicId);
                        transaction.set(docRef, updates, SetOptions.merge());
                    } else {
                        Map<String, Object> data = new HashMap<>();
                        data.put("hash", sha256);
                        data.put("cloudinaryPublicId", cloudinaryPublicId);
                        data.put("downloadUrl", downloadUrl);
                        data.put("fileName", fileName);
                        data.put("fileSize", fileSize);
                        data.put("mimeType", mimeType);
                        data.put("uploaderId", uploaderId);
                        data.put("refCount", 1L);
                        data.put("isOrphan", false);
                        data.put("createdAt", FieldValue.serverTimestamp());
                        transaction.set(docRef, data);
                    }
                    return null;
                }),
                TIMEOUT_SECONDS,
                TimeUnit.SECONDS
        );
    }

    /**
     * Gọi khi Forward tin nhắn media (không upload lại, chỉ tăng refCount + 1).
     */
    public void incrementRefCountBlocking(@NonNull String sha256) throws Exception {
        DocumentReference docRef = firestore.collection(COLLECTION_MEDIA_OBJECTS).document(sha256);
        Tasks.await(
                docRef.update("refCount", FieldValue.increment(1L), "isOrphan", false),
                TIMEOUT_SECONDS,
                TimeUnit.SECONDS
        );
    }

    /**
     * Gọi khi Recall tin nhắn media (giảm refCount - 1; nếu == 0 đánh dấu isOrphan = true).
     */
    public void decrementRefCountBlocking(@NonNull String sha256) throws Exception {
        DocumentReference docRef = firestore.collection(COLLECTION_MEDIA_OBJECTS).document(sha256);
        Tasks.await(
                firestore.runTransaction(transaction -> {
                    DocumentSnapshot snap = transaction.get(docRef);
                    if (!snap.exists()) {
                        return null;
                    }
                    long currentRef = snap.getLong("refCount") != null ? snap.getLong("refCount") : 0L;
                    long nextRef = Math.max(0L, currentRef - 1L);
                    transaction.update(docRef, "refCount", nextRef, "isOrphan", nextRef == 0L);
                    return null;
                }),
                TIMEOUT_SECONDS,
                TimeUnit.SECONDS
        );
    }
}
