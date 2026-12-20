package com.prosumerchat.app.call;

import android.content.Context;
import android.content.Intent;

import androidx.annotation.NonNull;

import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.prosumerchat.app.call.model.CallSession;
import com.prosumerchat.app.call.model.CallStatus;
import com.prosumerchat.app.call.policy.CallStatePolicy;
import com.prosumerchat.app.data.local.room.AppDatabase;
import com.prosumerchat.app.data.local.room.ChatEntity;
import com.prosumerchat.app.security.SecureModeStore;
import com.prosumerchat.app.util.AppExecutors;

import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

/**
 * IncomingCallHandler — Điểm hội tụ duy nhất cho cuộc gọi đến từ cả
 * {@link IncomingCallListener} (Firestore) và {@link com.prosumerchat.app.notification.ChatMessagingService} (FCM).
 *
 * Khoá chống trùng theo callId để không bao giờ đổ chuông hoặc hiện thông báo 2 lần.
 */
public final class IncomingCallHandler {

    public static final String ACTION_DISMISS_INCOMING = "com.prosumerchat.app.call.ACTION_DISMISS_INCOMING";
    public static final String EXTRA_CALL_ID = "extra_call_id";

    private static final Set<String> activeIncomingCallIds =
            Collections.synchronizedSet(new HashSet<>());

    private IncomingCallHandler() {
    }

    public static void handleIncomingCall(@NonNull Context context, @NonNull CallSession session) {
        String callId = session.getCallId();
        if (callId.isEmpty()) {
            return;
        }
        FirebaseUser current = FirebaseAuth.getInstance().getCurrentUser();
        if (current == null || !current.getUid().equals(session.getCalleeId())) {
            return;
        }
        if (!CallStatePolicy.isIncomingCallFresh(session.getCreatedAtMs(), System.currentTimeMillis())) {
            return;
        }

        // Glare: nếu mình cũng đang gọi chính người này và UID mình lớn hơn -> nhường cuộc gọi của họ
        CallSession active = CallService.getCurrentSession();
        if (active != null && !active.getCallId().equals(callId)) {
            if (CallStatus.RINGING.equals(active.getStatus())
                    && active.isCaller(current.getUid())
                    && active.getPeerUid(current.getUid()).equals(session.getCallerId())
                    && CallStatePolicy.shouldYieldOnGlare(current.getUid(), session.getCallerId())) {
                CallService.yieldOutgoingCallForGlare(context);
            } else {
                // Đang bận cuộc gọi khác -> tự trả BUSY
                CallSignalingRepository.getInstance().updateCallStatus(
                        callId,
                        CallStatus.RINGING,
                        CallStatus.BUSY,
                        current.getUid(),
                        0L,
                        null
                );
                return;
            }
        }

        if (!activeIncomingCallIds.add(callId)) {
            // Đã hiển thị cho callId này (tránh trùng từ Listener + FCM)
            return;
        }

        Context appCtx = context.getApplicationContext();
        AppExecutors.getInstance().diskIO().execute(() -> {
            boolean isSecure = isChatSecure(appCtx, session.getChatId());
            CallNotificationHelper.showIncomingCallNotification(appCtx, session, isSecure);
        });
    }

    public static void dismissIncomingCall(@NonNull Context context, @NonNull String callId) {
        if (callId.isEmpty()) {
            return;
        }
        activeIncomingCallIds.remove(callId);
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
}
