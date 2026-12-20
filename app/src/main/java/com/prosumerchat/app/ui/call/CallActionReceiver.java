package com.prosumerchat.app.ui.call;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.prosumerchat.app.call.CallService;
import com.prosumerchat.app.call.CallSignalingRepository;
import com.prosumerchat.app.call.IncomingCallHandler;
import com.prosumerchat.app.call.model.CallSession;
import com.prosumerchat.app.call.model.CallStatus;

/**
 * CallActionReceiver — Xử lý nút Từ chối / Kết thúc từ thanh thông báo.
 * Nút Trả lời đi thẳng qua PendingIntent.getActivity -> InCallActivity (chuẩn Android 14+).
 */
public class CallActionReceiver extends BroadcastReceiver {

    public static final String ACTION_DECLINE = "com.prosumerchat.app.call.ACTION_DECLINE";
    public static final String ACTION_HANGUP = "com.prosumerchat.app.call.ACTION_HANGUP";
    private static final String EXTRA_CALL_ID = "extra_call_id";

    @NonNull
    public static Intent createDeclineIntent(@NonNull Context context, @NonNull CallSession session) {
        Intent intent = new Intent(context, CallActionReceiver.class);
        intent.setAction(ACTION_DECLINE);
        intent.putExtra(EXTRA_CALL_ID, session.getCallId());
        return intent;
    }

    @NonNull
    public static Intent createHangupIntent(@NonNull Context context) {
        Intent intent = new Intent(context, CallActionReceiver.class);
        intent.setAction(ACTION_HANGUP);
        return intent;
    }

    @Override
    public void onReceive(@NonNull Context context, @Nullable Intent intent) {
        if (intent == null || intent.getAction() == null) {
            return;
        }
        String action = intent.getAction();
        if (ACTION_DECLINE.equals(action)) {
            String callId = intent.getStringExtra(EXTRA_CALL_ID);
            if (callId == null || callId.isEmpty()) {
                return;
            }
            IncomingCallHandler.dismissIncomingCall(context, callId);
            FirebaseUser user = FirebaseAuth.getInstance().getCurrentUser();
            String uid = user != null ? user.getUid() : "";
            CallSignalingRepository.getInstance().updateCallStatus(
                    callId,
                    CallStatus.RINGING,
                    CallStatus.DECLINED,
                    uid,
                    0L,
                    null
            );
        } else if (ACTION_HANGUP.equals(action)) {
            CallService.sendAction(context, CallService.ACTION_END_CALL);
        }
    }
}
