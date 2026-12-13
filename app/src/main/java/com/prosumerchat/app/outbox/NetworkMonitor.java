package com.prosumerchat.app.outbox;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;

import androidx.annotation.NonNull;

/**
 * Lắng nghe trạng thái mạng bằng ConnectivityManager.NetworkCallback (SRS FR-03.03 mục 4):
 * Khi có Internet trở lại, tự động kích hoạt OutboxSyncWorker để xả hàng đợi theo localSeq.
 */
public final class NetworkMonitor {
    private static volatile boolean registered = false;

    private NetworkMonitor() {
    }

    public static void register(@NonNull Context context) {
        if (registered) {
            return;
        }
        synchronized (NetworkMonitor.class) {
            if (registered) {
                return;
            }
            Context appContext = context.getApplicationContext();
            ConnectivityManager cm = (ConnectivityManager) appContext.getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm == null) {
                return;
            }
            NetworkRequest request = new NetworkRequest.Builder()
                    .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                    .build();
            cm.registerNetworkCallback(request, new ConnectivityManager.NetworkCallback() {
                @Override
                public void onAvailable(@NonNull Network network) {
                    OutboxSyncWorker.enqueue(appContext);
                }
            });
            registered = true;
        }
    }
}
