package com.prosumerchat.app.media.voice;

import android.content.Context;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.media3.common.MediaItem;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.PlaybackParameters;
import androidx.media3.common.Player;
import androidx.media3.exoplayer.ExoPlayer;

import java.io.File;

/**
 * Trình phát Voice Note dùng AndroidX Media3 (ExoPlayer) 100% Java API theo SRS FR-05.03:
 * - Chỉ phát 1 bong bóng thoại tại một thời điểm (chuyển sang tin khác tự dừng tin cũ).
 * - Hỗ trợ tua vị trí và chuyển tốc độ phát 1.0x -> 1.5x -> 2.0x.
 */
public final class VoicePlayerManager {
    public static final float[] SPEED_STEPS = new float[]{1.0f, 1.5f, 2.0f};

    public interface PlaybackListener {
        void onPlaybackStateChanged(@Nullable String activeMessageId,
                                    boolean isPlaying,
                                    long positionMs,
                                    long durationMs,
                                    float speed);

        default void onPlayerError(@NonNull String errorMessage) {
        }
    }

    private static volatile VoicePlayerManager instance;

    private final Context appContext;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private ExoPlayer exoPlayer;
    private String activeMessageId;
    private float currentSpeed = 1.0f;
    private PlaybackListener listener;
    /** Tỉ lệ cần tua khi trình phát sẵn sàng (tin mới được bấm vào sóng âm); âm = không có. */
    private float pendingSeekFraction = -1f;

    private final Runnable progressTicker = new Runnable() {
        @Override
        public void run() {
            if (exoPlayer != null && exoPlayer.isPlaying()) {
                notifyListener();
                mainHandler.postDelayed(this, 100L);
            }
        }
    };

    private VoicePlayerManager(@NonNull Context context) {
        this.appContext = context.getApplicationContext();
    }

    @NonNull
    public static VoicePlayerManager getInstance(@NonNull Context context) {
        if (instance == null) {
            synchronized (VoicePlayerManager.class) {
                if (instance == null) {
                    instance = new VoicePlayerManager(context);
                }
            }
        }
        return instance;
    }

    public void setListener(@Nullable PlaybackListener listener) {
        this.listener = listener;
        notifyListener();
    }

    public void togglePlayPause(@NonNull String messageId, @NonNull String sourcePathOrUrl) {
        pendingSeekFraction = -1f;
        ensurePlayer();
        if (messageId.equals(activeMessageId)) {
            if (exoPlayer.isPlaying()) {
                exoPlayer.pause();
                mainHandler.removeCallbacks(progressTicker);
            } else {
                if (exoPlayer.getPlaybackState() == Player.STATE_ENDED) {
                    exoPlayer.seekTo(0);
                }
                exoPlayer.play();
                mainHandler.post(progressTicker);
            }
            notifyListener();
            return;
        }

        activeMessageId = messageId;
        Uri uri = sourcePathOrUrl.startsWith("http")
                ? Uri.parse(sourcePathOrUrl)
                : Uri.fromFile(new File(sourcePathOrUrl));
        exoPlayer.setMediaItem(MediaItem.fromUri(uri));
        exoPlayer.setPlaybackParameters(new PlaybackParameters(currentSpeed));
        exoPlayer.prepare();
        exoPlayer.play();
        mainHandler.removeCallbacks(progressTicker);
        mainHandler.post(progressTicker);
        notifyListener();
    }

    /**
     * Chạm / kéo trên sóng âm: tin đang mở thì tua và phát tiếp; tin khác thì bắt đầu phát từ mốc đó.
     */
    public void seekOrPlayFrom(@NonNull String messageId, @NonNull String sourcePathOrUrl, float fraction) {
        float f = Math.max(0f, Math.min(1f, fraction));
        if (exoPlayer != null && messageId.equals(activeMessageId)) {
            long duration = exoPlayer.getDuration();
            if (duration > 0L) {
                exoPlayer.seekTo(WaveformCodec.seekTargetMs(f, duration));
            } else {
                pendingSeekFraction = f;
            }
            if (!exoPlayer.isPlaying()) {
                exoPlayer.play();
                mainHandler.removeCallbacks(progressTicker);
                mainHandler.post(progressTicker);
            }
            notifyListener();
            return;
        }
        togglePlayPause(messageId, sourcePathOrUrl);
        pendingSeekFraction = f;
    }

