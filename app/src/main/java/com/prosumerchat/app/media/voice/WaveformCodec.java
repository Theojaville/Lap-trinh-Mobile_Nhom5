package com.prosumerchat.app.media.voice;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * Chuẩn hóa, nén và giải mã dữ liệu sóng âm (waveform) của Voice Note thành chuỗi lưu Room/Firestore.
 */
public final class WaveformCodec {
    public static final int TARGET_BARS = 36;

    private WaveformCodec() {
    }

    @NonNull
    public static String encodeNormalized(@NonNull List<Integer> rawAmplitudes) {
        if (rawAmplitudes.isEmpty()) {
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < TARGET_BARS; i++) {
                if (i > 0) sb.append(',');
                sb.append(20);
            }
            return sb.toString();
        }

        int[] resampled = resample(rawAmplitudes, TARGET_BARS);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < resampled.length; i++) {
            if (i > 0) sb.append(',');
            sb.append(resampled[i]);
        }
        return sb.toString();
    }

    @NonNull
    public static int[] decode(@Nullable String waveformData) {
        if (waveformData == null || waveformData.trim().isEmpty()) {
            int[] fallback = new int[TARGET_BARS];
            for (int i = 0; i < TARGET_BARS; i++) {
                fallback[i] = 25 + ((i * 17) % 55);
            }
            return fallback;
        }
        String[] parts = waveformData.split(",");
        int[] values = new int[parts.length];
        for (int i = 0; i < parts.length; i++) {
            try {
                int v = Integer.parseInt(parts[i].trim());
                values[i] = Math.max(8, Math.min(100, v));
            } catch (NumberFormatException e) {
                values[i] = 20;
            }
        }
        return values;
    }

    @NonNull
    private static int[] resample(@NonNull List<Integer> raw, int targetCount) {
        int[] out = new int[targetCount];
        int maxAmp = 1;
        for (int v : raw) {
            if (v > maxAmp) {
                maxAmp = v;
            }
        }
        // Ngưỡng sàn giúp voice nhỏ vẫn thấy biên độ rõ ràng
        int denominator = Math.max(maxAmp, 2000);
        int n = raw.size();
        for (int i = 0; i < targetCount; i++) {
            int idx = Math.min(n - 1, (i * n) / targetCount);
            int normalized = (int) Math.round((raw.get(idx) * 100.0) / denominator);
            out[i] = Math.max(10, Math.min(100, normalized));
        }
        return out;
    }

    @NonNull
    public static String formatDuration(long durationMs) {
        long totalSec = Math.max(0L, durationMs / 1000L);
        long min = totalSec / 60L;
        long sec = totalSec % 60L;
        return String.format(java.util.Locale.US, "%02d:%02d", min, sec);
    }

    /** Tỉ lệ đã phát (0..1) để tô sóng âm; thời lượng chưa biết thì 0. */
    public static float progressFraction(long positionMs, long durationMs) {
        if (durationMs <= 0L || positionMs <= 0L) {
            return 0f;
        }
        return Math.min(1f, (float) positionMs / (float) durationMs);
    }

    /** Vị trí chạm trên dải sóng → tỉ lệ 0..1 (bỏ phần đệm hai bên). */
    public static float touchFraction(float x, int paddingLeft, int viewWidth, int paddingRight) {
        float usable = viewWidth - paddingLeft - paddingRight;
        if (usable <= 0f) {
            return 0f;
        }
        return Math.max(0f, Math.min(1f, (x - paddingLeft) / usable));
    }

    /** Mốc tua (ms) từ tỉ lệ; giữ lại 1 chút trước khi hết để không kết thúc ngay. */
    public static long seekTargetMs(float fraction, long durationMs) {
        if (durationMs <= 0L) {
            return 0L;
        }
        float f = Math.max(0f, Math.min(1f, fraction));
        long target = (long) (durationMs * f);
        return Math.min(target, Math.max(0L, durationMs - 250L));
    }
}
