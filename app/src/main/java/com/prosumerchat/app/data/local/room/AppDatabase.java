package com.prosumerchat.app.data.local.room;

import android.content.Context;
import android.os.Looper;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.room.Database;
import androidx.room.Room;
import androidx.room.RoomDatabase;
import androidx.room.migration.Migration;
import androidx.sqlite.db.SupportSQLiteDatabase;

import com.prosumerchat.app.data.local.room.dao.MediaCacheDao;
import com.prosumerchat.app.data.local.room.dao.UserDao;
import com.prosumerchat.app.data.local.room.entity.MediaCacheEntity;
import com.prosumerchat.app.data.local.room.entity.UserEntity;
import com.prosumerchat.app.security.TinkKeysetManager;
import com.prosumerchat.app.util.AppExecutors;

import net.zetetic.database.sqlcipher.SupportOpenHelperFactory;

/**
 * AppDatabase — Room database dùng SQLCipher để mã hóa toàn bộ DB bằng raw 256-bit key.
 *
 * !!! File này dễ conflict — ai thêm Entity/DAO/Migration phải báo nhóm trước !!!
 *
 * Lịch sử schema (đã thống nhất lại sau khi gộp 2 nhánh phân kỳ của Dev C và Dev A/Dev B):
 * - v1 (Tuần 1 - Dev C): ChatEntity, MessageEntity, OutboxEntity, ReceiptEntity
 * - v1→v2 (Tuần 3 - Dev C, MIGRATION_1_2): Bổ sung field Outbox trên MessageEntity
 *   (clientTempId, localSeq, retryCount, lastAttemptTimestamp) và hoàn thiện OutboxEntity.
 * - v2→v3 (Dev A, MIGRATION_2_3): Tích hợp UserEntity (bảng "users"), SQL đã được Dev A
 *   xác nhận khớp 100% với UserEntity.java.
 * - v3→v4 (Dev B, MIGRATION_3_4): Tích hợp FriendEntity (bảng "friends"). Lưu ý: migration
 *   này ban đầu Dev B viết là MIGRATION_1_2 trên nhánh riêng (vì nhánh đó chỉ có UserEntity ở
 *   v1 và FriendEntity thêm ở v2) — khi gộp đã đổi số version thành 3→4 cho khớp timeline
 *   chung, SQL bên trong giữ nguyên không đổi.
 *
 * Danh sách Entity chưa tích hợp (TODO cho từng Dev):
 * - Dev A: SessionEntity (nếu cần)
 * - Dev D: MediaCacheEntity
 *
 * !!! Trước khi build bản này: mọi người cần Clear Data / gỡ cài app trên thiết bị test,
 * vì version nhảy thẳng lên v4 và có các migration mới chưa từng chạy thật. !!!
 */
@Database(
        entities = {
                ChatEntity.class,
                MessageEntity.class,
                OutboxEntity.class,
                ReceiptEntity.class,
                UserEntity.class,
                FriendEntity.class,
                ChatMemberEntity.class,
                PinnedMessageEntity.class,
                MediaCacheEntity.class,
                ChatTagEntity.class,
                ChatTagCrossRef.class,
                HiddenMessageEntity.class,
                TaskEntity.class
        },
        version = 14,
        exportSchema = true
)
public abstract class AppDatabase extends RoomDatabase {

    public static final String DATABASE_NAME = "prosumerchat.db";

    // ── Dev C DAOs (Tuần 1-3) ──────────────────────────────────
    public abstract ChatDao chatDao();
    public abstract MessageDao messageDao();
    public abstract OutboxDao outboxDao();
    public abstract ReceiptDao receiptDao();

    // ── Dev A DAO ────────────────────────────────────────────
    public abstract UserDao userDao();

    // ── Dev B DAO ────────────────────────────────────────────
    public abstract FriendDao friendDao();

    // ── Phân hệ 4: Group & Pin DAOs ──────────────────────────
    public abstract ChatMemberDao chatMemberDao();
    public abstract PinnedMessageDao pinnedMessageDao();

    // ── Dev D: Media Cache DAO ───────────────────────────────
    public abstract MediaCacheDao mediaCacheDao();

