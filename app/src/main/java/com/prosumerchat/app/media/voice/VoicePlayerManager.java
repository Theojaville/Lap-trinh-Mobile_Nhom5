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

import com.prosumerchat.app.data.local.room.MessageEntity;

import java.io.File;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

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
    /** Nhiều màn cùng nghe được; mỗi màn chỉ gỡ đăng ký của chính nó. */
    private final List<PlaybackListener> listeners = new CopyOnWriteArrayList<>();
    private VoiceFileLoader fileLoader;
    /** Đang chờ tệp tải về; {@code loadToken} đổi thì kết quả tải cũ bị bỏ qua. */
    private boolean awaitingFile;
    private int loadToken;
    /** Tỉ lệ cần tua khi trình phát sẵn sàng (tin mới được bấm vào sóng âm); âm = không có. */
    private float pendingSeekFraction = -1f;

    private final Runnable progressTicker = new Runnable() {
        @Override
        public void run() {
            if (exoPlayer != null && exoPlayer.isPlaying()) {
                notifyListeners();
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

    public void addListener(@NonNull PlaybackListener listener) {
        if (!listeners.contains(listener)) {
            listeners.add(listener);
        }
        notifyListener(listener);
    }

    /** Gỡ đăng ký của một màn; không còn màn nào nghe thì dừng phát. */
    public void removeListener(@NonNull PlaybackListener listener) {
        if (listeners.remove(listener) && listeners.isEmpty()) {
            stopAndRelease();
        }
    }

    /** Tải sẵn tin thoại về máy để bấm là phát ngay. */
    public void prefetch(@NonNull MessageEntity message) {
        fileLoader().prefetch(message);
    }

    /** Phát / tạm dừng một tin; tệp chưa có trên máy thì tải trước rồi tự phát. */
    public void playOrPause(@NonNull String messageId) {
        if (!messageId.equals(activeMessageId)) {
            loadAndPlay(messageId, -1f);
        } else if (!awaitingFile) {
            pendingSeekFraction = -1f;
            pauseOrResume();
        }
    }

    /**
     * Chạm / kéo trên sóng âm: tin đang mở thì tua và phát tiếp; tin khác thì bắt đầu phát từ mốc đó.
     */
    public void seekOrPlayFrom(@NonNull String messageId, float fraction) {
        float f = Math.max(0f, Math.min(1f, fraction));
        if (exoPlayer == null || !messageId.equals(activeMessageId)) {
            loadAndPlay(messageId, f);
            return;
        }
        if (awaitingFile) {
            pendingSeekFraction = f;
            return;
        }
        long duration = exoPlayer.getDuration();
        if (duration > 0L) {
            exoPlayer.seekTo(WaveformCodec.seekTargetMs(f, duration));
        } else {
            pendingSeekFraction = f;
        }
        if (!exoPlayer.isPlaying()) {
            exoPlayer.play();
            startTicker();
        }
        notifyListeners();
    }

    /** Phát từ đường dẫn / URL có sẵn (màn demo). */
    public void togglePlayPause(@NonNull String messageId, @NonNull String sourcePathOrUrl) {
        pendingSeekFraction = -1f;
        ensurePlayer();
        if (messageId.equals(activeMessageId) && !awaitingFile) {
            pauseOrResume();
            return;
        }
        loadToken++;
        awaitingFile = false;
        activeMessageId = messageId;
        startPlayback(sourcePathOrUrl.startsWith("http")
                ? Uri.parse(sourcePathOrUrl)
                : Uri.fromFile(new File(sourcePathOrUrl)));
    }

    private void pauseOrResume() {
        ensurePlayer();
        if (exoPlayer.isPlaying()) {
            exoPlayer.pause();
            stopTicker();
        } else {
            if (exoPlayer.getPlaybackState() == Player.STATE_ENDED) {
                exoPlayer.seekTo(0);
            }
            exoPlayer.play();
            startTicker();
        }
        notifyListeners();
    }

    private void loadAndPlay(@NonNull String messageId, float seekFraction) {
        ensurePlayer();
        stopTicker();
        exoPlayer.stop();
        exoPlayer.clearMediaItems();
        activeMessageId = messageId;
        pendingSeekFraction = seekFraction;
        awaitingFile = true;
        int token = ++loadToken;
        notifyListeners();
        fileLoader().load(messageId, new VoiceFileLoader.Callback() {
            @Override
            public void onReady(@NonNull File file) {
                if (token != loadToken) {
                    return;
                }
                awaitingFile = false;
                startPlayback(Uri.fromFile(file));
            }

            @Override
            public void onError(@NonNull String message) {
                if (token == loadToken) {
                    fail(message);
                }
            }
        });
    }

    private void startPlayback(@NonNull Uri uri) {
        exoPlayer.setMediaItem(MediaItem.fromUri(uri));
        exoPlayer.setPlaybackParameters(new PlaybackParameters(currentSpeed));
        exoPlayer.prepare();
        exoPlayer.play();
        startTicker();
        notifyListeners();
    }

    private void fail(@NonNull String message) {
        stopTicker();
        awaitingFile = false;
        activeMessageId = null;
        pendingSeekFraction = -1f;
        notifyListeners();
        for (PlaybackListener l : listeners) {
            l.onPlayerError(message);
        }
    }

    private void startTicker() {
        mainHandler.removeCallbacks(progressTicker);
        mainHandler.post(progressTicker);
    }

    private void stopTicker() {
        mainHandler.removeCallbacks(progressTicker);
    }

    @NonNull
    private VoiceFileLoader fileLoader() {
        if (fileLoader == null) {
            fileLoader = new VoiceFileLoader(appContext);
        }
        return fileLoader;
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
        notifyListeners();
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
            notifyListeners();
        }
    }

    @Nullable
    public String getActiveMessageId() {
        return activeMessageId;
    }

    public float getCurrentSpeed() {
        return currentSpeed;
    }

    /** Tin đang mở còn chờ tệp tải về. */
    public boolean isLoading() {
        return awaitingFile;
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
        stopTicker();
        loadToken++;
        awaitingFile = false;
        pendingSeekFraction = -1f;
        if (exoPlayer != null) {
            exoPlayer.stop();
            exoPlayer.release();
            exoPlayer = null;
        }
        activeMessageId = null;
        notifyListeners();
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
                        stopTicker();
                        exoPlayer.pause();
                        exoPlayer.seekTo(0);
                    }
                    notifyListeners();
                }

                @Override
                public void onIsPlayingChanged(boolean isPlaying) {
                    if (isPlaying) {
                        startTicker();
                    } else {
                        stopTicker();
                    }
                    notifyListeners();
                }

                @Override
                public void onPlayerError(@NonNull PlaybackException error) {
                    fail(error.getMessage() != null ? error.getMessage() : "Playback error");
                }
            });
        }
    }

    private void notifyListeners() {
        for (PlaybackListener l : listeners) {
            notifyListener(l);
        }
    }

    private void notifyListener(@NonNull PlaybackListener listener) {
        listener.onPlaybackStateChanged(
                activeMessageId,
                exoPlayer != null && exoPlayer.isPlaying(),
                getCurrentPositionMs(),
                getDurationMs(),
                currentSpeed
        );
    }
}
