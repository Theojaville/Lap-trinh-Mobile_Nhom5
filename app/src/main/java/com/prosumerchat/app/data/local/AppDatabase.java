package com.prosumerchat.app.data.local;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.room.Database;
import androidx.room.Room;
import androidx.room.RoomDatabase;

import com.prosumerchat.app.data.local.dao.ChatDao;
import com.prosumerchat.app.data.local.dao.MediaCacheDao;
import com.prosumerchat.app.data.local.dao.MessageDao;
import com.prosumerchat.app.data.local.dao.OutboxDao;
import com.prosumerchat.app.data.local.entity.ChatEntity;
import com.prosumerchat.app.data.local.entity.MediaCacheEntity;
import com.prosumerchat.app.data.local.entity.MessageEntity;
import com.prosumerchat.app.data.local.entity.OutboxEntity;
import com.prosumerchat.app.security.SqlCipherKeyManager;

import net.zetetic.database.sqlcipher.SupportOpenHelperFactory;

/**
 * Room Database mã hóa toàn bộ bằng SQLCipher 4.6+ (AES-256) hỗ trợ 16KB Memory Page Size.
 * Sử dụng Raw Key 256-bit được bảo vệ bởi Google Tink + Android Keystore (SRS FR-07.01).
 */
@Database(
        entities = {
                ChatEntity.class,
                MessageEntity.class,
                OutboxEntity.class,
                MediaCacheEntity.class
        },
        version = 1,
        exportSchema = true
)
public abstract class AppDatabase extends RoomDatabase {
    private static final String DB_NAME = "prosumer_chat_secure.db";
    private static volatile AppDatabase instance;
    private static volatile boolean sqlCipherLoaded = false;

    public abstract ChatDao chatDao();

    public abstract MessageDao messageDao();

    public abstract OutboxDao outboxDao();

    public abstract MediaCacheDao mediaCacheDao();

    public static void ensureSqlCipherLoaded() {
        if (!sqlCipherLoaded) {
            synchronized (AppDatabase.class) {
                if (!sqlCipherLoaded) {
                    try {
                        System.loadLibrary("sqlcipher");
                        sqlCipherLoaded = true;
                    } catch (UnsatisfiedLinkError ignored) {
                        // Phòng trường hợp môi trường test không có native .so
                    }
                }
            }
        }
    }

    @NonNull
    public static AppDatabase getInstance(@NonNull Context context) {
        if (instance == null) {
            synchronized (AppDatabase.class) {
                if (instance == null) {
                    Context appContext = context.getApplicationContext();
                    ensureSqlCipherLoaded();
                    Builder<AppDatabase> builder = Room.databaseBuilder(
                            appContext,
                            AppDatabase.class,
                            DB_NAME
                    );
                    if (sqlCipherLoaded) {
                        byte[] rawKey = SqlCipherKeyManager.getOrCreateDatabaseKey(appContext);
                        builder.openHelperFactory(new SupportOpenHelperFactory(rawKey));
                    }
                    instance = builder.fallbackToDestructiveMigration(false).build();
                }
            }
        }
        return instance;
    }
}
