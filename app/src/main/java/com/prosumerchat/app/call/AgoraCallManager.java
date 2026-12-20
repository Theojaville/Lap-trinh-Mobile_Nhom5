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
import io.agora.rtc2.IRtcEngineEventHandler;
import io.agora.rtc2.RtcEngine;
import io.agora.rtc2.RtcEngineConfig;
import io.agora.rtc2.video.VideoCanvas;

/**
 * AgoraCallManager — Bọc {@link RtcEngine} (Java API) cho gọi thoại & gọi video 1-1.
 */
public class AgoraCallManager {

    private static final String TAG = "AgoraCallManager";

    public interface EventsListener {
        void onJoinSuccess(int uid);
        void onRemoteUserJoined(int uid);
        void onRemoteUserOffline(int uid, int reason);
        void onRemoteVideoChanged(int uid, boolean videoActive);
        void onConnectionStateChanged(int state, int reason);
        void onEngineError(int errCode);
    }

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final ExecutorService destroyExecutor = Executors.newSingleThreadExecutor();

    @Nullable
    private RtcEngine rtcEngine;
    @Nullable
    private EventsListener listener;
    private boolean initialized = false;

    public boolean initialize(@NonNull Context context,
                              @NonNull String appId,
                              @NonNull EventsListener eventsListener) {
        this.listener = eventsListener;
        if (appId.trim().isEmpty()) {
            Log.e(TAG, "AGORA_APP_ID is empty");
            return false;
        }
        try {
            RtcEngineConfig config = new RtcEngineConfig();
            config.mContext = context.getApplicationContext();
            config.mAppId = appId.trim();
            config.mEventHandler = new IRtcEngineEventHandler() {
                @Override
                public void onJoinChannelSuccess(String channel, int uid, int elapsed) {
                    mainHandler.post(() -> {
                        if (listener != null) {
                            listener.onJoinSuccess(uid);
                        }
                    });
                }

                @Override
                public void onUserJoined(int uid, int elapsed) {
                    mainHandler.post(() -> {
                        if (listener != null) {
                            listener.onRemoteUserJoined(uid);
                        }
                    });
                }

                @Override
                public void onUserOffline(int uid, int reason) {
                    mainHandler.post(() -> {
                        if (listener != null) {
                            listener.onRemoteUserOffline(uid, reason);
                        }
                    });
                }

                @Override
                public void onRemoteVideoStateChanged(int uid, int state, int reason, int elapsed) {
                    boolean active = state == Constants.REMOTE_VIDEO_STATE_STARTING
                            || state == Constants.REMOTE_VIDEO_STATE_DECODING;
                    mainHandler.post(() -> {
                        if (listener != null) {
                            listener.onRemoteVideoChanged(uid, active);
                        }
                    });
                }

                @Override
                public void onConnectionStateChanged(int state, int reason) {
                    mainHandler.post(() -> {
                        if (listener != null) {
                            listener.onConnectionStateChanged(state, reason);
                        }
                    });
                }

                @Override
                public void onError(int err) {
                    Log.w(TAG, "Agora onError: " + err);
                    mainHandler.post(() -> {
                        if (listener != null) {
                            listener.onEngineError(err);
                        }
                    });
                }
            };
            rtcEngine = RtcEngine.create(config);
            rtcEngine.setChannelProfile(Constants.CHANNEL_PROFILE_COMMUNICATION);
            rtcEngine.enableAudio();
            initialized = true;
            return true;
        } catch (Exception e) {
            Log.e(TAG, "Failed to initialize RtcEngine", e);
            initialized = false;
            return false;
        }
    }

    public boolean isInitialized() {
        return initialized && rtcEngine != null;
    }

    public int joinChannel(@Nullable String token,
                           @NonNull String channelName,
                           int localUid,
                           boolean isVideo) {
        if (rtcEngine == null) {
            return -1;
        }
        if (isVideo) {
            rtcEngine.enableVideo();
            rtcEngine.startPreview();
        } else {
            rtcEngine.disableVideo();
        }

        ChannelMediaOptions options = new ChannelMediaOptions();
        options.channelProfile = Constants.CHANNEL_PROFILE_COMMUNICATION;
        options.clientRoleType = Constants.CLIENT_ROLE_BROADCASTER;
        options.autoSubscribeAudio = true;
        options.autoSubscribeVideo = true;
        options.publishMicrophoneTrack = true;
        options.publishCameraTrack = isVideo;

        String safeToken = (token != null && !token.isEmpty()) ? token : null;
        return rtcEngine.joinChannel(safeToken, channelName, localUid, options);
    }

    public void setupLocalVideo(@Nullable SurfaceView surfaceView) {
        if (rtcEngine == null || surfaceView == null) {
            return;
        }
        rtcEngine.setupLocalVideo(new VideoCanvas(surfaceView, VideoCanvas.RENDER_MODE_HIDDEN, 0));
    }

    public void setupRemoteVideo(@Nullable SurfaceView surfaceView, int remoteUid) {
        if (rtcEngine == null || surfaceView == null) {
            return;
        }
        rtcEngine.setupRemoteVideo(new VideoCanvas(surfaceView, VideoCanvas.RENDER_MODE_HIDDEN, remoteUid));
    }

    public void setMicMuted(boolean muted) {
        if (rtcEngine != null) {
            rtcEngine.muteLocalAudioStream(muted);
        }
    }

    public void setLocalVideoEnabled(boolean enabled) {
        if (rtcEngine == null) {
            return;
        }
        if (enabled) {
            rtcEngine.enableVideo();
            rtcEngine.enableLocalVideo(true);
            rtcEngine.muteLocalVideoStream(false);
            rtcEngine.startPreview();
        } else {
            rtcEngine.muteLocalVideoStream(true);
            rtcEngine.enableLocalVideo(false);
            rtcEngine.stopPreview();
        }
    }

    public void switchCamera() {
        if (rtcEngine != null) {
            rtcEngine.switchCamera();
        }
    }

    public void setSpeakerphoneOn(boolean enabled) {
        if (rtcEngine != null) {
            rtcEngine.setEnableSpeakerphone(enabled);
        }
    }

    public void leaveAndDestroy() {
        RtcEngine engineToDestroy = rtcEngine;
        rtcEngine = null;
        initialized = false;
        listener = null;
        if (engineToDestroy != null) {
            destroyExecutor.execute(() -> {
                try {
                    engineToDestroy.stopPreview();
                    engineToDestroy.leaveChannel();
                } catch (Exception ignored) {
                } finally {
                    RtcEngine.destroy();
                }
            });
        }
    }
}
