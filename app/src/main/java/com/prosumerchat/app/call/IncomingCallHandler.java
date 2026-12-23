package com.prosumerchat.app.call;

import android.content.Context;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;

import androidx.annotation.NonNull;

import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.firestore.ListenerRegistration;
import com.prosumerchat.app.call.model.CallSession;
import com.prosumerchat.app.call.model.CallStatus;
import com.prosumerchat.app.call.policy.CallStatePolicy;
import com.prosumerchat.app.data.local.room.AppDatabase;
import com.prosumerchat.app.data.local.room.ChatEntity;
import com.prosumerchat.app.security.SecureModeStore;
import com.prosumerchat.app.security.SecurePreferencesManager;
import com.prosumerchat.app.util.AppExecutors;

import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * IncomingCallHandler — Điểm hội tụ duy nhất cho cuộc gọi đến từ cả
 * {@link IncomingCallListener} (Firestore) và {@link com.prosumerchat.app.notification.ChatMessagingService} (FCM).
 *
 * Khoá chống trùng theo callId, tự theo dõi /calls/{callId} và hẹn giờ 35s ghi MISSED
 * để chuông & thông báo luôn tự tắt dù IncomingCallActivity chưa được mở.
 */
public final class IncomingCallHandler {

    public static final String ACTION_DISMISS_INCOMING = "com.prosumerchat.app.call.ACTION_DISMISS_INCOMING";
    public static final String EXTRA_CALL_ID = "extra_call_id";

    private static final Handler mainHandler = new Handler(Looper.getMainLooper());
    private static final Set<String> activeIncomingCallIds =
            Collections.synchronizedSet(new HashSet<>());
    private static final Map<String, ListenerRegistration> incomingWatchers =
            Collections.synchronizedMap(new HashMap<>());
    private static final Map<String, Runnable> autoTimeoutRunnables =
            Collections.synchronizedMap(new HashMap<>());

    private IncomingCallHandler() {
    }

    public static void handleIncomingCall(@NonNull Context context, @NonNull CallSession session) {
        String callId = session.getCallId();
        if (callId.isEmpty()) {
            return;
        }
        Context appCtx = context.getApplicationContext();
        if (!SecurePreferencesManager.getInstance(appCtx).isCallNotificationsEnabled()) {
            return;
        }
        FirebaseUser current = FirebaseAuth.getInstance().getCurrentUser();
        if (current == null || !current.getUid().equals(session.getCalleeId())) {
            return;
        }
        long serverNow = CallSignalingRepository.getInstance().getEstimatedServerTimeMs();
        if (!CallStatePolicy.isIncomingCallFresh(session.getCreatedAtMs(), serverNow)) {
            return;
        }

        // Glare: nếu mình cũng đang gọi chính người này và UID mình lớn hơn -> nhường cuộc gọi của họ
        CallSession active = CallService.getCurrentSession();
        if (active != null && !active.getCallId().equals(callId)) {
            if (CallStatus.RINGING.equals(active.getStatus())
                    && active.isCaller(current.getUid())
                    && active.getPeerUid(current.getUid()).equals(session.getCallerId())
                    && CallStatePolicy.shouldYieldOnGlare(current.getUid(), session.getCallerId())) {
                CallService.yieldOutgoingCallForGlare(appCtx);
            } else {
                handleBusyWithSessionCheck(current.getUid(), callId);
                return;
            }
        }

        if (!activeIncomingCallIds.add(callId)) {
            return;
        }

        attachAutoDismissWatchers(appCtx, callId, session.getCreatedAtMs(), current.getUid());

        AppExecutors.getInstance().diskIO().execute(() -> {
            boolean isSecure = isChatSecure(appCtx, session.getChatId());
            CallNotificationHelper.showIncomingCallNotification(appCtx, session, isSecure);
        });
    }

