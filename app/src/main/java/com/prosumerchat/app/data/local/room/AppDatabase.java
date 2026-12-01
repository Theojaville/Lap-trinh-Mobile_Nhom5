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

import com.prosumerchat.app.data.local.room.dao.UserDao;
import com.prosumerchat.app.data.local.room.entity.UserEntity;
import com.prosumerchat.app.security.TinkKeysetManager;
import com.prosumerchat.app.util.AppExecutors;

import net.zetetic.database.sqlcipher.SupportOpenHelperFactory;

/**
 * AppDatabase — Room database dùng SQLCipher để mã hóa toàn bộ DB bằng raw 256-bit key.
 *
 * !!! File này dễ conflict — ai thêm Entity/DAO/Migration phải báo nhóm trước !!!
 *
 * Lịch sử schema:
 * - v1 (Tuần 1 - Dev C): ChatEntity, MessageEntity, OutboxEntity, ReceiptEntity
 * - v2 (Tuần 3 - Dev C): Bổ sung field Outbox trên MessageEntity (clientTempId, localSeq,
 *   retryCount, lastAttemptTimestamp) và hoàn thiện OutboxEntity.
 * - v3 (Dev A): Tích hợp UserEntity.
 *   !!! TODO: cần Dev A xác nhận cấu trúc bảng UserEntity (tên cột, kiểu dữ liệu) để viết
 *   MIGRATION_2_3 chính xác bên dưới — hiện đang để placeholder, CHƯA được dùng thật. !!!
 *
 * Danh sách Entity chưa tích hợp (TODO cho từng Dev):
 * - Dev A: SessionEntity
 * - Dev B: FriendshipEntity
 * - Dev D: MediaCacheEntity
 */
@Database(
        entities = {
                ChatEntity.class,
                MessageEntity.class,
                OutboxEntity.class,
                ReceiptEntity.class,
                UserEntity.class
                // TODO Dev A: Thêm SessionEntity.class
                // TODO Dev B: Thêm FriendshipEntity.class
                // TODO Dev D: Thêm MediaCacheEntity.class
        },
        version = 3,
        exportSchema = false
)
public abstract class AppDatabase extends RoomDatabase {

    private static final String DATABASE_NAME = "prosumerchat.db";

    // ── Dev C DAOs (Tuần 1-3) ──────────────────────────────────
    public abstract ChatDao chatDao();
    public abstract MessageDao messageDao();
    public abstract OutboxDao outboxDao();
    public abstract ReceiptDao receiptDao();

    // ── Dev A DAO ────────────────────────────────────────────
    public abstract UserDao userDao();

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

    // TODO: MIGRATION_2_3 — chờ Dev A xác nhận cấu trúc bảng "users" (CREATE TABLE users (...))
    // trước khi viết, KHÔNG tự đoán tên cột.
    // public static final Migration MIGRATION_2_3 = new Migration(2, 3) {
    //     @Override
    //     public void migrate(@NonNull SupportSQLiteDatabase db) {
    //         db.execSQL("CREATE TABLE IF NOT EXISTS users (...)");
    //     }
    // };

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
     * Lấy instance AppDatabase (singleton, thread-safe), tự lấy passphrase từ TinkKeysetManager.
     * Bắt buộc gọi trên background thread ở lần khởi tạo đầu tiên.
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
                            .addMigrations(MIGRATION_1_2 /*, MIGRATION_2_3 khi đã viết xong */)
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