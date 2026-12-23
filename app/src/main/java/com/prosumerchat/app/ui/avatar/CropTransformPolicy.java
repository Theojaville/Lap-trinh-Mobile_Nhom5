package com.prosumerchat.app.ui.avatar;

import androidx.annotation.NonNull;

/**
 * CropTransformPolicy — Tính toán thuần Java cho màn hình cắt / xoay ảnh đại diện (Đợt 8).
 * Đảm bảo ảnh luôn phủ kín khung cắt vuông, hỗ trợ xoay 90° và phóng to 1x–5x.
 */
public final class CropTransformPolicy {

    public static final float MAX_ZOOM_MULTIPLIER = 5.0f;
    public static final int OUTPUT_AVATAR_SIZE_PX = 512;

    private CropTransformPolicy() {
    }

    public static int normalizeRotation(int degrees) {
        int r = degrees % 360;
        return r < 0 ? r + 360 : r;
    }

    public static int rotate90(int currentDegrees) {
        return normalizeRotation(currentDegrees + 90);
    }

    public static boolean isQuarterTurn(int degrees) {
        int r = normalizeRotation(degrees);
        return r == 90 || r == 270;
    }

    public static float effectiveWidth(float imageW, float imageH, int rotationDeg) {
        return isQuarterTurn(rotationDeg) ? imageH : imageW;
    }

    public static float effectiveHeight(float imageW, float imageH, int rotationDeg) {
        return isQuarterTurn(rotationDeg) ? imageW : imageH;
    }

    /**
     * Tỉ lệ tối thiểu để ảnh đã xoay phủ kín hoàn toàn khung cắt cropSide x cropSide.
     */
    public static float computeMinScale(float imageW, float imageH, float cropSide, int rotationDeg) {
        if (imageW <= 0f || imageH <= 0f || cropSide <= 0f) {
            return 1f;
        }
        float effW = effectiveWidth(imageW, imageH, rotationDeg);
        float effH = effectiveHeight(imageW, imageH, rotationDeg);
        return Math.max(cropSide / effW, cropSide / effH);
    }

    public static float clampZoomMultiplier(float zoomMultiplier) {
        if (zoomMultiplier < 1f) {
            return 1f;
        }
        return Math.min(zoomMultiplier, MAX_ZOOM_MULTIPLIER);
    }

    /**
     * Giới hạn độ lệch (offsetX, offsetY) tính từ tâm khung cắt để không lộ khoảng trống ở viền.
     */
    @NonNull
    public static float[] clampOffset(float offsetX,
                                      float offsetY,
                                      float imageW,
                                      float imageH,
                                      int rotationDeg,
                                      float scale,
                                      float cropSide) {
        float effW = effectiveWidth(imageW, imageH, rotationDeg) * scale;
        float effH = effectiveHeight(imageW, imageH, rotationDeg) * scale;
        float maxDx = Math.max(0f, (effW - cropSide) / 2f);
        float maxDy = Math.max(0f, (effH - cropSide) / 2f);
        float clampedX = Math.max(-maxDx, Math.min(maxDx, offsetX));
        float clampedY = Math.max(-maxDy, Math.min(maxDy, offsetY));
        return new float[]{clampedX, clampedY};
    }

    /**
     * Tính vùng cắt [left, top, size] trên hệ toạ độ của ảnh đã xoay (rotatedW x rotatedH).
     */
    @NonNull
    public static float[] computeCropRectInRotatedImage(float rotatedW,
                                                        float rotatedH,
                                                        float scale,
                                                        float offsetX,
                                                        float offsetY,
                                                        float cropSide) {
        if (scale <= 0f || rotatedW <= 0f || rotatedH <= 0f || cropSide <= 0f) {
            return new float[]{0f, 0f, Math.min(rotatedW, rotatedH)};
        }
        float cropSizeInBmp = Math.min(Math.min(rotatedW, rotatedH), cropSide / scale);
        float centerX = rotatedW / 2f - (offsetX / scale);
        float centerY = rotatedH / 2f - (offsetY / scale);
        float left = Math.max(0f, Math.min(rotatedW - cropSizeInBmp, centerX - cropSizeInBmp / 2f));
        float top = Math.max(0f, Math.min(rotatedH - cropSizeInBmp, centerY - cropSizeInBmp / 2f));
        return new float[]{left, top, cropSizeInBmp};
    }
}
