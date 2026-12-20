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
import android.view.SurfaceView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.firestore.ListenerRegistration;
import com.prosumerchat.app.BuildConfig;
import com.prosumerchat.app.R;
import com.prosumerchat.app.call.model.CallMessageCodec;
import com.prosumerchat.app.call.model.CallSession;
import com.prosumerchat.app.call.model.CallStatus;
import com.prosumerchat.app.call.policy.CallStatePolicy;

import io.agora.rtc2.Constants;

/**
 * CallService — Foreground Service trung tâm giữ vòng đời Agora RtcEngine,
 * bộ đếm thời lượng và trạng thái cuộc gọi qua xoay màn hình / nền.
 */
public class CallService extends Service implements AgoraCallManager.EventsListener {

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
        public final boolean reconnecting;
        public final boolean pausedByGsm;
        public final boolean isSecureChat;
        public final long elapsedSeconds;
        @Nullable
        public final String terminalBannerText;

        public CallUiState(@Nullable CallSession session,
                           boolean active,
                           boolean micMuted,
                           boolean speakerOn,
                           boolean localVideoEnabled,
                           boolean remoteVideoActive,
                           boolean reconnecting,
                           boolean pausedByGsm,
                           boolean isSecureChat,
                           long elapsedSeconds,
                           @Nullable String terminalBannerText) {
            this.session = session;
            this.active = active;
            this.micMuted = micMuted;
            this.speakerOn = speakerOn;
            this.localVideoEnabled = localVideoEnabled;
            this.remoteVideoActive = remoteVideoActive;
            this.reconnecting = reconnecting;
            this.pausedByGsm = pausedByGsm;
            this.isSecureChat = isSecureChat;
            this.elapsedSeconds = elapsedSeconds;
            this.terminalBannerText = terminalBannerText;
        }

