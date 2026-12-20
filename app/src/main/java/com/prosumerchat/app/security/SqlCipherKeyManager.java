package com.prosumerchat.app.security;

import android.content.Context;

import androidx.annotation.NonNull;

import java.security.SecureRandom;

/**
 * Sinh và bảo vệ Raw Key 256-bit (32 bytes) cho SQLCipher 4.6+ (AES-256).
 * Không dùng PBKDF2 passphrase để mở DB nhanh (Cold Start < 1.5s theo NFR-01 & FR-07.01).
 */
public final class SqlCipherKeyManager {
    private static final String PREF_DB_RAW_KEY = "sqlcipher_raw_key_256";
    private static final int KEY_LENGTH_BYTES = 32;

    private SqlCipherKeyManager() {
    }

    @NonNull
    public static byte[] getOrCreateDatabaseKey(@NonNull Context context) {
        TinkPreferencesManager prefs = TinkPreferencesManager.getInstance(context);
        byte[] existing = prefs.getEncryptedBytes(PREF_DB_RAW_KEY);
        if (existing != null && existing.length == KEY_LENGTH_BYTES) {
            return existing;
        }
        byte[] freshKey = new byte[KEY_LENGTH_BYTES];
        new SecureRandom().nextBytes(freshKey);
        prefs.putEncryptedBytes(PREF_DB_RAW_KEY, freshKey);
        return freshKey;
    }
}
