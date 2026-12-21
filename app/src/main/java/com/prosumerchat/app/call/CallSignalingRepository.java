package com.prosumerchat.app.call;

import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.firebase.Timestamp;
import com.google.firebase.database.DataSnapshot;
import com.google.firebase.database.DatabaseError;
import com.google.firebase.database.FirebaseDatabase;
import com.google.firebase.database.ValueEventListener;
import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.FieldValue;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.ListenerRegistration;
import com.prosumerchat.app.call.model.CallSession;
import com.prosumerchat.app.call.model.CallStatus;
import com.prosumerchat.app.call.model.CallType;
import com.prosumerchat.app.call.policy.CallStatePolicy;

import java.util.Date;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * CallSignalingRepository — Đồng bộ báo hiệu cuộc gọi 1-1 qua Firestore /calls/{callId}.
 *
 * Dùng update() thường kèm trường fromStatus để firestore.rules kiểm soát đồng thời,
 * không dùng Transaction.
 */
public class CallSignalingRepository {

    private static final String TAG = "CallSignalingRepo";
    public static final String COL_CALLS = "calls";

    public interface ResultCallback<T> {
        void onSuccess(@Nullable T data);
        void onError(@NonNull Exception e);
    }

    public interface CallListener {
        void onCallChanged(@NonNull CallSession session);
        void onError(@NonNull Exception e);
    }

    public interface IncomingCallsCallback {
        void onIncomingCall(@NonNull CallSession session);
    }

    private static volatile CallSignalingRepository INSTANCE;
    private final FirebaseFirestore firestore;
    private volatile long serverTimeOffsetMs = 0L;

    public static CallSignalingRepository getInstance() {
        if (INSTANCE == null) {
            synchronized (CallSignalingRepository.class) {
                if (INSTANCE == null) {
                    INSTANCE = new CallSignalingRepository();
                }
            }
        }
        return INSTANCE;
    }

    private CallSignalingRepository() {
        this.firestore = FirebaseFirestore.getInstance();
        attachServerTimeOffsetListener();
    }

    private void attachServerTimeOffsetListener() {
        try {
            FirebaseDatabase.getInstance()
                    .getReference(".info/serverTimeOffset")
                    .addValueEventListener(new ValueEventListener() {
                        @Override
                        public void onDataChange(@NonNull DataSnapshot snapshot) {
                            Long offset = snapshot.getValue(Long.class);
                            if (offset != null) {
                                serverTimeOffsetMs = offset;
                            }
                        }

                        @Override
                        public void onCancelled(@NonNull DatabaseError error) {
                        }
                    });
        } catch (Exception ignored) {
        }
    }

    public long getEstimatedServerTimeMs() {
        return CallStatePolicy.estimateServerNowMs(System.currentTimeMillis(), serverTimeOffsetMs);
    }

    @NonNull
    public CallSession createOutgoingSession(@NonNull String chatId,
                                             @NonNull String callerId,
                                             @NonNull String callerName,
                                             @Nullable String callerAvatarUrl,
                                             @NonNull String calleeId,
                                             @NonNull String calleeName,
                                             @Nullable String calleeAvatarUrl,
                                             @NonNull String callType) {
        String callId = UUID.randomUUID().toString();
        CallSession session = new CallSession();
        session.setCallId(callId);
        session.setChannelName(CallSession.buildChannelName(callId));
        session.setChatId(chatId);
        session.setCallerId(callerId);
        session.setCallerName(callerName);
        session.setCallerAvatarUrl(callerAvatarUrl != null ? callerAvatarUrl : "");
        session.setCalleeId(calleeId);
        session.setCalleeName(calleeName);
        session.setCalleeAvatarUrl(calleeAvatarUrl != null ? calleeAvatarUrl : "");
        session.setCallerAgoraUid(CallSession.AGORA_UID_CALLER);
        session.setCalleeAgoraUid(CallSession.AGORA_UID_CALLEE);
        session.setType(CallType.normalize(callType));
        session.setStatus(CallStatus.RINGING);
        session.setCreatedAtMs(System.currentTimeMillis());
        return session;
    }

