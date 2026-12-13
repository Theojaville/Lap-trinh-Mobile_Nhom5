package com.prosumerchat.app.security;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Base64;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.crypto.tink.Aead;
import com.google.crypto.tink.KeyTemplates;
import com.google.crypto.tink.KeysetHandle;
import com.google.crypto.tink.RegistryConfiguration;
import com.google.crypto.tink.aead.AeadConfig;
import com.google.crypto.tink.integration.android.AndroidKeysetManager;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;

/**
 * Lưu trữ khóa và cấu hình nhạy cảm bằng SharedPreferences chuẩn kết hợp Google Tink AEAD
 * (Master Key nằm trong Android Keystore TEE/StrongBox).
 * 100% thuần Java, thay thế EncryptedSharedPreferences đã deprecated (theo SRS FR-01.02 & FR-07.01).
 */
public final class TinkPreferencesManager {
    private static final String KEYSET_NAME = "prosumer_tink_keyset";
    private static final String KEYSET_PREF_FILE = "prosumer_tink_keyset_prefs";
    private static final String DATA_PREF_FILE = "prosumer_secure_data_prefs";
    private static final String MASTER_KEY_URI = "android-keystore://prosumer_master_key";

    private static volatile TinkPreferencesManager instance;

    private final SharedPreferences dataPrefs;
    private final Aead aead;

    private TinkPreferencesManager(@NonNull Context context) {
        Context appContext = context.getApplicationContext();
        this.dataPrefs = appContext.getSharedPreferences(DATA_PREF_FILE, Context.MODE_PRIVATE);
        try {
            AeadConfig.register();
            KeysetHandle handle = new AndroidKeysetManager.Builder()
                    .withSharedPref(appContext, KEYSET_NAME, KEYSET_PREF_FILE)
                    .withKeyTemplate(KeyTemplates.get("AES256_GCM"))
                    .withMasterKeyUri(MASTER_KEY_URI)
                    .build()
                    .getKeysetHandle();
            this.aead = handle.getPrimitive(RegistryConfiguration.get(), Aead.class);
        } catch (GeneralSecurityException | java.io.IOException e) {
            throw new IllegalStateException("Không thể khởi tạo Google Tink AEAD", e);
        }
    }

    @NonNull
    public static TinkPreferencesManager getInstance(@NonNull Context context) {
        if (instance == null) {
            synchronized (TinkPreferencesManager.class) {
                if (instance == null) {
                    instance = new TinkPreferencesManager(context);
                }
            }
        }
        return instance;
    }

    public void putEncryptedBytes(@NonNull String key, @NonNull byte[] plainBytes) {
        try {
            byte[] cipher = aead.encrypt(plainBytes, key.getBytes(StandardCharsets.UTF_8));
            String encoded = Base64.encodeToString(cipher, Base64.NO_WRAP);
            dataPrefs.edit().putString(key, encoded).apply();
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Lỗi mã hóa Tink cho key: " + key, e);
        }
    }

    @Nullable
    public byte[] getEncryptedBytes(@NonNull String key) {
        String encoded = dataPrefs.getString(key, null);
        if (encoded == null) {
            return null;
        }
        try {
            byte[] cipher = Base64.decode(encoded, Base64.NO_WRAP);
            return aead.decrypt(cipher, key.getBytes(StandardCharsets.UTF_8));
        } catch (GeneralSecurityException e) {
            return null;
        }
    }

    public void putEncryptedString(@NonNull String key, @NonNull String value) {
        putEncryptedBytes(key, value.getBytes(StandardCharsets.UTF_8));
    }

    @Nullable
    public String getEncryptedString(@NonNull String key) {
        byte[] bytes = getEncryptedBytes(key);
        return bytes != null ? new String(bytes, StandardCharsets.UTF_8) : null;
    }

    public void putBooleanPlain(@NonNull String key, boolean value) {
        dataPrefs.edit().putBoolean(key, value).apply();
    }

    public boolean getBooleanPlain(@NonNull String key, boolean defaultValue) {
        return dataPrefs.getBoolean(key, defaultValue);
    }

    public void putLongPlain(@NonNull String key, long value) {
        dataPrefs.edit().putLong(key, value).apply();
    }

    public long getLongPlain(@NonNull String key, long defaultValue) {
        return dataPrefs.getLong(key, defaultValue);
    }
}
