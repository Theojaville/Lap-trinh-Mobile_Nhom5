package com.prosumerchat.app.call;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.SurfaceView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import io.agora.rtc2.ChannelMediaOptions;
import io.agora.rtc2.Constants;
import io.agora.rtc2.DataStreamConfig;
import io.agora.rtc2.IRtcEngineEventHandler;
import io.agora.rtc2.RtcEngine;
import io.agora.rtc2.RtcEngineConfig;
import io.agora.rtc2.video.VideoCanvas;

/**
 * AgoraCallManager — Bọc {@link RtcEngine} (Java API) cho gọi thoại & gọi video 1-1.
 * Dùng 1 luồng nối tiếp chung cho cả create và destroy để tránh race condition khi gọi lại liên tiếp.
 */
public class AgoraCallManager {

    private static final String TAG = "AgoraCallManager";
    private static final long INIT_TIMEOUT_MS = 5_000L;
    private static final byte[] HEARTBEAT_PAYLOAD = new byte[]{1};
    private static final ExecutorService ENGINE_SERIAL_EXECUTOR = Executors.newSingleThreadExecutor();

    public interface EventsListener {
        void onJoinSuccess(int uid);
        void onRemoteUserJoined(int uid);
        void onRemoteUserOffline(int uid, int reason);
        void onRemoteVideoChanged(int uid, boolean videoActive, boolean explicitMute);
        void onConnectionStateChanged(int state, int reason);
        void onEngineError(int errCode);
        void onTokenPrivilegeWillExpire();
        void onHeartbeatReceived(int uid);
    }

    public interface InitCallback {
        void onResult(boolean success);
    }

    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    @Nullable
    private volatile RtcEngine rtcEngine;
    @Nullable
    private volatile EventsListener listener;
    private volatile boolean initialized = false;
    private volatile int heartbeatStreamId = -1;
    private long engineSessionGen = 0L;

    public void initializeAsync(@NonNull Context context,
                                @NonNull String appId,
                                @NonNull EventsListener eventsListener,
                                @NonNull InitCallback callback) {
        final Context appCtx = context.getApplicationContext();
        final String cleanAppId = appId.trim();
        final long myGen;
        synchronized (this) {
            this.listener = eventsListener;
            myGen = ++engineSessionGen;
        }
        if (cleanAppId.isEmpty()) {
            Log.e(TAG, "AGORA_APP_ID is empty");
            callback.onResult(false);
            return;
        }

        final boolean[] completed = {false};
        Runnable timeoutTask = () -> {
            if (!completed[0]) {
                completed[0] = true;
                Log.e(TAG, "Agora initializeAsync timed out (>5s)");
                callback.onResult(false);
            }
        };
        mainHandler.postDelayed(timeoutTask, INIT_TIMEOUT_MS);

        ENGINE_SERIAL_EXECUTOR.execute(() -> {
            boolean ok = false;
            try {
                if (!isCurrentGen(myGen)) {
                    return;
                }
                RtcEngineConfig config = new RtcEngineConfig();
                config.mContext = appCtx;
                config.mAppId = cleanAppId;
                config.mEventHandler = new IRtcEngineEventHandler() {
                    @Override
                    public void onJoinChannelSuccess(String channel, int uid, int elapsed) {
                        mainHandler.post(() -> {
                            EventsListener l = listener;
                            if (l != null && isCurrentGen(myGen)) {
                                l.onJoinSuccess(uid);
                            }
                        });
                    }

                    @Override
                    public void onUserJoined(int uid, int elapsed) {
                        mainHandler.post(() -> {
                            EventsListener l = listener;
                            if (l != null && isCurrentGen(myGen)) {
                                l.onRemoteUserJoined(uid);
                            }
                        });
                    }

                    @Override
                    public void onUserOffline(int uid, int reason) {
                        mainHandler.post(() -> {
                            EventsListener l = listener;
                            if (l != null && isCurrentGen(myGen)) {
                                l.onRemoteUserOffline(uid, reason);
                            }
                        });
                    }

                    @Override
                    public void onRemoteVideoStateChanged(int uid, int state, int reason, int elapsed) {
                        boolean active = state == Constants.REMOTE_VIDEO_STATE_STARTING
                                || state == Constants.REMOTE_VIDEO_STATE_DECODING;
                        boolean explicitMute = state == Constants.REMOTE_VIDEO_STATE_STOPPED
                                && reason == Constants.REMOTE_VIDEO_STATE_REASON_REMOTE_MUTED;
                        mainHandler.post(() -> {
                            EventsListener l = listener;
                            if (l != null && isCurrentGen(myGen)) {
                                l.onRemoteVideoChanged(uid, active, explicitMute);
                            }
                        });
                    }

                    @Override
                    public void onConnectionStateChanged(int state, int reason) {
                        mainHandler.post(() -> {
                            EventsListener l = listener;
                            if (l != null && isCurrentGen(myGen)) {
                                l.onConnectionStateChanged(state, reason);
                            }
                        });
                    }

                    @Override
                    public void onTokenPrivilegeWillExpire(String token) {
                        mainHandler.post(() -> {
                            EventsListener l = listener;
                            if (l != null && isCurrentGen(myGen)) {
                                l.onTokenPrivilegeWillExpire();
                            }
                        });
                    }

                    @Override
                    public void onStreamMessage(int uid, int streamId, byte[] data) {
                        mainHandler.post(() -> {
                            EventsListener l = listener;
                            if (l != null && isCurrentGen(myGen)) {
                                l.onHeartbeatReceived(uid);
                            }
                        });
                    }

                    @Override
                    public void onError(int err) {
                        Log.w(TAG, "Agora onError: " + err);
                        mainHandler.post(() -> {
                            EventsListener l = listener;
                            if (l != null && isCurrentGen(myGen)) {
                                l.onEngineError(err);
                            }
                        });
                    }
                };
                RtcEngine created = RtcEngine.create(config);
                created.setChannelProfile(Constants.CHANNEL_PROFILE_COMMUNICATION);
                created.enableAudio();
                if (!isCurrentGen(myGen)) {
                    try {
                        RtcEngine.destroy();
                    } catch (Exception ignored) {
                    }
                    return;
                }
                rtcEngine = created;
                initialized = true;
                ok = true;
            } catch (Exception e) {
                Log.e(TAG, "Failed to initialize RtcEngine", e);
                initialized = false;
            }

            final boolean result = ok;
            mainHandler.post(() -> {
                mainHandler.removeCallbacks(timeoutTask);
                if (!completed[0]) {
                    completed[0] = true;
                    callback.onResult(result);
                }
            });
        });
    }