        public static CallUiState idle() {
            return new CallUiState(null, false, false, false, false, false, false, false, false, 0L, null);
        }
    }

    private static final MutableLiveData<CallUiState> uiStateLiveData =
            new MutableLiveData<>(CallUiState.idle());
    @Nullable
    private static volatile CallSession currentSessionStatic;
    @Nullable
    private static volatile AgoraCallManager activeAgoraManagerStatic;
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

    public static void startOutgoing(@NonNull Context context,
                                     @NonNull CallSession session,
                                     boolean isSecureChat) {
        Intent intent = new Intent(context, CallService.class);
        intent.setAction(ACTION_START_OUTGOING);
        intent.putExtra(EXTRA_CALL_SESSION, session);
        intent.putExtra(EXTRA_IS_SECURE, isSecureChat);
        ContextCompat.startForegroundService(context, intent);
    }

    public static void answerIncoming(@NonNull Context context,
                                      @NonNull CallSession session,
                                      boolean isSecureChat) {
        Intent intent = new Intent(context, CallService.class);
        intent.setAction(ACTION_ANSWER_INCOMING);
        intent.putExtra(EXTRA_CALL_SESSION, session);
        intent.putExtra(EXTRA_IS_SECURE, isSecureChat);
        ContextCompat.startForegroundService(context, intent);
    }

    public static void sendAction(@NonNull Context context, @NonNull String action) {
        Intent intent = new Intent(context, CallService.class);
        intent.setAction(action);
        context.startService(intent);
    }

    public static void yieldOutgoingCallForGlare(@NonNull Context context) {
        sendAction(context, ACTION_YIELD_GLARE);
    }

    public static void bindLocalVideo(@Nullable SurfaceView view) {
        AgoraCallManager mgr = activeAgoraManagerStatic;
        if (mgr != null && view != null) {
            mgr.setupLocalVideo(view);
        }
    }

    public static void bindRemoteVideo(@Nullable SurfaceView view, int remoteUid) {
        AgoraCallManager mgr = activeAgoraManagerStatic;
        if (mgr != null && view != null) {
            mgr.setupRemoteVideo(view, remoteUid);
        }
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
    private boolean reconnecting = false;
    private boolean pausedByGsm = false;
    private long connectedStartMs = 0L;
    private long elapsedSeconds = 0L;
    private boolean terminating = false;

    private final Runnable durationTicker = new Runnable() {
        @Override
        public void run() {
            if (session == null || !CallStatus.ACCEPTED.equals(session.getStatus())) {
                return;
            }
            if (connectedStartMs > 0L) {
                elapsedSeconds = Math.max(0L, (System.currentTimeMillis() - connectedStartMs) / 1000L);
            }
            publishState(null);
            updateOngoingNotification();
            mainHandler.postDelayed(this, 1000L);
        }
    };

    private final Runnable ringTimeoutRunnable = () -> {
        if (session != null && CallStatus.RINGING.equals(session.getStatus()) && session.isCaller(myUid)) {
            finishCallWithStatus(CallStatus.MISSED, getString(R.string.call_state_missed));
        }
    };

    private final Runnable reconnectTimeoutRunnable = () -> {
        if (session != null && CallStatus.ACCEPTED.equals(session.getStatus())) {
            finishCallWithStatus(CallStatus.FAILED, getString(R.string.call_state_failed));
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        audioRouter = new CallAudioRouter(this);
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
        FirebaseUser user = FirebaseAuth.getInstance().getCurrentUser();
        if (user == null) {
            stopSelf();
            return;
        }
        this.myUid = user.getUid();
        this.session = incomingSession;
        currentSessionStatic = incomingSession;
        this.isSecureChat = secure;
        this.terminating = false;
        this.micMuted = false;
        this.localVideoEnabled = incomingSession.isVideo();
        this.speakerOn = incomingSession.isVideo();
        this.remoteVideoActive = false;
        this.reconnecting = false;
        this.pausedByGsm = false;
        this.elapsedSeconds = 0L;
        this.connectedStartMs = 0L;

        startForegroundCompat(incomingSession);

        if (!agoraManager.initialize(this, BuildConfig.AGORA_APP_ID, this)) {
            finishCallWithStatus(CallStatus.FAILED, getString(R.string.call_not_configured));
            return;
        }

        audioRouter.start(interrupted -> {
            pausedByGsm = interrupted;
            agoraManager.setMicMuted(micMuted || pausedByGsm);
            publishState(null);
        }, speakerOn);
        refreshProximityState();

        if (outgoing) {
            audioRouter.startRingbackTone();
            publishState(null);
            CallSignalingRepository.getInstance().publishCreateCall(incomingSession, new CallSignalingRepository.ResultCallback<CallSession>() {
                @Override
                public void onSuccess(@Nullable CallSession data) {
                    if (session == null || terminating) {
                        return;
                    }
                    attachSignalingListener(incomingSession.getCallId());
                    mainHandler.postDelayed(ringTimeoutRunnable, CallStatePolicy.RING_TIMEOUT_MS);
                    CallPushNotifier.notifyIncomingCall(incomingSession.getCallId());
                    joinAgoraChannel();
                }

                @Override
                public void onError(@NonNull Exception e) {
                    finishCallWithStatus(CallStatus.FAILED, getString(R.string.call_state_failed));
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
                            if (session == null || terminating) {
                                return;
                            }
                            session.setStatus(CallStatus.ACCEPTED);
                            connectedStartMs = System.currentTimeMillis();
                            attachSignalingListener(incomingSession.getCallId());
                            mainHandler.post(durationTicker);
                            joinAgoraChannel();
                        }

                        @Override
                        public void onError(@NonNull Exception e) {
                            finishCallWithStatus(CallStatus.FAILED, getString(R.string.call_state_failed));
                        }
                    }
            );
        }
    }

    private void joinAgoraChannel() {
        if (session == null || terminating) {
            return;
        }
        CallSession target = session;
        AgoraTokenProvider.fetchToken(target.getCallId(), target.getChannelName(), new AgoraTokenProvider.TokenCallback() {
            @Override
            public void onTokenReady(@Nullable String token) {
                if (session == null || terminating) {
                    return;
                }
                int res = agoraManager.joinChannel(
                        token,
                        target.getChannelName(),
                        target.getMyAgoraUid(myUid),
                        target.isVideo()
                );
                if (res != 0) {
                    finishCallWithStatus(CallStatus.FAILED, getString(R.string.call_state_failed));
                }
            }

            @Override
            public void onError(@NonNull Exception e) {
                finishCallWithStatus(CallStatus.FAILED, getString(R.string.call_state_failed));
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
                if (session == null || terminating) {
                    return;
                }
                String oldStatus = session.getStatus();
                session.setStatus(updated.getStatus());
                session.setAnsweredAtMs(updated.getAnsweredAtMs());
                session.setEndedAtMs(updated.getEndedAtMs());
                session.setEndedBy(updated.getEndedBy());
                session.setDurationSec(updated.getDurationSec());

                if (CallStatus.RINGING.equals(oldStatus) && CallStatus.ACCEPTED.equals(updated.getStatus())) {
                    mainHandler.removeCallbacks(ringTimeoutRunnable);
                    audioRouter.stopRingbackTone();
                    connectedStartMs = updated.getAnsweredAtMs() > 0L ? updated.getAnsweredAtMs() : System.currentTimeMillis();
                    mainHandler.post(durationTicker);
                    refreshProximityState();
                    publishState(null);
                    updateOngoingNotification();
                    return;
                }

                if (CallStatus.isTerminal(updated.getStatus())) {
                    String banner = resolveTerminalBanner(updated.getStatus());
                    cleanupAndStop(updated, banner, true);
                }
            }

            @Override
            public void onError(@NonNull Exception e) {
                // Giữ kênh hiện tại nếu mất snapshot tạm thời
            }
        });
    }

    private void handleUserEndCall() {
        if (session == null || terminating) {
            stopSelf();
            return;
        }
        String targetStatus = CallStatus.ACCEPTED.equals(session.getStatus())
                ? CallStatus.ENDED
                : CallStatus.ENDED;
        finishCallWithStatus(targetStatus, getString(R.string.call_state_ended));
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
        cleanupAndStop(session, null, false);
    }

    private void finishCallWithStatus(@NonNull String targetStatus, @Nullable String banner) {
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
        cleanupAndStop(snapshot, banner, true);
    }

    private void cleanupAndStop(@NonNull CallSession finalSession,
                                @Nullable String banner,
                                boolean recordHistoryIfCaller) {
        terminating = true;
        mainHandler.removeCallbacks(durationTicker);
        mainHandler.removeCallbacks(ringTimeoutRunnable);
        mainHandler.removeCallbacks(reconnectTimeoutRunnable);

        if (callListenerReg != null) {
            callListenerReg.remove();
            callListenerReg = null;
        }
        audioRouter.stop();
        agoraManager.leaveAndDestroy();

        if (recordHistoryIfCaller && finalSession.isCaller(myUid) && historyRecorder != null) {
            long dur = CallStatus.ENDED.equals(finalSession.getStatus()) ? elapsedSeconds : 0L;
            historyRecorder.recordCallResult(finalSession, dur);
        }

        currentSessionStatic = null;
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
                isSecureChat,
                elapsedSeconds,
                banner
        ));
        stopForeground(STOP_FOREGROUND_REMOVE);
        stopSelf();
    }

    private void startForegroundCompat(@NonNull CallSession s) {
        String subtitle = s.isCaller(myUid)
                ? getString(R.string.call_state_calling)
                : getString(R.string.call_state_connecting);
        Notification notification = CallNotificationHelper.buildOngoingCallNotification(
                this, s, myUid, subtitle, isSecureChat
        );
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            int fgsType = ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE;
            if (s.isVideo()) {
                fgsType |= ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA;
            }
            startForeground(CallNotificationHelper.ONGOING_NOTIFICATION_ID, notification, fgsType);
        } else {
            startForeground(CallNotificationHelper.ONGOING_NOTIFICATION_ID, notification);
        }
    }

    private void updateOngoingNotification() {
        if (session == null || terminating) {
            return;
        }
        String subtitle = CallStatus.ACCEPTED.equals(session.getStatus())
                ? CallMessageCodec.formatDurationClock(elapsedSeconds)
                : getString(R.string.call_state_calling);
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
                reconnecting,
                pausedByGsm,
                isSecureChat,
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
        mainHandler.removeCallbacks(reconnectTimeoutRunnable);
        reconnecting = false;
        publishState(null);
    }

    @Override
    public void onRemoteUserOffline(int uid, int reason) {
        if (session == null || terminating) {
            return;
        }
        if (reason == Constants.USER_OFFLINE_QUIT) {
            finishCallWithStatus(CallStatus.ENDED, getString(R.string.call_state_ended));
        } else {
            reconnecting = true;
            publishState(null);
            mainHandler.removeCallbacks(reconnectTimeoutRunnable);
            mainHandler.postDelayed(reconnectTimeoutRunnable, 10_000L);
        }
    }

    @Override
    public void onRemoteVideoChanged(int uid, boolean videoActive) {
        remoteVideoActive = videoActive;
        refreshProximityState();
        publishState(null);
    }

    @Override
    public void onConnectionStateChanged(int state, int reason) {
        if (session == null || terminating) {
            return;
        }
        if (state == Constants.CONNECTION_STATE_RECONNECTING) {
            reconnecting = true;
            publishState(null);
            mainHandler.removeCallbacks(reconnectTimeoutRunnable);
            mainHandler.postDelayed(reconnectTimeoutRunnable, CallStatePolicy.RECONNECT_TIMEOUT_MS);
        } else if (state == Constants.CONNECTION_STATE_CONNECTED) {
            reconnecting = false;
            mainHandler.removeCallbacks(reconnectTimeoutRunnable);
            publishState(null);
        } else if (state == Constants.CONNECTION_STATE_FAILED) {
            finishCallWithStatus(CallStatus.FAILED, getString(R.string.call_state_failed));
        }
    }

    @Override
    public void onEngineError(int errCode) {
        if (errCode == Constants.ERR_INVALID_APP_ID || errCode == Constants.ERR_INVALID_TOKEN) {
            finishCallWithStatus(CallStatus.FAILED, getString(R.string.call_state_failed));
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
        currentSessionStatic = null;
        super.onDestroy();
    }

    @Nullable
    @Override
    public IBinder onBind(@NonNull Intent intent) {
        return null;
    }
}
