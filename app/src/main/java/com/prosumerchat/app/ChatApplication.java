package com.prosumerchat.app;

import android.app.Application;
import android.util.Log;

import com.prosumerchat.app.data.local.AppDatabase;
import com.prosumerchat.app.data.remote.CloudinaryUploadService;
import com.prosumerchat.app.outbox.NetworkMonitor;

import java.util.concurrent.Executors;

/**
 * ChatApplication — Application class chính.
 *
 * Dev A: Khởi tạo Firebase, Tink, SQLCipher ở đây khi đã sẵn sàng.
 * Dev D: Khởi tạo CloudinaryUploadService, NetworkMonitor và pre-warm media DB.
 */
public class ChatApplication extends Application {

    private static final String TAG = "ChatApplication";

    @Override
    public void onCreate() {
        super.onCreate();
        Log.d(TAG, "ChatApplication started");

        // Dev D: Khởi tạo Cloudinary Unsigned Preset & lắng nghe kết nối mạng cho Outbox
        CloudinaryUploadService.ensureInitialized(this);
        NetworkMonitor.register(this);
        Executors.newSingleThreadExecutor().execute(() -> AppDatabase.getInstance(this));

        // TODO Dev A (Tuần 1): Khởi tạo Firebase
        //   FirebaseApp.initializeApp(this);

        // TODO Dev A (Tuần 1): Khởi tạo Tink key management
        //   TinkKeysetManager.initialize(this);

        // TODO Dev A (Tuần 2): Crashlytics opt-in check theo privacy policy
        //   FirebaseCrashlytics.getInstance().setCrashlyticsCollectionEnabled(!BuildConfig.DEBUG);
    }
}
