package com.prosumerchat.app.data.repository;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.util.Log;

import androidx.annotation.NonNull;

import com.prosumerchat.app.data.local.room.AppDatabase;
import com.prosumerchat.app.security.TinkKeysetManager;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * OutboxNetworkMonitor — Lắng nghe sự kiện có mạng trở lại qua {@link ConnectivityManager.NetworkCallback}
 * để kích hoạt ngay {@link OutboxScheduler#enqueueOneTimeSync(Context)} khi hàng đợi Outbox còn bản ghi chờ.
 */
public final class OutboxNetworkMonitor {

    private static final String TAG = "OutboxNetworkMonitor";
    private static final AtomicBoolean REGISTERED = new AtomicBoolean(false);
    private static final ExecutorService CHECK_EXECUTOR = Executors.newSingleThreadExecutor();

    private OutboxNetworkMonitor() {
    }

    public static void register(@NonNull Context context) {
        if (!REGISTERED.compareAndSet(false, true)) {
            return;
        }
        Context appContext = context.getApplicationContext();
        ConnectivityManager cm =
                (ConnectivityManager) appContext.getSystemService(Context.CONNECTIVITY_SERVICE);
        if (cm == null) {
            REGISTERED.set(false);
            return;
        }

        try {
            cm.registerDefaultNetworkCallback(new ConnectivityManager.NetworkCallback() {
                @Override
                public void onAvailable(@NonNull Network network) {
                    triggerSyncIfPending(appContext);
                }

                @Override
                public void onCapabilitiesChanged(@NonNull Network network,
                                                  @NonNull NetworkCapabilities capabilities) {
                    if (capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                            && capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)) {
                        triggerSyncIfPending(appContext);
                    }
                }
            });
        } catch (RuntimeException e) {
            REGISTERED.set(false);
            Log.w(TAG, "Unable to register NetworkCallback", e);
        }
    }

    private static void triggerSyncIfPending(@NonNull Context appContext) {
        CHECK_EXECUTOR.execute(() -> {
            try {
                TinkKeysetManager.initialize(appContext);
                AppDatabase db = AppDatabase.getInstance(appContext);
                if (db.outboxDao().getPendingCountSync() > 0) {
                    OutboxScheduler.enqueueOneTimeSync(appContext);
                }
                com.prosumerchat.app.notification.ChatMessagingService.retryPendingTokenSync(appContext);
            } catch (Exception e) {
                Log.w(TAG, "Unable to check pending outbox items", e);
            }
        });
    }
}