    // ── Chat Tagging DAO (Many-to-Many chats ↔ chat_tags) ───
    public abstract ChatTagDao chatTagDao();

    // ── Đợt 7: Hidden Messages DAO (Gỡ ở phía tôi) ──────────
    public abstract HiddenMessageDao hiddenMessageDao();

    // ── Thẻ 7: giao việc trong chat ──
    public abstract TaskDao taskDao();

    /**
     * Migration v1 → v2 (Dev C): bổ sung field Outbox trên messages + hoàn thiện bảng outbox.
     */
    public static final Migration MIGRATION_1_2 = new Migration(1, 2) {
        @Override
        public void migrate(@NonNull SupportSQLiteDatabase db) {
            db.execSQL("ALTER TABLE messages ADD COLUMN clientTempId TEXT");
            db.execSQL("ALTER TABLE messages ADD COLUMN localSeq INTEGER NOT NULL DEFAULT 0");
            db.execSQL("ALTER TABLE messages ADD COLUMN retryCount INTEGER NOT NULL DEFAULT 0");
            db.execSQL("ALTER TABLE messages ADD COLUMN lastAttemptTimestamp INTEGER NOT NULL DEFAULT 0");

            db.execSQL("DROP TABLE IF EXISTS outbox");
            db.execSQL("CREATE TABLE IF NOT EXISTS outbox ("
                    + "id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, "
                    + "clientTempId TEXT NOT NULL, "
                    + "chatId TEXT NOT NULL, "
                    + "localSeq INTEGER NOT NULL, "
                    + "kind TEXT, "
                    + "content TEXT, "
                    + "status TEXT, "
                    + "retryCount INTEGER NOT NULL, "
                    + "lastAttemptTimestamp INTEGER NOT NULL, "
                    + "nextRetryAt INTEGER NOT NULL)");
            db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS index_outbox_clientTempId ON outbox (clientTempId)");
            db.execSQL("CREATE INDEX IF NOT EXISTS index_outbox_chatId_localSeq ON outbox (chatId, localSeq)");
        }
    };

