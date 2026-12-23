package com.prosumerchat.app;

import android.app.Application;
import android.util.Log;

import androidx.appcompat.app.AppCompatDelegate;
import androidx.core.os.LocaleListCompat;

import com.google.firebase.FirebaseApp;
import com.google.firebase.crashlytics.FirebaseCrashlytics;
import com.prosumerchat.app.notification.ChatMessagingService;
import com.prosumerchat.app.data.local.room.AppDatabase;
import com.prosumerchat.app.data.remote.CloudinaryUploadService;
import com.prosumerchat.app.data.repository.FriendRepository;
import com.prosumerchat.app.data.repository.OutboxNetworkMonitor;
import com.prosumerchat.app.data.repository.PresenceRepository;
import com.prosumerchat.app.security.SecurePreferencesManager;
import com.prosumerchat.app.security.TinkKeysetManager;
import com.prosumerchat.app.util.AppExecutors;

/**
 * ChatApplication — Application class chính của ứng dụng ProsumerChat.
 *
 * Chịu trách nhiệm khởi tạo các thành phần cốt lõi:
 * - FirebaseApp & cấu hình FirebaseCrashlytics (chống rò rỉ dữ liệu / opt-in DEBUG).
 * - CloudinaryUploadService & NetworkMonitor cho Outbox (Dev D).
 * - PresenceRepository RTDB (.info/connected + onDisconnect + ProcessLifecycleOwner — Dev B).
 * - TinkKeysetManager & pre-warm AppDatabase trên diskIO (đảm bảo Cold Start < 1.5s) + gắn FriendDao.
 * - Khôi phục và áp dụng ngôn ngữ đã lưu qua AppCompatDelegate.
 */
public class ChatApplication extends Application {

    private static final String TAG = "ChatApplication";

    @Override
    public void onCreate() {
        super.onCreate();
        Log.i(TAG, "ChatApplication starting initialization...");

        // 1. Khởi tạo Firebase App + Cloudinary & OutboxNetworkMonitor
        FirebaseApp.initializeApp(this);
        ChatMessagingService.createChannel(this);
        com.prosumerchat.app.task.TaskNotifier.createChannel(this);
        CloudinaryUploadService.ensureInitialized(this);
        OutboxNetworkMonitor.register(this);

        // 1b. Khởi tạo Presence RTDB (.info/connected + onDisconnect + ProcessLifecycleOwner — Dev B)
        PresenceRepository.getInstance().initialize();

        // 1c. Khởi tạo IncomingCallListener theo vòng đời đăng nhập (Thẻ 9)
        com.prosumerchat.app.call.IncomingCallListener.getInstance()
                .setDispatcher(com.prosumerchat.app.call.IncomingCallHandler::handleIncomingCall);
        com.prosumerchat.app.call.IncomingCallListener.getInstance().initialize(this);

        // 1d. Khởi tạo AppLockManager theo vòng đời ProcessLifecycleOwner (Thẻ 3)
        com.prosumerchat.app.security.AppLockManager.getInstance().initialize(this);
        com.prosumerchat.app.call.CallService.setHistoryRecorder((session, durationSec) ->
                com.prosumerchat.app.data.repository.ChatRepository.getInstance(this)
                        .enqueueCallHistoryMessage(
                                session.getChatId(),
                                session.getCallId(),
                                session.getCallerId(),
                                session.getCallerName(),
                                session.getType(),
                                session.getStatus(),
                                durationSec
                        ));

        // 2. Cấu hình Firebase Crashlytics
        boolean isDebug = BuildConfig.DEBUG;
        FirebaseCrashlytics.getInstance().setCrashlyticsCollectionEnabled(!isDebug);

        // 3. Khởi tạo Tink AEAD Keyset và pre-warm Room DB trên background thread (diskIO)
        AppExecutors.getInstance().diskIO().execute(() -> {
            try {
                long startTime = System.currentTimeMillis();
                TinkKeysetManager.initialize(getApplicationContext());
                // Pre-warm AppDatabase để load SQLCipher native library và mở connection sẵn
                AppDatabase db = AppDatabase.getInstance(getApplicationContext());
                FriendRepository.getInstance().attachDao(db.friendDao());
                long elapsed = System.currentTimeMillis() - startTime;
                Log.i(TAG, "Security & AppDatabase pre-warmed successfully in " + elapsed + "ms");
            } catch (Exception e) {
                Log.e(TAG, "Error pre-warming security and database", e);
            }
        });

        // 4. Áp dụng ngôn ngữ và giao diện đã lưu
        applySavedLanguage();
        applySavedTheme();
    }

    private void applySavedTheme() {
        try {
            String themeMode = SecurePreferencesManager.getInstance(this).getThemeMode();
            int nightMode;
            if (SecurePreferencesManager.THEME_LIGHT.equals(themeMode)) {
                nightMode = AppCompatDelegate.MODE_NIGHT_NO;
            } else if (SecurePreferencesManager.THEME_DARK.equals(themeMode)) {
                nightMode = AppCompatDelegate.MODE_NIGHT_YES;
            } else {
                nightMode = AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM;
            }
            AppCompatDelegate.setDefaultNightMode(nightMode);
        } catch (Exception e) {
            Log.w(TAG, "Unable to apply preferred theme during app startup", e);
        }
    }

    private void applySavedLanguage() {
        try {
            SecurePreferencesManager prefs = SecurePreferencesManager.getInstance(this);
            String savedLanguage = prefs.getPreferredLanguage();
            LocaleListCompat currentLocales = AppCompatDelegate.getApplicationLocales();
            if (currentLocales.isEmpty() || !savedLanguage.equalsIgnoreCase(currentLocales.toLanguageTags())) {
                AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(savedLanguage));
            }
        } catch (Exception e) {
            Log.w(TAG, "Unable to apply preferred language during app startup", e);
        }
    }
}