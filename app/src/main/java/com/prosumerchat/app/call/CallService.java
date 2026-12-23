package com.prosumerchat.app.call;

import android.app.Notification;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.util.Log;
import android.view.SurfaceView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.firestore.FirebaseFirestoreException;
import com.google.firebase.firestore.ListenerRegistration;
import com.prosumerchat.app.BuildConfig;
import com.prosumerchat.app.R;
import com.prosumerchat.app.call.model.CallMessageCodec;
import com.prosumerchat.app.call.model.CallSession;
import com.prosumerchat.app.call.model.CallStatus;
import com.prosumerchat.app.call.model.CallType;
import com.prosumerchat.app.call.policy.CallStatePolicy;

import io.agora.rtc2.Constants;

/**
 * CallService — Foreground Service trung tâm giữ vòng đời Agora RtcEngine,
 * bộ đếm thời lượng, heartbeat mất mạng và trạng thái cuộc gọi qua xoay màn hình / nền.
 */
public class CallService extends Service implements AgoraCallManager.EventsListener {

    private static final String TAG = "CallService";
    public static final String ACTION_START_OUTGOING = "com.prosumerchat.app.call.START_OUTGOING";
    public static final String ACTION_ANSWER_INCOMING = "com.prosumerchat.app.call.ANSWER_INCOMING";
    public static final String ACTION_END_CALL = "com.prosumerchat.app.call.END_CALL";
    public static final String ACTION_TOGGLE_MIC = "com.prosumerchat.app.call.TOGGLE_MIC";
    public static final String ACTION_TOGGLE_SPEAKER = "com.prosumerchat.app.call.TOGGLE_SPEAKER";
    public static final String ACTION_TOGGLE_CAMERA = "com.prosumerchat.app.call.TOGGLE_CAMERA";
    public static final String ACTION_SWITCH_CAMERA = "com.prosumerchat.app.call.SWITCH_CAMERA";
    public static final String ACTION_YIELD_GLARE = "com.prosumerchat.app.call.YIELD_GLARE";

    public static final String EXTRA_CALL_SESSION = "extra_call_session";
    public static final String EXTRA_IS_SECURE = "extra_is_secure";

    // Reason codes (Đợt A1)
    public static final String REASON_USER_HANGUP = "USER_HANGUP";
    public static final String REASON_REMOTE_ENDED = "REMOTE_ENDED";
    public static final String REASON_REMOTE_QUIT = "REMOTE_QUIT";
    public static final String REASON_RING_TIMEOUT = "RING_TIMEOUT";
    public static final String REASON_RECONNECT_TIMEOUT = "RECONNECT_TIMEOUT";
    public static final String REASON_TOKEN_FAILED = "TOKEN_FAILED";
    public static final String REASON_AGORA_ERROR = "AGORA_ERROR";
    public static final String REASON_ANSWER_REJECTED = "ANSWER_REJECTED";
    public static final String REASON_CREATE_FAILED = "CREATE_FAILED";
    public static final String REASON_SERVICE_START_FAILED = "SERVICE_START_FAILED";
    public static final String REASON_CONNECT_TIMEOUT = "CONNECT_TIMEOUT";
    public static final String REASON_LOGOUT = "LOGOUT";

    public interface CallHistoryRecorder {
        void recordCallResult(@NonNull CallSession session, long durationSec);
    }

    public static final class CallUiState {
        @Nullable
        public final CallSession session;
        public final boolean active;
        public final boolean micMuted;
        public final boolean speakerOn;
        public final boolean localVideoEnabled;
        public final boolean remoteVideoActive;
        public final boolean remoteVideoExplicitlyMuted;
        public final boolean reconnecting;
        public final int reconnectRemainingSeconds;
        public final boolean pausedByGsm;
        public final boolean isSecureChat;
        public final boolean engineReady;
        public final long elapsedSeconds;
        @Nullable
        public final String terminalBannerText;

        public CallUiState(@Nullable CallSession session,
                           boolean active,
                           boolean micMuted,
                           boolean speakerOn,
                           boolean localVideoEnabled,
                           boolean remoteVideoActive,
                           boolean remoteVideoExplicitlyMuted,
                           boolean reconnecting,
                           int reconnectRemainingSeconds,
                           boolean pausedByGsm,
                           boolean isSecureChat,
                           boolean engineReady,
                           long elapsedSeconds,
                           @Nullable String terminalBannerText) {
            this.session = session;
            this.active = active;
            this.micMuted = micMuted;
            this.speakerOn = speakerOn;
            this.localVideoEnabled = localVideoEnabled;
            this.remoteVideoActive = remoteVideoActive;
            this.remoteVideoExplicitlyMuted = remoteVideoExplicitlyMuted;
            this.reconnecting = reconnecting;
            this.reconnectRemainingSeconds = reconnectRemainingSeconds;
            this.pausedByGsm = pausedByGsm;
            this.isSecureChat = isSecureChat;
            this.engineReady = engineReady;
            this.elapsedSeconds = elapsedSeconds;
            this.terminalBannerText = terminalBannerText;
        }

        public static CallUiState idle() {
            return new CallUiState(
                    null, false, false, false, false, false,
                    false, false, 0, false, false, false, 0L, null
            );
        }
    }

    private static final MutableLiveData<CallUiState> uiStateLiveData =
            new MutableLiveData<>(CallUiState.idle());
    @Nullable
    private static volatile CallSession currentSessionStatic;
    @Nullable
    private static volatile AgoraCallManager activeAgoraManagerStatic;
    @Nullable
    private static volatile CallService activeInstanceStatic;
    @Nullable
    private static volatile CallHistoryRecorder historyRecorder;