    /**
     * Migration v2 → v3 (Dev A): tạo bảng "users". SQL khớp 100% với UserEntity.java,
     * đã được Dev A xác nhận. Không có mệnh đề DEFAULT vì UserEntity không khai báo
     * @ColumnInfo(defaultValue = ...) trên bất kỳ field nào — toàn bộ ghi dữ liệu đi qua
     * insertOrUpdate(UserEntity) nên không cần default ở tầng SQLite.
     */
    public static final Migration MIGRATION_2_3 = new Migration(2, 3) {
        @Override
        public void migrate(@NonNull SupportSQLiteDatabase db) {
            db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `users` ("
                            + "`user_id` TEXT NOT NULL, "
                            + "`username` TEXT NOT NULL, "
                            + "`display_name` TEXT NOT NULL, "
                            + "`nickname` TEXT, "
                            + "`avatar_url` TEXT, "
                            + "`bio` TEXT, "
                            + "`email` TEXT NOT NULL, "
                            + "`phone_number` TEXT, "
                            + "`birthday` TEXT, "
                            + "`is_online` INTEGER NOT NULL, "
                            + "`last_seen` INTEGER NOT NULL, "
                            + "`email_verified` INTEGER NOT NULL, "
                            + "`avatar_visibility` TEXT NOT NULL, "
                            + "`last_seen_visibility` TEXT NOT NULL, "
                            + "`read_receipts_enabled` INTEGER NOT NULL, "
                            + "`allow_find_by_phone` INTEGER NOT NULL, "
                            + "`updated_at` INTEGER NOT NULL, "
                            + "PRIMARY KEY(`user_id`))"
            );
            db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_users_username` ON `users` (`username`)"
            );
        }
    };

    /**
     * Migration v3 → v4 (Dev B): tạo bảng "friends". Đổi số version từ bản gốc của Dev B
     * (MIGRATION_1_2 trên nhánh riêng) sang 3→4 cho khớp timeline chung — SQL giữ nguyên
     * không đổi.
     */
    public static final Migration MIGRATION_3_4 = new Migration(3, 4) {
        @Override
        public void migrate(@NonNull SupportSQLiteDatabase db) {
            db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `friends` ("
                            + "`friendship_id` TEXT NOT NULL, "
                            + "`current_user_id` TEXT NOT NULL, "
                            + "`friend_user_id` TEXT NOT NULL, "
                            + "`friend_display_name` TEXT NOT NULL, "
                            + "`friend_email` TEXT, "
                            + "`friend_avatar_url` TEXT, "
                            + "`friend_bio` TEXT, "
                            + "`status` TEXT NOT NULL, "
                            + "`created_at` INTEGER NOT NULL, "
                            + "`updated_at` INTEGER NOT NULL, "
                            + "PRIMARY KEY(`friendship_id`))"
            );
            db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_friends_current_user_id_friend_user_id` "
                            + "ON `friends` (`current_user_id`, `friend_user_id`)"
            );
            db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_friends_current_user_id_status` "
                            + "ON `friends` (`current_user_id`, `status`)"
            );
            db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_friends_friend_display_name` "
                            + "ON `friends` (`friend_display_name`)"
            );
        }
    };

    /**
     * Migration v4 → v5 (Phân hệ 4): tạo bảng "chat_members" (RBAC) và "pinned_messages" (Ghim tin).
     */
    public static final Migration MIGRATION_4_5 = new Migration(4, 5) {
        @Override
        public void migrate(@NonNull SupportSQLiteDatabase db) {
            db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `chat_members` ("
                            + "`chat_id` TEXT NOT NULL, "
                            + "`user_id` TEXT NOT NULL, "
                            + "`display_name` TEXT NOT NULL, "
                            + "`avatar_url` TEXT, "
                            + "`role` TEXT NOT NULL, "
                            + "`joined_at` INTEGER NOT NULL, "
                            + "PRIMARY KEY(`chat_id`, `user_id`))"
            );
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_chat_members_chat_id` ON `chat_members` (`chat_id`)");
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_chat_members_user_id` ON `chat_members` (`user_id`)");

            db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `pinned_messages` ("
                            + "`chat_id` TEXT NOT NULL, "
                            + "`message_id` TEXT NOT NULL, "
                            + "`content_preview` TEXT NOT NULL, "
                            + "`pinned_by` TEXT NOT NULL, "
                            + "`pinned_at` INTEGER NOT NULL, "
                            + "PRIMARY KEY(`chat_id`, `message_id`))"
            );
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_pinned_messages_chat_id_pinned_at` ON `pinned_messages` (`chat_id`, `pinned_at`)");
        }
    };

    /**
     * Migration v5 → v6 (Hợp nhất schema Dev D):
     * - Bổ sung 14 cột media/voice/reply/reaction/edit/recall & 2 index trên bảng "messages".
     * - Bổ sung 6 cột media upload 2 giai đoạn trên bảng "outbox".
     * - Tạo bảng "media_cache" (MediaCacheEntity) kèm 2 index.
     */
    public static final Migration MIGRATION_5_6 = new Migration(5, 6) {
        @Override
        public void migrate(@NonNull SupportSQLiteDatabase db) {
            db.execSQL("ALTER TABLE messages ADD COLUMN type TEXT NOT NULL DEFAULT 'TEXT'");
            db.execSQL("ALTER TABLE messages ADD COLUMN mediaId TEXT");
            db.execSQL("ALTER TABLE messages ADD COLUMN mediaUrl TEXT");
            db.execSQL("ALTER TABLE messages ADD COLUMN thumbnailBase64 TEXT");
            db.execSQL("ALTER TABLE messages ADD COLUMN localCachePath TEXT");
            db.execSQL("ALTER TABLE messages ADD COLUMN fileName TEXT");
            db.execSQL("ALTER TABLE messages ADD COLUMN fileSize INTEGER NOT NULL DEFAULT 0");
            db.execSQL("ALTER TABLE messages ADD COLUMN mimeType TEXT");
            db.execSQL("ALTER TABLE messages ADD COLUMN voiceDurationMs INTEGER NOT NULL DEFAULT 0");
            db.execSQL("ALTER TABLE messages ADD COLUMN waveformData TEXT");
            db.execSQL("ALTER TABLE messages ADD COLUMN replyToMessageId TEXT");
            db.execSQL("ALTER TABLE messages ADD COLUMN reactionsJson TEXT");
            db.execSQL("ALTER TABLE messages ADD COLUMN isEdited INTEGER NOT NULL DEFAULT 0");
            db.execSQL("ALTER TABLE messages ADD COLUMN isRecalled INTEGER NOT NULL DEFAULT 0");
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_messages_mediaId` ON `messages` (`mediaId`)");
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_messages_chatId_timestamp` ON `messages` (`chatId`, `timestamp`)");

            db.execSQL("ALTER TABLE outbox ADD COLUMN mediaId TEXT");
            db.execSQL("ALTER TABLE outbox ADD COLUMN mediaUrl TEXT");
            db.execSQL("ALTER TABLE outbox ADD COLUMN localFilePath TEXT");
            db.execSQL("ALTER TABLE outbox ADD COLUMN mimeType TEXT");
            db.execSQL("ALTER TABLE outbox ADD COLUMN resourceType TEXT");
            db.execSQL("ALTER TABLE outbox ADD COLUMN isHdImage INTEGER NOT NULL DEFAULT 0");

            db.execSQL("CREATE TABLE IF NOT EXISTS `media_cache` ("
                    + "`cacheKey` TEXT NOT NULL, "
                    + "`mediaId` TEXT, "
                    + "`chatId` TEXT NOT NULL, "
                    + "`mediaType` TEXT NOT NULL, "
                    + "`localPath` TEXT NOT NULL, "
                    + "`fileSize` INTEGER NOT NULL, "
                    + "`lastAccessedAt` INTEGER NOT NULL, "
                    + "`isPinnedOffline` INTEGER NOT NULL, "
                    + "PRIMARY KEY(`cacheKey`))");
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_media_cache_chatId` ON `media_cache` (`chatId`)");
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_media_cache_isPinnedOffline_lastAccessedAt` ON `media_cache` (`isPinnedOffline`, `lastAccessedAt`)");
        }
    };

    /**
     * Migration v6 → v7: tạo bảng nhãn hội thoại "chat_tags" và bảng liên kết nhiều-nhiều "chat_tag_cross_ref".
     */
    public static final Migration MIGRATION_6_7 = new Migration(6, 7) {
        @Override
        public void migrate(@NonNull SupportSQLiteDatabase db) {
            db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `chat_tags` ("
                            + "`tagId` TEXT NOT NULL, "
                            + "`name` TEXT NOT NULL, "
                            + "`colorInt` INTEGER NOT NULL, "
                            + "`createdAt` INTEGER NOT NULL, "
                            + "PRIMARY KEY(`tagId`))"
            );
            db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `chat_tag_cross_ref` ("
                            + "`chatId` TEXT NOT NULL, "
                            + "`tagId` TEXT NOT NULL, "
                            + "PRIMARY KEY(`chatId`, `tagId`), "
                            + "FOREIGN KEY(`chatId`) REFERENCES `chats`(`chatId`) ON UPDATE NO ACTION ON DELETE CASCADE, "
                            + "FOREIGN KEY(`tagId`) REFERENCES `chat_tags`(`tagId`) ON UPDATE NO ACTION ON DELETE CASCADE)"
            );
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_chat_tag_cross_ref_chatId` ON `chat_tag_cross_ref` (`chatId`)");
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_chat_tag_cross_ref_tagId` ON `chat_tag_cross_ref` (`tagId`)");
        }
    };

    /**
     * Migration v7 → v8: bổ sung cột mutedUntil (thời điểm hết hạn tắt thông báo) trên bảng chats.
     */
    public static final Migration MIGRATION_7_8 = new Migration(7, 8) {
        @Override
        public void migrate(@NonNull SupportSQLiteDatabase db) {
            db.execSQL("ALTER TABLE chats ADD COLUMN mutedUntil INTEGER NOT NULL DEFAULT 0");
        }
    };

    /**
     * Migration v8 → v9 (Thẻ 1): bổ sung metadata trích dẫn trả lời và cờ chuyển tiếp trên bảng messages.
     */
    public static final Migration MIGRATION_8_9 = new Migration(8, 9) {
        @Override
        public void migrate(@NonNull SupportSQLiteDatabase db) {
            db.execSQL("ALTER TABLE messages ADD COLUMN replyToSenderName TEXT");
            db.execSQL("ALTER TABLE messages ADD COLUMN replyToPreview TEXT");
            db.execSQL("ALTER TABLE messages ADD COLUMN isForwarded INTEGER NOT NULL DEFAULT 0");
        }
    };

    /**
     * Migration v9 → v10 (Thẻ 2): bổ sung cột isNoForward (chặn sao chép & chuyển tiếp) trên bảng chats.
     */
    public static final Migration MIGRATION_9_10 = new Migration(9, 10) {
        @Override
        public void migrate(@NonNull SupportSQLiteDatabase db) {
            db.execSQL("ALTER TABLE chats ADD COLUMN isNoForward INTEGER NOT NULL DEFAULT 0");
        }
    };

    /**
     * Migration v10 → v11 (Đợt 7): tạo bảng hidden_messages phục vụ "Gỡ ở phía tôi".
     */
    public static final Migration MIGRATION_10_11 = new Migration(10, 11) {
        @Override
        public void migrate(@NonNull SupportSQLiteDatabase db) {
            db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `hidden_messages` ("
                            + "`messageId` TEXT NOT NULL, "
                            + "`chatId` TEXT NOT NULL, "
                            + "`hiddenAt` INTEGER NOT NULL, "
                            + "PRIMARY KEY(`messageId`))"
            );
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_hidden_messages_chatId` ON `hidden_messages` (`chatId`)");
        }
    };

    /**
     * Migration v11 → v12 (Đợt 10): bổ sung thông tin album và kích thước ảnh gốc trên bảng messages.
     */
    public static final Migration MIGRATION_11_12 = new Migration(11, 12) {
        @Override
        public void migrate(@NonNull SupportSQLiteDatabase db) {
            db.execSQL("ALTER TABLE messages ADD COLUMN albumId TEXT");
            db.execSQL("ALTER TABLE messages ADD COLUMN albumIndex INTEGER NOT NULL DEFAULT 0");
            db.execSQL("ALTER TABLE messages ADD COLUMN albumCount INTEGER NOT NULL DEFAULT 0");
            db.execSQL("ALTER TABLE messages ADD COLUMN mediaWidth INTEGER NOT NULL DEFAULT 0");
            db.execSQL("ALTER TABLE messages ADD COLUMN mediaHeight INTEGER NOT NULL DEFAULT 0");
        }
    };

    /**
     * Thẻ 5 (v12 -> v13): cột isDocPinned cho tài liệu được ghim trong Kho file nhóm.
     */
    public static final Migration MIGRATION_12_13 = new Migration(12, 13) {
        @Override
        public void migrate(@NonNull SupportSQLiteDatabase db) {
            db.execSQL("ALTER TABLE messages ADD COLUMN isDocPinned INTEGER NOT NULL DEFAULT 0");
        }
    };

    /** Thẻ 7: phải trùng createSql của bảng tasks trong schemas/14.json (AppDatabaseSchemaTest kiểm tra). */
    public static final String SQL_CREATE_TASKS = "CREATE TABLE IF NOT EXISTS `tasks` (`taskId` TEXT NOT NULL, `chatId` TEXT NOT NULL, `title` TEXT NOT NULL, `description` TEXT, `assignerId` TEXT NOT NULL, `assignerName` TEXT, `assigneeId` TEXT NOT NULL, `assigneeName` TEXT, `batchId` TEXT,"
            + " `dueAt` INTEGER NOT NULL, `dueZoneId` TEXT, `status` TEXT NOT NULL,"
            + " `declineReason` TEXT, `lastActorId` TEXT, `lastActorName` TEXT, `sourceMessageId` TEXT,"
            + " `statusChangedAt` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, `pendingSync` INTEGER NOT NULL, PRIMARY KEY(`taskId`))";

    /**
     * Thẻ 7 (v13 -> v14): bảng tasks (giao việc trong chat), cột taskId / taskBatchId trên messages,
     * cột adminOnlyTasks trên chats.
     */
    public static final Migration MIGRATION_13_14 = new Migration(13, 14) {
        @Override
        public void migrate(@NonNull SupportSQLiteDatabase db) {
            db.execSQL(SQL_CREATE_TASKS);
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_tasks_chatId` ON `tasks` (`chatId`)");
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_tasks_assigneeId` ON `tasks` (`assigneeId`)");
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_tasks_batchId` ON `tasks` (`batchId`)");
            db.execSQL("ALTER TABLE messages ADD COLUMN taskId TEXT");
            db.execSQL("ALTER TABLE messages ADD COLUMN taskBatchId TEXT");
            db.execSQL("ALTER TABLE chats ADD COLUMN adminOnlyTasks INTEGER NOT NULL DEFAULT 0");
        }
    };

    // ── Singleton ──────────────────────────────────────────────
    private static volatile AppDatabase INSTANCE;
    private static volatile boolean sSqlCipherLoaded = false;
    private static final Object NATIVE_LOAD_LOCK = new Object();

    /**
     * Load native library {@code libsqlcipher.so} an toàn một lần duy nhất.
     */
    public static void ensureSqlCipherLoaded() {
        if (sSqlCipherLoaded) {
            return;
        }
        synchronized (NATIVE_LOAD_LOCK) {
            if (!sSqlCipherLoaded) {
                System.loadLibrary("sqlcipher");
                sSqlCipherLoaded = true;
            }
        }
    }

    /**
     * Lấy singleton {@link AppDatabase}, tự động lấy raw 256-bit key từ {@link TinkKeysetManager}.
     * Lần khởi tạo đầu tiên bắt buộc gọi trên background thread (không chạy trên Main Thread).
     */
    @NonNull
    public static AppDatabase getInstance(@NonNull Context context) {
        if (INSTANCE != null) {
            return INSTANCE;
        }
        assertBackgroundThreadForInit();
        byte[] passphrase = TinkKeysetManager.getDatabasePassphrase(context);
        return getInstance(context, passphrase);
    }

    /**
     * Lấy singleton {@link AppDatabase} với passphrase cung cấp sẵn (raw 256-bit key).
     * Lần khởi tạo đầu tiên bắt buộc gọi trên background thread.
     */
    @NonNull
    public static AppDatabase getInstance(@NonNull Context context, @NonNull byte[] passphrase) {
        if (INSTANCE == null) {
            assertBackgroundThreadForInit();
            synchronized (AppDatabase.class) {
                if (INSTANCE == null) {
                    ensureSqlCipherLoaded();
                    SupportOpenHelperFactory factory = new SupportOpenHelperFactory(passphrase);

                    INSTANCE = Room.databaseBuilder(
                                    context.getApplicationContext(),
                                    AppDatabase.class,
                                    DATABASE_NAME
                            )
                            .openHelperFactory(factory)
                            .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9, MIGRATION_9_10, MIGRATION_10_11, MIGRATION_11_12, MIGRATION_12_13, MIGRATION_13_14)
                            .fallbackToDestructiveMigration(false)
                            .build();
                }
            }
        }
        return INSTANCE;
    }

    private static void assertBackgroundThreadForInit() {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            throw new IllegalStateException(
                    "AppDatabase must be initialized on a background thread (use AppExecutors.diskIO)");
        }
    }

    /**
     * Xóa toàn bộ dữ liệu trong tất cả bảng (phục vụ tùy chọn "Xóa dữ liệu cục bộ khi đăng xuất").
     * Phải được gọi trên background thread.
     */
    public void clearAllData() {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            throw new IllegalStateException("clearAllData() must be called on a background thread");
        }
        clearAllTables();
    }

    /**
     * Xóa toàn bộ dữ liệu cục bộ bất đồng bộ trên {@link AppExecutors#diskIO()}.
     */
    public void clearAllDataAsync(@Nullable Runnable onComplete) {
        AppExecutors.getInstance().diskIO().execute(() -> {
            clearAllTables();
            if (onComplete != null) {
                AppExecutors.getInstance().mainThread().execute(onComplete);
            }
        });
    }
}