    public void publishCreateCall(@NonNull CallSession session,
                                  @Nullable ResultCallback<CallSession> callback) {
        Map<String, Object> doc = new HashMap<>();
        doc.put("callId", session.getCallId());
        doc.put("channelName", session.getChannelName());
        doc.put("chatId", session.getChatId());
        doc.put("callerId", session.getCallerId());
        doc.put("calleeId", session.getCalleeId());
        doc.put("callerName", session.getCallerName());
        doc.put("callerAvatarUrl", session.getCallerAvatarUrl() != null ? session.getCallerAvatarUrl() : "");
        doc.put("calleeName", session.getCalleeName());
        doc.put("calleeAvatarUrl", session.getCalleeAvatarUrl() != null ? session.getCalleeAvatarUrl() : "");
        doc.put("callerAgoraUid", session.getCallerAgoraUid());
        doc.put("calleeAgoraUid", session.getCalleeAgoraUid());
        doc.put("type", session.getType());
        doc.put("status", CallStatus.RINGING);
        doc.put("createdAt", FieldValue.serverTimestamp());
        doc.put("durationSec", 0L);

        firestore.collection(COL_CALLS)
                .document(session.getCallId())
                .set(doc)
                .addOnSuccessListener(unused -> {
                    if (callback != null) {
                        callback.onSuccess(session);
                    }
                })
                .addOnFailureListener(e -> {
                    Log.w(TAG, "createCall failed for " + session.getCallId(), e);
                    if (callback != null) {
                        callback.onError(e);
                    }
                });
    }

    public void updateCallStatus(@NonNull String callId,
                                 @NonNull String fromStatus,
                                 @NonNull String targetStatus,
                                 @Nullable String endedBy,
                                 long durationSec,
                                 @Nullable ResultCallback<Void> callback) {
        Map<String, Object> updates = new HashMap<>();
        updates.put("fromStatus", fromStatus);
        updates.put("status", targetStatus);
        if (CallStatus.ACCEPTED.equals(targetStatus)) {
            updates.put("answeredAt", FieldValue.serverTimestamp());
        }
        if (CallStatus.isTerminal(targetStatus)) {
            updates.put("endedAt", FieldValue.serverTimestamp());
            updates.put("endedBy", endedBy != null ? endedBy : "");
            updates.put("durationSec", Math.max(0L, durationSec));
        }

        firestore.collection(COL_CALLS)
                .document(callId)
                .update(updates)
                .addOnSuccessListener(unused -> {
                    if (callback != null) {
                        callback.onSuccess(null);
                    }
                })
                .addOnFailureListener(e -> {
                    Log.w(TAG, "updateCallStatus failed " + callId + " " + fromStatus + "->" + targetStatus, e);
                    if (callback != null) {
                        callback.onError(e);
                    }
                });
    }

    @NonNull
    public ListenerRegistration listenCall(@NonNull String callId, @NonNull CallListener listener) {
        return firestore.collection(COL_CALLS)
                .document(callId)
                .addSnapshotListener((snapshot, error) -> {
                    if (error != null) {
                        listener.onError(error);
                        return;
                    }
                    if (snapshot == null || !snapshot.exists()) {
                        return;
                    }
                    CallSession session = fromSnapshot(snapshot);
                    if (session != null) {
                        listener.onCallChanged(session);
                    }
                });
    }

    public void getCallOnce(@NonNull String callId, @NonNull ResultCallback<CallSession> callback) {
        firestore.collection(COL_CALLS)
                .document(callId)
                .get()
                .addOnSuccessListener(snapshot -> {
                    if (snapshot == null || !snapshot.exists()) {
                        callback.onSuccess(null);
                        return;
                    }
                    callback.onSuccess(fromSnapshot(snapshot));
                })
                .addOnFailureListener(callback::onError);
    }