    private static void attachAutoDismissWatchers(@NonNull Context appCtx,
                                                  @NonNull String callId,
                                                  long createdAtMs,
                                                  @NonNull String myUid) {
        mainHandler.post(() -> {
            if (!activeIncomingCallIds.contains(callId)) {
                return;
            }
            ListenerRegistration reg = CallSignalingRepository.getInstance().listenCall(
                    callId,
                    new CallSignalingRepository.CallListener() {
                        @Override
                        public void onCallChanged(@NonNull CallSession updated) {
                            if (!CallStatus.RINGING.equals(updated.getStatus())) {
                                dismissIncomingCall(appCtx, callId);
                            }
                        }

                        @Override
                        public void onError(@NonNull Exception e) {
                        }
                    }
            );
            ListenerRegistration oldReg = incomingWatchers.put(callId, reg);
            if (oldReg != null) {
                oldReg.remove();
            }

            long serverNow = CallSignalingRepository.getInstance().getEstimatedServerTimeMs();
            long elapsed = createdAtMs > 0L ? Math.max(0L, serverNow - createdAtMs) : 0L;
            long remainingMs = Math.max(2_000L, CallStatePolicy.INCOMING_FRESHNESS_WINDOW_MS - elapsed);

            Runnable timeoutTask = () -> {
                if (activeIncomingCallIds.contains(callId)) {
                    CallSignalingRepository.getInstance().updateCallStatus(
                            callId,
                            CallStatus.RINGING,
                            CallStatus.MISSED,
                            myUid,
                            0L,
                            null
                    );
                    dismissIncomingCall(appCtx, callId);
                }
            };
            Runnable oldTimeout = autoTimeoutRunnables.put(callId, timeoutTask);
            if (oldTimeout != null) {
                mainHandler.removeCallbacks(oldTimeout);
            }
            mainHandler.postDelayed(timeoutTask, remainingMs);
        });
    }

    public static void dismissAllIncomingCalls(@NonNull Context context) {
        Set<String> ids;
        synchronized (activeIncomingCallIds) {
            ids = new HashSet<>(activeIncomingCallIds);
        }
        for (String id : ids) {
            dismissIncomingCall(context, id);
        }
    }

    public static void dismissIncomingCall(@NonNull Context context, @NonNull String callId) {
        if (callId.isEmpty()) {
            return;
        }
        activeIncomingCallIds.remove(callId);
        ListenerRegistration reg = incomingWatchers.remove(callId);
        if (reg != null) {
            reg.remove();
        }
        Runnable timeoutTask = autoTimeoutRunnables.remove(callId);
        if (timeoutTask != null) {
            mainHandler.removeCallbacks(timeoutTask);
        }

        Context appCtx = context.getApplicationContext();
        CallNotificationHelper.cancelIncomingCallNotification(appCtx, callId);
        Intent intent = new Intent(ACTION_DISMISS_INCOMING);
        intent.setPackage(appCtx.getPackageName());
        intent.putExtra(EXTRA_CALL_ID, callId);
        appCtx.sendBroadcast(intent);
    }

    private static boolean isChatSecure(@NonNull Context context, @NonNull String chatId) {
        SecureModeStore store = SecureModeStore.getInstance(context);
        if (store.isGlobalSecureMode()) {
            return true;
        }
        if (!chatId.isEmpty() && store.isSecureMode(chatId)) {
            return true;
        }
        if (!chatId.isEmpty()) {
            ChatEntity chat = AppDatabase.getInstance(context).chatDao().getChatByIdSync(chatId);
            return chat != null && chat.isSecureMode();
        }
        return false;
    }

    private static void handleBusyWithSessionCheck(@NonNull String myUid, @NonNull String incomingCallId) {
        com.google.firebase.firestore.FirebaseFirestore.getInstance()
                .collection("users")
                .document(myUid)
                .collection("sessions")
                .get()
                .addOnSuccessListener(querySnapshot -> {
                    int activeSessions = 0;
                    if (querySnapshot != null) {
                        for (com.google.firebase.firestore.DocumentSnapshot doc : querySnapshot.getDocuments()) {
                            if (!Boolean.TRUE.equals(doc.getBoolean("isRevoked"))) {
                                activeSessions++;
                            }
                        }
                    }
                    if (CallStatePolicy.decideMultiDeviceBusyAction(activeSessions)
                            == CallStatePolicy.MultiDeviceBusyAction.REPORT_BUSY) {
                        CallSignalingRepository.getInstance().updateCallStatus(
                                incomingCallId,
                                CallStatus.RINGING,
                                CallStatus.BUSY,
                                myUid,
                                0L,
                                null
                        );
                    }
                });
    }
}