    public static LiveData<CallUiState> getUiStateLiveData() {
        return uiStateLiveData;
    }

    @Nullable
    public static CallSession getCurrentSession() {
        return currentSessionStatic;
    }

    public static boolean isBusy() {
        return currentSessionStatic != null;
    }

    public static void setHistoryRecorder(@Nullable CallHistoryRecorder recorder) {
        historyRecorder = recorder;
    }

    public static boolean startOutgoing(@NonNull Context context,
                                        @NonNull CallSession session,
                                        boolean isSecureChat) {
        CallSession active = currentSessionStatic;
        CallStatePolicy.BusyAction action = CallStatePolicy.resolveStartAction(
                active != null ? active.getCallId() : null,
                session.getCallId()
        );
        if (action == CallStatePolicy.BusyAction.IGNORE_SAME_CALL) {
            return true;
        }
        if (action == CallStatePolicy.BusyAction.REJECT_OTHER_CALL) {
            return false;
        }

        currentSessionStatic = session;
        uiStateLiveData.setValue(new CallUiState(
                session, true, false, session.isVideo(), session.isVideo(),
                false, false, false, 0, false, isSecureChat, false, 0L, null
        ));
        Intent intent = new Intent(context, CallService.class);
        intent.setAction(ACTION_START_OUTGOING);
        intent.putExtra(EXTRA_CALL_SESSION, session);
        intent.putExtra(EXTRA_IS_SECURE, isSecureChat);
        try {
            ContextCompat.startForegroundService(context, intent);
            return true;
        } catch (Exception e) {
            Log.e(TAG, "Unable to start outgoing CallService", e);
            currentSessionStatic = null;
            uiStateLiveData.setValue(new CallUiState(
                    session, false, false, session.isVideo(), session.isVideo(),
                    false, false, false, 0, false, isSecureChat, false, 0L,
                    formatTerminalBanner(context.getString(R.string.call_state_failed), REASON_SERVICE_START_FAILED)
            ));
            return false;
        }
    }

    public static boolean answerIncoming(@NonNull Context context,
                                         @NonNull CallSession session,
                                         boolean isSecureChat) {
        CallSession active = currentSessionStatic;
        CallStatePolicy.BusyAction action = CallStatePolicy.resolveStartAction(
                active != null ? active.getCallId() : null,
                session.getCallId()
        );
        if (action == CallStatePolicy.BusyAction.IGNORE_SAME_CALL) {
            return true;
        }
        if (action == CallStatePolicy.BusyAction.REJECT_OTHER_CALL) {
            return false;
        }

        currentSessionStatic = session;
        uiStateLiveData.setValue(new CallUiState(
                session, true, false, session.isVideo(), session.isVideo(),
                false, false, false, 0, false, isSecureChat, false, 0L, null
        ));
        Intent intent = new Intent(context, CallService.class);
        intent.setAction(ACTION_ANSWER_INCOMING);
        intent.putExtra(EXTRA_CALL_SESSION, session);
        intent.putExtra(EXTRA_IS_SECURE, isSecureChat);
        try {
            ContextCompat.startForegroundService(context, intent);
            return true;
        } catch (Exception e) {
            Log.e(TAG, "Unable to start answer CallService", e);
            currentSessionStatic = null;
            uiStateLiveData.setValue(new CallUiState(
                    session, false, false, session.isVideo(), session.isVideo(),
                    false, false, false, 0, false, isSecureChat, false, 0L,
                    formatTerminalBanner(context.getString(R.string.call_state_failed), REASON_SERVICE_START_FAILED)
            ));
            return false;
        }
    }

    public static void sendAction(@NonNull Context context, @NonNull String action) {
        Intent intent = new Intent(context, CallService.class);
        intent.setAction(action);
        try {
            context.startService(intent);
        } catch (Exception e) {
            Log.w(TAG, "sendAction ignored: " + action, e);
        }
    }

    public static void yieldOutgoingCallForGlare(@NonNull Context context) {
        sendAction(context, ACTION_YIELD_GLARE);
    }

    /**
     * Kết thúc cuộc gọi đang chạy khi đăng xuất (mã LOGOUT), chờ tối đa phía caller.
     * Nếu không có cuộc gọi nào đang chạy -> gọi onDone ngay.
     */
    public static void endForLogout(@NonNull Runnable onDone) {
        CallService instance = activeInstanceStatic;
        if (instance == null) {
            currentSessionStatic = null;
            onDone.run();
            return;
        }
        instance.finishForLogout(onDone);
    }

    public static boolean bindLocalVideo(@Nullable SurfaceView view) {
        AgoraCallManager mgr = activeAgoraManagerStatic;
        return mgr != null && view != null && mgr.setupLocalVideo(view);
    }

    public static boolean bindRemoteVideo(@Nullable SurfaceView view, int remoteUid) {
        AgoraCallManager mgr = activeAgoraManagerStatic;
        return mgr != null && view != null && mgr.setupRemoteVideo(view, remoteUid);
    }

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final AgoraCallManager agoraManager = new AgoraCallManager();
    private CallAudioRouter audioRouter;