    public float cycleSpeed() {
        int nextIdx = 0;
        for (int i = 0; i < SPEED_STEPS.length; i++) {
            if (Math.abs(SPEED_STEPS[i] - currentSpeed) < 0.05f) {
                nextIdx = (i + 1) % SPEED_STEPS.length;
                break;
            }
        }
        currentSpeed = SPEED_STEPS[nextIdx];
        if (exoPlayer != null) {
            exoPlayer.setPlaybackParameters(new PlaybackParameters(currentSpeed));
        }
        notifyListener();
        return currentSpeed;
    }

    public void seekToFraction(@NonNull String messageId, float fraction) {
        if (exoPlayer == null || !messageId.equals(activeMessageId)) {
            return;
        }
        long duration = Math.max(0L, exoPlayer.getDuration());
        if (duration > 0) {
            long target = (long) (duration * Math.max(0f, Math.min(1f, fraction)));
            exoPlayer.seekTo(target);
            notifyListener();
        }
    }

    @Nullable
    public String getActiveMessageId() {
        return activeMessageId;
    }

    public float getCurrentSpeed() {
        return currentSpeed;
    }

    public boolean isPlayingMessage(@NonNull String messageId) {
        return messageId.equals(activeMessageId) && exoPlayer != null && exoPlayer.isPlaying();
    }

    public long getCurrentPositionMs() {
        return exoPlayer != null ? Math.max(0L, exoPlayer.getCurrentPosition()) : 0L;
    }

    public long getDurationMs() {
        return exoPlayer != null ? Math.max(0L, exoPlayer.getDuration()) : 0L;
    }

    public void stopAndRelease() {
        mainHandler.removeCallbacks(progressTicker);
        if (exoPlayer != null) {
            exoPlayer.stop();
            exoPlayer.release();
            exoPlayer = null;
        }
        activeMessageId = null;
        notifyListener();
    }

    private void ensurePlayer() {
        if (exoPlayer == null) {
            exoPlayer = new ExoPlayer.Builder(appContext).build();
            exoPlayer.addListener(new Player.Listener() {
                @Override
                public void onPlaybackStateChanged(int playbackState) {
                    if (playbackState == Player.STATE_READY && pendingSeekFraction >= 0f) {
                        long duration = exoPlayer.getDuration();
                        if (duration > 0L) {
                            exoPlayer.seekTo(WaveformCodec.seekTargetMs(pendingSeekFraction, duration));
                        }
                        pendingSeekFraction = -1f;
                    }
                    if (playbackState == Player.STATE_ENDED) {
                        mainHandler.removeCallbacks(progressTicker);
                        exoPlayer.pause();
                        exoPlayer.seekTo(0);
                    }
                    notifyListener();
                }

                @Override
                public void onIsPlayingChanged(boolean isPlaying) {
                    if (isPlaying) {
                        mainHandler.post(progressTicker);
                    } else {
                        mainHandler.removeCallbacks(progressTicker);
                    }
                    notifyListener();
                }

                @Override
                public void onPlayerError(@NonNull PlaybackException error) {
                    mainHandler.removeCallbacks(progressTicker);
                    activeMessageId = null;
                    notifyListener();
                    if (listener != null) {
                        listener.onPlayerError(error.getMessage() != null ? error.getMessage() : "Playback error");
                    }
                }
            });
        }
    }

    private void notifyListener() {
        if (listener != null) {
            listener.onPlaybackStateChanged(
                    activeMessageId,
                    exoPlayer != null && exoPlayer.isPlaying(),
                    getCurrentPositionMs(),
                    getDurationMs(),
                    currentSpeed
            );
        }
    }
}