    @NonNull
    public ListenerRegistration listenIncomingCalls(@NonNull String myUid,
                                                    @NonNull IncomingCallsCallback callback) {
        return firestore.collection(COL_CALLS)
                .whereEqualTo("calleeId", myUid)
                .whereEqualTo("status", CallStatus.RINGING)
                .addSnapshotListener((snapshots, error) -> {
                    if (error != null) {
                        Log.w(TAG, "listenIncomingCalls error", error);
                        return;
                    }
                    if (snapshots == null || snapshots.isEmpty()) {
                        return;
                    }
                    long serverNow = getEstimatedServerTimeMs();
                    for (DocumentSnapshot doc : snapshots.getDocuments()) {
                        CallSession session = fromSnapshot(doc);
                        if (session == null || !CallStatus.RINGING.equals(session.getStatus())) {
                            continue;
                        }
                        if (CallStatePolicy.isIncomingCallFresh(session.getCreatedAtMs(), serverNow)) {
                            callback.onIncomingCall(session);
                        } else if (CallStatePolicy.isRingTimedOut(session.getCreatedAtMs(), serverNow)) {
                            // Dọn bản ghi RINGING quá hạn để tránh query lặp lại mãi
                            updateCallStatus(
                                    session.getCallId(),
                                    CallStatus.RINGING,
                                    CallStatus.MISSED,
                                    myUid,
                                    0L,
                                    null
                            );
                        }
                    }
                });
    }

    @Nullable
    public static CallSession fromSnapshot(@NonNull DocumentSnapshot doc) {
        String callId = doc.getString("callId");
        if (callId == null || callId.isEmpty()) {
            callId = doc.getId();
        }
        String callerId = doc.getString("callerId");
        String calleeId = doc.getString("calleeId");
        if (callerId == null || calleeId == null) {
            return null;
        }
        CallSession session = new CallSession();
        session.setCallId(callId);
        String channelName = doc.getString("channelName");
        session.setChannelName(channelName != null && !channelName.isEmpty()
                ? channelName
                : CallSession.buildChannelName(callId));
        String chatId = doc.getString("chatId");
        session.setChatId(chatId != null ? chatId : "");
        session.setCallerId(callerId);
        session.setCalleeId(calleeId);
        String callerName = doc.getString("callerName");
        session.setCallerName(callerName != null ? callerName : "");
        session.setCallerAvatarUrl(doc.getString("callerAvatarUrl"));
        String calleeName = doc.getString("calleeName");
        session.setCalleeName(calleeName != null ? calleeName : "");
        session.setCalleeAvatarUrl(doc.getString("calleeAvatarUrl"));

        Long callerAgora = doc.getLong("callerAgoraUid");
        session.setCallerAgoraUid(callerAgora != null ? callerAgora.intValue() : CallSession.AGORA_UID_CALLER);
        Long calleeAgora = doc.getLong("calleeAgoraUid");
        session.setCalleeAgoraUid(calleeAgora != null ? calleeAgora.intValue() : CallSession.AGORA_UID_CALLEE);

        session.setType(CallType.normalize(doc.getString("type")));
        String status = doc.getString("status");
        session.setStatus(status != null ? status : CallStatus.RINGING);
        session.setFromStatus(doc.getString("fromStatus"));
        session.setEndedBy(doc.getString("endedBy"));

        Timestamp createdAt = doc.getTimestamp("createdAt");
        session.setCreatedAtMs(createdAt != null ? createdAt.toDate().getTime() : System.currentTimeMillis());
        Timestamp answeredAt = doc.getTimestamp("answeredAt");
        session.setAnsweredAtMs(answeredAt != null ? answeredAt.toDate().getTime() : 0L);
        Timestamp endedAt = doc.getTimestamp("endedAt");
        session.setEndedAtMs(endedAt != null ? endedAt.toDate().getTime() : 0L);

        Long durationSec = doc.getLong("durationSec");
        session.setDurationSec(durationSec != null ? durationSec : 0L);
        return session;
    }
}
