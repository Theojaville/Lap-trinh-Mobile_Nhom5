package com.prosumerchat.app.media.voice;

import android.content.Context;
import android.media.MediaRecorder;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Ghi âm Voice Note chuẩn AAC (.m4a) theo SRS FR-05.03:
 * - Tương thích minSdk 25 -> targetSdk 37.
 * - Phát biên độ sóng âm thời gian thực mỗi 80ms để vẽ live waveform.
 * - Hỗ trợ dừng để gửi hoặc hủy (xóa file tạm ngay).
 */
public final class VoiceRecorderManager {
    private static final long SAMPLE_INTERVAL_MS = 80L;
    private static final long MIN_VALID_DURATION_MS = 800L;

    public interface Listener {
        void onAmplitude(int normalizedPercent, long elapsedMs);

        void onError(@NonNull String errorMessage);
    }

    public static final class RecordingResult {
        @NonNull
        public final File audioFile;
        public final long durationMs;
        @NonNull
        public final String waveformData;

        public RecordingResult(@NonNull File audioFile, long durationMs, @NonNull String waveformData) {
            this.audioFile = audioFile;
            this.durationMs = durationMs;
            this.waveformData = waveformData;
        }
    }

    private final Context appContext;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final List<Integer> collectedAmplitudes = new ArrayList<>();

    private MediaRecorder recorder;
    private File currentOutputFile;
    private long startTimeMs;
    private boolean isRecording;
    private Listener listener;

    private final Runnable amplitudeTicker = new Runnable() {
        @Override
        public void run() {
            if (!isRecording || recorder == null) {
                return;
            }
            try {
                int rawAmp = recorder.getMaxAmplitude();
                collectedAmplitudes.add(rawAmp);
                int norm = Math.max(10, Math.min(100, (int) Math.round((rawAmp / 16000.0) * 100.0)));
                long elapsed = System.currentTimeMillis() - startTimeMs;
                if (listener != null) {
                    listener.onAmplitude(norm, elapsed);
                }
                mainHandler.postDelayed(this, SAMPLE_INTERVAL_MS);
            } catch (RuntimeException ignored) {
            }
        }
    };

    public VoiceRecorderManager(@NonNull Context context) {
        this.appContext = context.getApplicationContext();
    }

    @SuppressWarnings("deprecation")
    public synchronized boolean startRecording(@Nullable Listener listener) {
        if (isRecording) {
            return false;
        }
        this.listener = listener;
        this.collectedAmplitudes.clear();

        File dir = new File(appContext.getFilesDir(), "voice_notes");
        if (!dir.exists() && !dir.mkdirs()) {
            if (listener != null) listener.onError("Không thể tạo thư mục ghi âm");
            return false;
        }

        currentOutputFile = new File(dir, "voice_" + UUID.randomUUID() + ".m4a");
        recorder = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
                ? new MediaRecorder(appContext)
                : new MediaRecorder();

        try {
            recorder.setAudioSource(MediaRecorder.AudioSource.MIC);
            recorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4);
            recorder.setAudioEncoder(MediaRecorder.AudioEncoder.AAC);
            recorder.setAudioEncodingBitRate(64000);
            recorder.setAudioSamplingRate(44100);
            recorder.setOutputFile(currentOutputFile.getAbsolutePath());
            recorder.prepare();
            recorder.start();

            startTimeMs = System.currentTimeMillis();
            isRecording = true;
            mainHandler.post(amplitudeTicker);
            return true;
        } catch (IOException | RuntimeException e) {
            releaseRecorderQuietly();
            deleteFileQuietly(currentOutputFile);
            currentOutputFile = null;
            if (listener != null) {
                listener.onError("Không thể bắt đầu ghi âm: " + e.getMessage());
            }
            return false;
        }
    }

    @Nullable
    public synchronized RecordingResult stopAndSave() {
        if (!isRecording || recorder == null) {
            return null;
        }
        mainHandler.removeCallbacks(amplitudeTicker);
        isRecording = false;
        long duration = System.currentTimeMillis() - startTimeMs;

        try {
            recorder.stop();
        } catch (RuntimeException e) {
            releaseRecorderQuietly();
            deleteFileQuietly(currentOutputFile);
            currentOutputFile = null;
            return null;
        }
        releaseRecorderQuietly();

        File output = currentOutputFile;
        currentOutputFile = null;
        if (output == null || !output.exists() || duration < MIN_VALID_DURATION_MS) {
            deleteFileQuietly(output);
            return null;
        }

        String waveform = WaveformCodec.encodeNormalized(collectedAmplitudes);
        return new RecordingResult(output, duration, waveform);
    }

    public synchronized void cancelRecording() {
        if (!isRecording) {
            return;
        }
        mainHandler.removeCallbacks(amplitudeTicker);
        isRecording = false;
        try {
            if (recorder != null) {
                recorder.stop();
            }
        } catch (RuntimeException ignored) {
        }
        releaseRecorderQuietly();
        deleteFileQuietly(currentOutputFile);
        currentOutputFile = null;
    }

    public boolean isRecording() {
        return isRecording;
    }

    private void releaseRecorderQuietly() {
        if (recorder != null) {
            try {
                recorder.reset();
            } catch (RuntimeException ignored) {
            }
            try {
                recorder.release();
            } catch (RuntimeException ignored) {
            }
            recorder = null;
        }
    }

    private static void deleteFileQuietly(@Nullable File file) {
        if (file != null && file.exists()) {
            //noinspection ResultOfMethodCallIgnored
            file.delete();
        }
    }
}