    @Nullable
    private CallSession session;
    @Nullable
    private ListenerRegistration callListenerReg;
    private String myUid = "";
    private boolean isSecureChat = false;
    private boolean micMuted = false;
    private boolean speakerOn = false;
    private boolean localVideoEnabled = false;
    private boolean remoteVideoActive = false;
    private boolean remoteVideoExplicitlyMuted = false;
    private boolean localNetworkDisconnected = false;
    private boolean remotePeerDisconnected = false;
    private boolean pausedByGsm = false;
    private boolean engineReady = false;
    private boolean remoteUserInChannel = false;
    private boolean hasReceivedHeartbeat = false;
    private long lastHeartbeatRxMs = 0L;
    private long reconnectStartedAtMs = 0L;
    private int reconnectRemainingSeconds = 0;
    private long connectedStartServerMs = 0L;
    private long elapsedSeconds = 0L;
    private boolean terminating = false;
    private int listenRetryCount = 0;

    private final Runnable durationTicker = new Runnable() {
        @Override
        public void run() {
            if (session == null || terminating || !CallStatus.ACCEPTED.equals(session.getStatus())) {
                return;
            }
            if (!isReconnecting() && connectedStartServerMs > 0L) {
                long serverNow = CallSignalingRepository.getInstance().getEstimatedServerTimeMs();
                elapsedSeconds = Math.max(elapsedSeconds, (serverNow - connectedStartServerMs) / 1000L);
            }
            publishState(null);
            updateOngoingNotification();
            mainHandler.postDelayed(this, 1000L);
        }
    };

    private final Runnable heartbeatRunnable = new Runnable() {
        @Override
        public void run() {
            if (session == null || terminating) {
                return;
            }
            if (CallStatus.ACCEPTED.equals(session.getStatus()) && !localNetworkDisconnected) {
                agoraManager.sendHeartbeat();
                if (CallStatePolicy.isHeartbeatTimedOut(
                        hasReceivedHeartbeat,
                        localNetworkDisconnected,
                        lastHeartbeatRxMs,
                        System.currentTimeMillis()
                )) {
                    setDisconnectFlags(localNetworkDisconnected, true);
                }
            }
            mainHandler.postDelayed(this, CallStatePolicy.HEARTBEAT_INTERVAL_MS);
        }
    };

    private final Runnable reconnectTickerRunnable = new Runnable() {
        @Override
        public void run() {
            if (session == null || terminating || !isReconnecting()) {
                return;
            }
            long elapsed = System.currentTimeMillis() - reconnectStartedAtMs;
            int remaining = (int) Math.max(0L, (CallStatePolicy.RECONNECT_TIMEOUT_MS - elapsed + 999L) / 1000L);
            reconnectRemainingSeconds = remaining;
            publishState(null);
            updateOngoingNotification();
            if (elapsed >= CallStatePolicy.RECONNECT_TIMEOUT_MS) {
                finishCallWithStatus(CallStatus.FAILED, getString(R.string.call_state_failed), REASON_RECONNECT_TIMEOUT, 0);
                return;
            }
            mainHandler.postDelayed(this, 1000L);
        }
    };

    private final Runnable ringTimeoutRunnable = () -> {
        if (session != null && CallStatus.RINGING.equals(session.getStatus())
                && session.isCaller(myUid) && !remoteUserInChannel) {
            finishCallWithStatus(CallStatus.MISSED, getString(R.string.call_state_missed), REASON_RING_TIMEOUT, 0);
        }
    };

