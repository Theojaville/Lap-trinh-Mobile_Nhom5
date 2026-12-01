package com.prosumerchat.app.data.local.room;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.room.Database;
import androidx.room.Room;
import androidx.room.RoomDatabase;
import androidx.room.migration.Migration;
import androidx.sqlite.db.SupportSQLiteDatabase;

import net.zetetic.database.sqlcipher.SupportOpenHelperFactory;

/**
 * AppDatabase — Room database dùng SQLCipher để mã hóa toàn bộ DB.
 *
 * !!! File này dễ conflict — ai thêm Entity/DAO/Migration phải báo nhóm trước !!!
 *
 * Lịch sử schema:
 * - v1 (Tuần 1): ChatEntity, MessageEntity, OutboxEntity, ReceiptEntity
 * - v2 (Tuần 3 - Dev C): Bổ sung field Outbox trên MessageEntity (clientTempId, localSeq, retryCount,
 *   lastAttemptTimestamp) và hoàn thiện OutboxEntity (clientTempId, chatId, localSeq, kind, content,
 *   status, retryCount, lastAttemptTimestamp, nextRetryAt).
 *
 * Danh sách Entity chưa tích hợp (TODO cho từng Dev):
 * - Dev A (Tuần 2): UserEntity, SessionEntity
 * - Dev B (Tuần 2): FriendshipEntity
 * - Dev D (Tuần 3): MediaCacheEntity
 */
@Database(
    entities = {
        ChatEntity.class,
        MessageEntity.class,
        OutboxEntity.class,
        ReceiptEntity.class
        // TODO Dev A (Tuần 2): Thêm UserEntity.class
        // TODO Dev B (Tuần 2): Thêm FriendshipEntity.class
        // TODO Dev D (Tuần 3): Thêm MediaCacheEntity.class
    },
    version = 2,
    exportSchema = false
)
public abstract class AppDatabase extends RoomDatabase {

    // ── Dev C DAOs (Tuần 1-3) ──────────────────────────────────
    public abstract ChatDao chatDao();
    public abstract MessageDao messageDao();
    public abstract OutboxDao outboxDao();
    public abstract ReceiptDao receiptDao();

    // TODO Dev A: UserDao userDao();
    // TODO Dev B: FriendshipDao friendshipDao();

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

    // ── Singleton ──────────────────────────────────────────────
    private static volatile AppDatabase INSTANCE;

    /**
     * Lấy instance AppDatabase (singleton, thread-safe).
     *
     * @param context    Application context
     * @param passphrase Key mã hóa SQLCipher (lấy từ TinkKeysetManager, KHÔNG hardcode)
     */
    public static AppDatabase getInstance(Context context, byte[] passphrase) {
        if (INSTANCE == null) {
            synchronized (AppDatabase.class) {
                if (INSTANCE == null) {
                    System.loadLibrary("sqlcipher");
                    SupportOpenHelperFactory factory = new SupportOpenHelperFactory(passphrase);

                    INSTANCE = Room.databaseBuilder(
                                context.getApplicationContext(),
                                AppDatabase.class,
                                "prosumerchat.db"
                            )
                            .openHelperFactory(factory)
                            .addMigrations(MIGRATION_1_2)
                            .fallbackToDestructiveMigration(false)
                            .build();
                }
            }
        }
        return INSTANCE;
    }
}