    private synchronized boolean isCurrentGen(long gen) {
        return engineSessionGen == gen;
    }

    public boolean isInitialized() {
        return initialized && rtcEngine != null;
    }

    public int joinChannel(@Nullable String token,
                           @NonNull String channelName,
                           int localUid,
                           boolean isVideo) {
        RtcEngine engine = rtcEngine;
        if (engine == null) {
            return -1;
        }
        if (isVideo) {
            engine.enableVideo();
            engine.startPreview();
        } else {
            engine.disableVideo();
        }

        ChannelMediaOptions options = new ChannelMediaOptions();
        options.channelProfile = Constants.CHANNEL_PROFILE_COMMUNICATION;
        options.clientRoleType = Constants.CLIENT_ROLE_BROADCASTER;
        options.autoSubscribeAudio = true;
        options.autoSubscribeVideo = true;
        options.publishMicrophoneTrack = true;
        options.publishCameraTrack = isVideo;

        String safeToken = (token != null && !token.isEmpty()) ? token : null;
        int res = engine.joinChannel(safeToken, channelName, localUid, options);
        if (res == 0) {
            DataStreamConfig dsConfig = new DataStreamConfig();
            dsConfig.ordered = false;
            dsConfig.syncWithAudio = false;
            heartbeatStreamId = engine.createDataStream(dsConfig);
        }
        return res;
    }

    public void renewToken(@NonNull String newToken) {
        RtcEngine engine = rtcEngine;
        if (engine != null && !newToken.isEmpty()) {
            engine.renewToken(newToken);
        }
    }

    public void sendHeartbeat() {
        RtcEngine engine = rtcEngine;
        int streamId = heartbeatStreamId;
        if (engine != null && streamId >= 0) {
            try {
                engine.sendStreamMessage(streamId, HEARTBEAT_PAYLOAD);
            } catch (Exception e) {
                Log.w(TAG, "sendHeartbeat ignored: " + e.getMessage());
            }
        }
    }

    public boolean setupLocalVideo(@Nullable SurfaceView surfaceView) {
        RtcEngine engine = rtcEngine;
        if (engine == null || surfaceView == null) {
            return false;
        }
        return engine.setupLocalVideo(new VideoCanvas(surfaceView, VideoCanvas.RENDER_MODE_HIDDEN, 0)) == 0;
    }

    public boolean setupRemoteVideo(@Nullable SurfaceView surfaceView, int remoteUid) {
        RtcEngine engine = rtcEngine;
        if (engine == null || surfaceView == null) {
            return false;
        }
        return engine.setupRemoteVideo(new VideoCanvas(surfaceView, VideoCanvas.RENDER_MODE_HIDDEN, remoteUid)) == 0;
    }

    public void setMicMuted(boolean muted) {
        RtcEngine engine = rtcEngine;
        if (engine != null) {
            engine.muteLocalAudioStream(muted);
        }
    }

    public void setLocalVideoEnabled(boolean enabled) {
        RtcEngine engine = rtcEngine;
        if (engine == null) {
            return;
        }
        if (enabled) {
            engine.enableVideo();
            engine.enableLocalVideo(true);
            engine.muteLocalVideoStream(false);
            engine.startPreview();
        } else {
            engine.muteLocalVideoStream(true);
            engine.enableLocalVideo(false);
            engine.stopPreview();
        }
    }

    public void switchCamera() {
        RtcEngine engine = rtcEngine;
        if (engine != null) {
            engine.switchCamera();
        }
    }

    public void setSpeakerphoneOn(boolean enabled) {
        RtcEngine engine = rtcEngine;
        if (engine != null) {
            engine.setEnableSpeakerphone(enabled);
        }
    }

    public void leaveAndDestroy() {
        RtcEngine engineToDestroy;
        synchronized (this) {
            engineSessionGen++;
            engineToDestroy = rtcEngine;
            rtcEngine = null;
            initialized = false;
            heartbeatStreamId = -1;
            listener = null;
        }
        if (engineToDestroy != null) {
            ENGINE_SERIAL_EXECUTOR.execute(() -> {
                try {
                    engineToDestroy.stopPreview();
                    engineToDestroy.leaveChannel();
                } catch (Exception ignored) {
                } finally {
                    try {
                        RtcEngine.destroy();
                    } catch (Exception ignored) {
                    }
                }
            });
        }
    }
}