    private final Runnable answerConnectTimeoutRunnable = () -> {
        if (session != null && !terminating && !remoteUserInChannel
                && CallStatus.ACCEPTED.equals(session.getStatus())) {
            finishCallWithStatus(CallStatus.FAILED, getString(R.string.call_state_failed), REASON_CONNECT_TIMEOUT, 0);
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        audioRouter = new CallAudioRouter(this);
        activeInstanceStatic = this;
        activeAgoraManagerStatic = agoraManager;
    }

    @Override
    public int onStartCommand(@Nullable Intent intent, int flags, int startId) {
        if (intent == null || intent.getAction() == null) {
            return START_NOT_STICKY;
        }
        String action = intent.getAction();
        if (ACTION_START_OUTGOING.equals(action)) {
            CallSession s = (CallSession) intent.getSerializableExtra(EXTRA_CALL_SESSION);
            boolean secure = intent.getBooleanExtra(EXTRA_IS_SECURE, false);
            if (s != null) {
                handleStartCall(s, true, secure);
            }
        } else if (ACTION_ANSWER_INCOMING.equals(action)) {
            CallSession s = (CallSession) intent.getSerializableExtra(EXTRA_CALL_SESSION);
            boolean secure = intent.getBooleanExtra(EXTRA_IS_SECURE, false);
            if (s != null) {
                handleStartCall(s, false, secure);
            }
        } else if (ACTION_END_CALL.equals(action)) {
            handleUserEndCall();
        } else if (ACTION_YIELD_GLARE.equals(action)) {
            handleGlareYield();
        } else if (ACTION_TOGGLE_MIC.equals(action)) {
            micMuted = !micMuted;
            agoraManager.setMicMuted(micMuted || pausedByGsm);
            publishState(null);
        } else if (ACTION_TOGGLE_SPEAKER.equals(action)) {
            speakerOn = !speakerOn;
            audioRouter.setSpeakerphoneOn(speakerOn);
            agoraManager.setSpeakerphoneOn(speakerOn);
            refreshProximityState();
            publishState(null);
        } else if (ACTION_TOGGLE_CAMERA.equals(action)) {
            localVideoEnabled = !localVideoEnabled;
            agoraManager.setLocalVideoEnabled(localVideoEnabled);
            refreshProximityState();
            publishState(null);
        } else if (ACTION_SWITCH_CAMERA.equals(action)) {
            agoraManager.switchCamera();
        }
        return START_NOT_STICKY;
    }

    private void handleStartCall(@NonNull CallSession incomingSession, boolean outgoing, boolean secure) {
        // A2: Kiểm tra trùng lặp trên session thực sự của Service
        if (session != null && !terminating) {
            if (session.getCallId().equals(incomingSession.getCallId())) {
                updateOngoingNotification();
                publishState(null);
            }
            return;
        }

        this.session = incomingSession;
        currentSessionStatic = incomingSession;
        this.isSecureChat = secure;

        // A5: Mọi đường dừng sớm phải gọi startForeground trước stopSelf để tránh crash ForegroundService
        if (!startForegroundSafe(incomingSession)) {
            if (outgoing) {
                CallSignalingRepository.getInstance().updateCallStatus(
                        incomingSession.getCallId(), CallStatus.RINGING, CallStatus.FAILED, myUid, 0L, null);
            }
            cleanupAndStop(incomingSession, getString(R.string.call_state_failed), REASON_SERVICE_START_FAILED, 0, false);
            return;
        }

        FirebaseUser user = FirebaseAuth.getInstance().getCurrentUser();
        if (user == null) {
            cleanupAndStop(incomingSession, getString(R.string.call_state_failed), REASON_SERVICE_START_FAILED, 0, false);
            return;
        }

        this.myUid = user.getUid();
        this.terminating = false;
        this.micMuted = false;
        this.localVideoEnabled = incomingSession.isVideo();
        this.speakerOn = incomingSession.isVideo();
        this.remoteVideoActive = false;
        this.remoteVideoExplicitlyMuted = false;
        this.localNetworkDisconnected = false;
        this.remotePeerDisconnected = false;
        this.pausedByGsm = false;
        this.engineReady = false;
        this.remoteUserInChannel = false;
        this.hasReceivedHeartbeat = false;
        this.lastHeartbeatRxMs = 0L;
        this.reconnectStartedAtMs = 0L;
        this.reconnectRemainingSeconds = 0;
        this.elapsedSeconds = 0L;
        this.connectedStartServerMs = 0L;
        this.listenRetryCount = 0;

        audioRouter.start(interrupted -> {
            pausedByGsm = interrupted;
            agoraManager.setMicMuted(micMuted || pausedByGsm);
            publishState(null);
        }, speakerOn);
        refreshProximityState();

        final String expectedId = incomingSession.getCallId();
        agoraManager.initializeAsync(this, BuildConfig.AGORA_APP_ID, this, ok -> {
            if (session == null || terminating || !expectedId.equals(session.getCallId())) {
                return;
            }
            if (!ok) {
                finishCallWithStatus(CallStatus.FAILED, getString(R.string.call_not_configured), REASON_AGORA_ERROR, -1);
                return;
            }
            engineReady = true;
            publishState(null);
            proceedAfterEngineReady(incomingSession, outgoing);
        });
    }

    private void proceedAfterEngineReady(@NonNull CallSession incomingSession, boolean outgoing) {
        if (outgoing) {
            audioRouter.startRingbackTone();
            publishState(null);
            mainHandler.removeCallbacks(ringTimeoutRunnable);
            mainHandler.postDelayed(ringTimeoutRunnable, CallStatePolicy.RING_TIMEOUT_MS);
            CallSignalingRepository.getInstance().publishCreateCall(incomingSession, new CallSignalingRepository.ResultCallback<CallSession>() {
                @Override
                public void onSuccess(@Nullable CallSession data) {
                    if (session == null || terminating || !incomingSession.getCallId().equals(session.getCallId())) {
                        return;
                    }
                    attachSignalingListener(incomingSession.getCallId());
                    CallPushNotifier.notifyIncomingCall(incomingSession.getCallId());
                    joinAgoraChannel();
                }

                @Override
                public void onError(@NonNull Exception e) {
                    String banner = isFirestorePermissionDenied(e)
                            ? getString(R.string.call_error_firestore_permission)
                            : getString(R.string.call_state_failed);
                    finishCallWithStatus(CallStatus.FAILED, banner, REASON_CREATE_FAILED, 0);
                }
            });
        } else {
            IncomingCallHandler.dismissIncomingCall(this, incomingSession.getCallId());
            publishState(null);
            CallSignalingRepository.getInstance().updateCallStatus(
                    incomingSession.getCallId(),
                    CallStatus.RINGING,
                    CallStatus.ACCEPTED,
                    null,
                    0L,
                    new CallSignalingRepository.ResultCallback<Void>() {
                        @Override
                        public void onSuccess(@Nullable Void data) {
                            if (session == null || terminating || !incomingSession.getCallId().equals(session.getCallId())) {
                                return;
                            }
                            onAnswerAcceptedLocally(incomingSession.getCallId(), CallSignalingRepository.getInstance().getEstimatedServerTimeMs());
                        }

                        @Override
                        public void onError(@NonNull Exception e) {
                            recoverOrFailAnswer(incomingSession.getCallId(), e);
                        }
                    }
            );
        }
    }

    private void onAnswerAcceptedLocally(@NonNull String callId, long answeredServerMs) {
        if (session == null || terminating || !callId.equals(session.getCallId())) {
            return;
        }
        session.setStatus(CallStatus.ACCEPTED);
        connectedStartServerMs = answeredServerMs > 0L
                ? answeredServerMs
                : CallSignalingRepository.getInstance().getEstimatedServerTimeMs();
        attachSignalingListener(callId);
        mainHandler.removeCallbacks(durationTicker);
        mainHandler.post(durationTicker);
        mainHandler.removeCallbacks(heartbeatRunnable);
        mainHandler.postDelayed(heartbeatRunnable, CallStatePolicy.HEARTBEAT_INTERVAL_MS);
        mainHandler.removeCallbacks(answerConnectTimeoutRunnable);
        mainHandler.postDelayed(answerConnectTimeoutRunnable, CallStatePolicy.ANSWER_CONNECT_TIMEOUT_MS);
        joinAgoraChannel();
    }

    /**
     * A2: Khi updateCallStatus trả lỗi quyền (do bấm Nghe 2 lần hoặc máy khác đã trả lời),
     * đọc lại /calls/{callId} 1 lần để quyết định tiếp tục hay đóng sạch không ghi FAILED.
     */
    private void recoverOrFailAnswer(@NonNull String callId, @NonNull Exception originalErr) {
        CallSignalingRepository.getInstance().getCallOnce(callId, new CallSignalingRepository.ResultCallback<CallSession>() {
            @Override
            public void onSuccess(@Nullable CallSession remote) {
                if (session == null || terminating || !callId.equals(session.getCallId())) {
                    return;
                }
                if (remote != null && CallStatus.ACCEPTED.equals(remote.getStatus())) {
                    if (myUid.equals(remote.getCalleeId())) {
                        onAnswerAcceptedLocally(callId, remote.getAnsweredAtMs());
                    } else {
                        cleanupAndStop(remote, getString(R.string.call_answered_elsewhere), REASON_ANSWER_REJECTED, 0, false);
                    }
                    return;
                }
                if (remote != null && CallStatus.isTerminal(remote.getStatus())) {
                    cleanupAndStop(remote, resolveTerminalBanner(remote.getStatus()), REASON_ANSWER_REJECTED, 0, false);
                    return;
                }
                String banner = isFirestorePermissionDenied(originalErr)
                        ? getString(R.string.call_error_firestore_permission)
                        : getString(R.string.call_state_failed);
                cleanupAndStop(session, banner, REASON_ANSWER_REJECTED, 0, false);
            }

            @Override
            public void onError(@NonNull Exception ignored) {
                if (session == null || terminating) {
                    return;
                }
                String banner = isFirestorePermissionDenied(originalErr)
                        ? getString(R.string.call_error_firestore_permission)
                        : getString(R.string.call_state_failed);
                cleanupAndStop(session, banner, REASON_ANSWER_REJECTED, 0, false);
            }
        });
    }

    private boolean startForegroundSafe(@NonNull CallSession s) {
        String subtitle = s.isCaller(myUid)
                ? getString(R.string.call_state_calling)
                : getString(R.string.call_state_connecting);
        Notification notification = CallNotificationHelper.buildOngoingCallNotification(
                this, s, myUid, subtitle, isSecureChat
        );
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                int fgsType = ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE;
                if (s.isVideo()) {
                    fgsType |= ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA;
                }
                startForeground(CallNotificationHelper.ONGOING_NOTIFICATION_ID, notification, fgsType);
            } else {
                startForeground(CallNotificationHelper.ONGOING_NOTIFICATION_ID, notification);
            }
            return true;
        } catch (SecurityException | IllegalStateException e) {
            if (s.isVideo()) {
                // Fallback sang thoại nếu thiếu quyền camera khi đang khoá
                s.setType(CallType.VOICE);
                localVideoEnabled = false;
                try {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        startForeground(
                                CallNotificationHelper.ONGOING_NOTIFICATION_ID,
                                notification,
                                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
                        );
                    } else {
                        startForeground(CallNotificationHelper.ONGOING_NOTIFICATION_ID, notification);
                    }
                    return true;
                } catch (Exception fallbackEx) {
                    Log.e(TAG, "startForeground fallback voice failed", fallbackEx);
                    return false;
                }
            }
            Log.e(TAG, "startForeground failed", e);
            return false;
        }
    }

    private static boolean isFirestorePermissionDenied(@Nullable Exception e) {
        return e instanceof FirebaseFirestoreException
                && ((FirebaseFirestoreException) e).getCode() == FirebaseFirestoreException.Code.PERMISSION_DENIED;
    }

    private void joinAgoraChannel() {
        if (session == null || terminating) {
            return;
        }
        final CallSession target = session;
        final String targetCallId = target.getCallId();
        AgoraTokenProvider.fetchToken(targetCallId, target.getChannelName(), new AgoraTokenProvider.TokenCallback() {
            @Override
            public void onTokenReady(@Nullable String token) {
                if (session == null || terminating || !targetCallId.equals(session.getCallId())) {
                    return;
                }
                int res = agoraManager.joinChannel(
                        token,
                        target.getChannelName(),
                        target.getMyAgoraUid(myUid),
                        target.isVideo()
                );
                if (res != 0) {
                    finishCallWithStatus(CallStatus.FAILED, getString(R.string.call_error_agora_auth), REASON_AGORA_ERROR, res);
                }
            }

            @Override
            public void onError(@NonNull Exception e) {
                if (session == null || terminating || !targetCallId.equals(session.getCallId())) {
                    return;
                }
                finishCallWithStatus(CallStatus.FAILED, getString(R.string.call_error_token_server), REASON_TOKEN_FAILED, 0);
            }
        });
    }

    private void attachSignalingListener(@NonNull String callId) {
        if (callListenerReg != null) {
            callListenerReg.remove();
        }
        callListenerReg = CallSignalingRepository.getInstance().listenCall(callId, new CallSignalingRepository.CallListener() {
            @Override
            public void onCallChanged(@NonNull CallSession updated) {
                if (session == null || terminating || !callId.equals(session.getCallId())) {
                    return;
                }
                listenRetryCount = 0;
                String oldStatus = session.getStatus();
                session.setStatus(updated.getStatus());
                session.setAnsweredAtMs(updated.getAnsweredAtMs());
                session.setEndedAtMs(updated.getEndedAtMs());
                session.setEndedBy(updated.getEndedBy());
                session.setDurationSec(updated.getDurationSec());

                if (CallStatus.RINGING.equals(oldStatus) && CallStatus.ACCEPTED.equals(updated.getStatus())) {
                    onCallBecameAccepted(updated.getAnsweredAtMs());
                    return;
                }

                if (CallStatus.isTerminal(updated.getStatus())) {
                    String banner = resolveTerminalBanner(updated.getStatus());
                    cleanupAndStop(updated, banner, REASON_REMOTE_ENDED, 0, true);
                }
            }

            @Override
            public void onError(@NonNull Exception e) {
                if (session == null || terminating || !callId.equals(session.getCallId())) {
                    return;
                }
                if (listenRetryCount < 3) {
                    listenRetryCount++;
                    mainHandler.postDelayed(() -> {
                        if (session != null && !terminating && callId.equals(session.getCallId())) {
                            attachSignalingListener(callId);
                        }
                    }, 2_000L);
                }
            }
        });
    }

    private void onCallBecameAccepted(long answeredAtServerMs) {
        mainHandler.removeCallbacks(ringTimeoutRunnable);
        audioRouter.stopRingbackTone();
        if (connectedStartServerMs <= 0L) {
            connectedStartServerMs = answeredAtServerMs > 0L
                    ? answeredAtServerMs
                    : CallSignalingRepository.getInstance().getEstimatedServerTimeMs();
        }
        mainHandler.removeCallbacks(durationTicker);
        mainHandler.post(durationTicker);
        mainHandler.removeCallbacks(heartbeatRunnable);
        mainHandler.postDelayed(heartbeatRunnable, CallStatePolicy.HEARTBEAT_INTERVAL_MS);
        refreshProximityState();
        publishState(null);
        updateOngoingNotification();
    }

    private void handleUserEndCall() {
        if (session == null || terminating) {
            stopSelf();
            return;
        }
        finishCallWithStatus(CallStatus.ENDED, getString(R.string.call_state_ended), REASON_USER_HANGUP, 0);
    }

    private void handleGlareYield() {
        if (session == null || terminating) {
            return;
        }
        if (CallStatus.RINGING.equals(session.getStatus()) && session.isCaller(myUid)) {
            CallSignalingRepository.getInstance().updateCallStatus(
                    session.getCallId(),
                    CallStatus.RINGING,
                    CallStatus.ENDED,
                    myUid,
                    0L,
                    null
            );
        }
        cleanupAndStop(session, null, REASON_USER_HANGUP, 0, false);
    }

    private void finishForLogout(@NonNull Runnable onDone) {
        if (session == null || terminating) {
            currentSessionStatic = null;
            onDone.run();
            return;
        }
        terminating = true;
        String currentStatus = session.getStatus();
        long dur = CallStatus.ACCEPTED.equals(currentStatus) ? elapsedSeconds : 0L;
        CallSession snapshot = session;
        snapshot.setStatus(CallStatus.ENDED);
        snapshot.setDurationSec(dur);

        if (CallStatus.isTerminal(currentStatus)) {
            cleanupAndStop(snapshot, getString(R.string.call_state_ended), REASON_LOGOUT, 0, true);
            onDone.run();
            return;
        }

        if (CallStatus.RINGING.equals(currentStatus)) {
            CallPushNotifier.notifyCallCancelled(snapshot.getCallId());
        }
        CallSignalingRepository.getInstance().updateCallStatus(
                snapshot.getCallId(),
                currentStatus,
                CallStatus.ENDED,
                myUid,
                dur,
                new CallSignalingRepository.ResultCallback<Void>() {
                    @Override
                    public void onSuccess(@Nullable Void data) {
                        onDone.run();
                    }

                    @Override
                    public void onError(@NonNull Exception e) {
                        onDone.run();
                    }
                }
        );
        cleanupAndStop(snapshot, getString(R.string.call_state_ended), REASON_LOGOUT, 0, true);
    }

    private void finishCallWithStatus(@NonNull String targetStatus,
                                      @Nullable String banner,
                                      @NonNull String reasonCode,
                                      int errCode) {
        if (session == null || terminating) {
            return;
        }
        terminating = true;
        String currentStatus = session.getStatus();
        long dur = CallStatus.ACCEPTED.equals(currentStatus) ? elapsedSeconds : 0L;
        CallSession snapshot = session;
        snapshot.setStatus(targetStatus);
        snapshot.setDurationSec(dur);

        if (!CallStatus.isTerminal(currentStatus)) {
            CallSignalingRepository.getInstance().updateCallStatus(
                    snapshot.getCallId(),
                    currentStatus,
                    targetStatus,
                    myUid,
                    dur,
                    null
            );
            if (CallStatus.RINGING.equals(currentStatus)) {
                CallPushNotifier.notifyCallCancelled(snapshot.getCallId());
            }
        }
        cleanupAndStop(snapshot, banner, reasonCode, errCode, true);
    }

    private void cleanupAndStop(@NonNull CallSession finalSession,
                                @Nullable String banner,
                                @NonNull String reasonCode,
                                int errCode,
                                boolean recordHistoryIfCaller) {
        terminating = true;
        String shortId = finalSession.getCallId().length() > 8
                ? finalSession.getCallId().substring(0, 8)
                : finalSession.getCallId();
        String role = finalSession.isCaller(myUid) ? "CALLER" : "CALLEE";
        Log.i(TAG, "call=" + shortId + " role=" + role + " status=" + finalSession.getStatus()
                + " reason=" + reasonCode + " err=" + errCode);

        mainHandler.removeCallbacks(durationTicker);
        mainHandler.removeCallbacks(heartbeatRunnable);
        mainHandler.removeCallbacks(reconnectTickerRunnable);
        mainHandler.removeCallbacks(ringTimeoutRunnable);
        mainHandler.removeCallbacks(answerConnectTimeoutRunnable);

        if (callListenerReg != null) {
            callListenerReg.remove();
            callListenerReg = null;
        }
        if (audioRouter != null) {
            audioRouter.stop();
        }
        agoraManager.leaveAndDestroy();

        if (recordHistoryIfCaller && finalSession.isCaller(myUid) && historyRecorder != null) {
            boolean keepDur = CallStatus.ENDED.equals(finalSession.getStatus())
                    || CallStatus.FAILED.equals(finalSession.getStatus());
            long dur = keepDur ? elapsedSeconds : 0L;
            historyRecorder.recordCallResult(finalSession, dur);
        }

        if (currentSessionStatic == session || currentSessionStatic == finalSession) {
            currentSessionStatic = null;
        }
        session = null;
        uiStateLiveData.postValue(new CallUiState(
                finalSession,
                false,
                micMuted,
                speakerOn,
                localVideoEnabled,
                false,
                false,
                false,
                0,
                false,
                isSecureChat,
                false,
                elapsedSeconds,
                formatTerminalBanner(banner, reasonCode)
        ));
        stopForeground(STOP_FOREGROUND_REMOVE);
        stopSelf();
    }

    @Nullable
    private static String formatTerminalBanner(@Nullable String banner, @NonNull String reasonCode) {
        if (banner == null) {
            return null;
        }
        if (BuildConfig.DEBUG) {
            return banner + " (" + reasonCode + ")";
        }
        return banner;
    }

    private boolean isReconnecting() {
        return CallStatePolicy.isAnyDisconnectFlagActive(localNetworkDisconnected, remotePeerDisconnected);
    }

    private void setDisconnectFlags(boolean newLocal, boolean newRemote) {
        boolean wasReconnecting = isReconnecting();
        localNetworkDisconnected = newLocal;
        remotePeerDisconnected = newRemote;
        boolean nowReconnecting = isReconnecting();

        if (!wasReconnecting && nowReconnecting) {
            reconnectStartedAtMs = System.currentTimeMillis();
            reconnectRemainingSeconds = (int) (CallStatePolicy.RECONNECT_TIMEOUT_MS / 1000L);
            audioRouter.startReconnectTone();
            mainHandler.removeCallbacks(reconnectTickerRunnable);
            mainHandler.post(reconnectTickerRunnable);
            updateOngoingNotification();
            publishState(null);
        } else if (wasReconnecting && !nowReconnecting) {
            reconnectStartedAtMs = 0L;
            reconnectRemainingSeconds = 0;
            audioRouter.stopReconnectTone();
            mainHandler.removeCallbacks(reconnectTickerRunnable);
            updateOngoingNotification();
            publishState(null);
        }
    }

    private void updateOngoingNotification() {
        if (session == null || terminating) {
            return;
        }
        String subtitle;
        if (isReconnecting()) {
            subtitle = getString(R.string.call_state_reconnecting_countdown, reconnectRemainingSeconds);
        } else if (CallStatus.ACCEPTED.equals(session.getStatus())) {
            subtitle = CallMessageCodec.formatDurationClock(elapsedSeconds);
        } else {
            subtitle = getString(R.string.call_state_calling);
        }
        Notification notification = CallNotificationHelper.buildOngoingCallNotification(
                this, session, myUid, subtitle, isSecureChat
        );
        try {
            androidx.core.app.NotificationManagerCompat.from(this)
                    .notify(CallNotificationHelper.ONGOING_NOTIFICATION_ID, notification);
        } catch (SecurityException ignored) {
        }
    }

    private void refreshProximityState() {
        boolean enable = session != null
                && !localVideoEnabled
                && !speakerOn
                && !remoteVideoActive;
        audioRouter.updateProximityLock(enable);
    }

    private void publishState(@Nullable String terminalBanner) {
        uiStateLiveData.postValue(new CallUiState(
                session,
                session != null && !terminating,
                micMuted,
                speakerOn,
                localVideoEnabled,
                remoteVideoActive,
                remoteVideoExplicitlyMuted,
                isReconnecting(),
                reconnectRemainingSeconds,
                pausedByGsm,
                isSecureChat,
                engineReady,
                elapsedSeconds,
                terminalBanner
        ));
    }

    @NonNull
    private String resolveTerminalBanner(@NonNull String status) {
        if (CallStatus.BUSY.equals(status)) {
            return getString(R.string.call_state_busy);
        }
        if (CallStatus.DECLINED.equals(status)) {
            return getString(R.string.call_state_declined);
        }
        if (CallStatus.MISSED.equals(status)) {
            return getString(R.string.call_state_missed);
        }
        if (CallStatus.FAILED.equals(status)) {
            return getString(R.string.call_state_failed);
        }
        return getString(R.string.call_state_ended);
    }

    @Override
    public void onJoinSuccess(int uid) {
        publishState(null);
    }

    @Override
    public void onRemoteUserJoined(int uid) {
        if (session == null || terminating) {
            return;
        }
        remoteUserInChannel = true;
        mainHandler.removeCallbacks(ringTimeoutRunnable);
        mainHandler.removeCallbacks(answerConnectTimeoutRunnable);
        audioRouter.stopRingbackTone();
        lastHeartbeatRxMs = System.currentTimeMillis();
        setDisconnectFlags(localNetworkDisconnected, false);

        // A4: Nếu đang RINGING mà đối phương đã vào kênh -> đọc lại Firestore 1 lần để đồng bộ ACCEPTED
        if (CallStatus.RINGING.equals(session.getStatus())) {
            final String callId = session.getCallId();
            CallSignalingRepository.getInstance().getCallOnce(callId, new CallSignalingRepository.ResultCallback<CallSession>() {
                @Override
                public void onSuccess(@Nullable CallSession remote) {
                    if (session == null || terminating || !callId.equals(session.getCallId())) {
                        return;
                    }
                    if (remote != null && CallStatus.ACCEPTED.equals(remote.getStatus())) {
                        session.setStatus(CallStatus.ACCEPTED);
                        onCallBecameAccepted(remote.getAnsweredAtMs());
                    }
                }

                @Override
                public void onError(@NonNull Exception ignored) {
                }
            });
        }
        publishState(null);
    }

    @Override
    public void onRemoteUserOffline(int uid, int reason) {
        if (session == null || terminating) {
            return;
        }
        if (reason == Constants.USER_OFFLINE_QUIT) {
            finishCallWithStatus(CallStatus.ENDED, getString(R.string.call_state_ended), REASON_REMOTE_QUIT, reason);
        } else {
            setDisconnectFlags(localNetworkDisconnected, true);
        }
    }

    @Override
    public void onRemoteVideoChanged(int uid, boolean videoActive, boolean explicitMute) {
        remoteVideoActive = videoActive;
        remoteVideoExplicitlyMuted = explicitMute;
        refreshProximityState();
        publishState(null);
    }

    @Override
    public void onConnectionStateChanged(int state, int reason) {
        if (session == null || terminating) {
            return;
        }
        if (state == Constants.CONNECTION_STATE_RECONNECTING) {
            setDisconnectFlags(true, remotePeerDisconnected);
        } else if (state == Constants.CONNECTION_STATE_CONNECTED) {
            if (hasReceivedHeartbeat) {
                lastHeartbeatRxMs = System.currentTimeMillis();
            }
            setDisconnectFlags(false, remotePeerDisconnected);
        } else if (state == Constants.CONNECTION_STATE_FAILED) {
            finishCallWithStatus(CallStatus.FAILED, getString(R.string.call_state_failed), REASON_AGORA_ERROR, reason);
        }
    }

    @Override
    public void onTokenPrivilegeWillExpire() {
        if (session == null || terminating) {
            return;
        }
        final String callId = session.getCallId();
        AgoraTokenProvider.fetchToken(callId, session.getChannelName(), new AgoraTokenProvider.TokenCallback() {
            @Override
            public void onTokenReady(@Nullable String token) {
                if (session != null && !terminating && callId.equals(session.getCallId()) && token != null) {
                    agoraManager.renewToken(token);
                }
            }

            @Override
            public void onError(@NonNull Exception e) {
                Log.w(TAG, "renewToken failed (keeping active call until token expires): " + e.getMessage());
            }
        });
    }

    @Override
    public void onHeartbeatReceived(int uid) {
        hasReceivedHeartbeat = true;
        lastHeartbeatRxMs = System.currentTimeMillis();
        if (remotePeerDisconnected) {
            setDisconnectFlags(localNetworkDisconnected, false);
        }
    }

    @Override
    public void onEngineError(int errCode) {
        Log.e(TAG, "Agora engine error code=" + errCode);
        if (errCode == Constants.ERR_INVALID_APP_ID || errCode == Constants.ERR_INVALID_TOKEN) {
            finishCallWithStatus(CallStatus.FAILED, getString(R.string.call_error_agora_auth), REASON_AGORA_ERROR, errCode);
        }
    }

    @Override
    public void onDestroy() {
        mainHandler.removeCallbacksAndMessages(null);
        if (callListenerReg != null) {
            callListenerReg.remove();
            callListenerReg = null;
        }
        if (audioRouter != null) {
            audioRouter.stop();
        }
        agoraManager.leaveAndDestroy();
        if (activeAgoraManagerStatic == agoraManager) {
            activeAgoraManagerStatic = null;
        }
        if (activeInstanceStatic == this) {
            activeInstanceStatic = null;
        }
        if (currentSessionStatic == session) {
            currentSessionStatic = null;
        }
        super.onDestroy();
    }

    @Nullable
    @Override
    public IBinder onBind(@NonNull Intent intent) {
        return null;
    }
}
