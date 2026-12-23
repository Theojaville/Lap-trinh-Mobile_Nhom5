package com.prosumerchat.app.ui.chatdetail;

import androidx.annotation.NonNull;

/**
 * AlbumLayoutPolicy — Tính toán thuần Java cho kích thước ảnh đơn đúng tỉ lệ
 * và bố cục gộp nhiều ảnh (2–10 ảnh) trong khung chat (Đợt 10).
 */
public final class AlbumLayoutPolicy {

    public static final float SINGLE_IMAGE_MAX_WIDTH_RATIO = 0.50f;
    public static final float SINGLE_IMAGE_MAX_HEIGHT_RATIO = 0.60f;
    public static final float ALBUM_MAX_WIDTH_RATIO = 0.66f;
    public static final float EXTREME_TALL_ASPECT_RATIO = 3.0f;

    public enum AlbumLayoutType {
        SINGLE,
        TWO_COLUMNS_3_2,
        TWO_ROWS_1_1,
        ONE_LEFT_TWO_RIGHT_1_1,
        GRID_2X2_1_1,
        GRID_2X2_OVERFLOW_1_1
    }

    public static final class SizePx {
        public final int widthPx;
        public final int heightPx;
        public final boolean croppedExtremeTall;

        public SizePx(int widthPx, int heightPx, boolean croppedExtremeTall) {
            this.widthPx = widthPx;
            this.heightPx = heightPx;
            this.croppedExtremeTall = croppedExtremeTall;
        }
    }

    private AlbumLayoutPolicy() {
    }

    /**
     * Tính kích thước hiển thị (px) cho một ảnh đơn dựa trên chiều rộng/cao khung chat:
     * - Rộng tối đa 50% khung chat, cao tối đa 60% khung chat.
     * - Ảnh rất dài (> 1:3) cắt xem trước về 1:3.
     * - Ảnh chưa có kích thước -> mặc định 4:3.
     */
    @NonNull
    public static SizePx computeSingleImageSize(int chatWidthPx,
                                                int chatHeightPx,
                                                int mediaWidth,
                                                int mediaHeight) {
        int safeChatW = Math.max(240, chatWidthPx);
        int safeChatH = Math.max(320, chatHeightPx);
        int maxW = Math.max(120, Math.round(safeChatW * SINGLE_IMAGE_MAX_WIDTH_RATIO));
        int maxH = Math.max(160, Math.round(safeChatH * SINGLE_IMAGE_MAX_HEIGHT_RATIO));

        if (mediaWidth <= 0 || mediaHeight <= 0) {
            int defaultH = Math.min(maxH, Math.round(maxW * 0.75f));
            return new SizePx(maxW, defaultH, false);
        }

        float ratioHOverW = (float) mediaHeight / (float) mediaWidth;
        boolean extremeTall = ratioHOverW > EXTREME_TALL_ASPECT_RATIO;
        float clampedRatio = Math.min(ratioHOverW, EXTREME_TALL_ASPECT_RATIO);

        int outW = maxW;
        int outH = Math.max(1, Math.round(outW * clampedRatio));
        if (outH > maxH) {
            float scaleDown = (float) maxH / (float) outH;
            outH = maxH;
            outW = Math.max(1, Math.round(outW * scaleDown));
        }
        return new SizePx(outW, outH, extremeTall);
    }

    @NonNull
    public static AlbumLayoutType resolveAlbumLayoutType(int visibleCount,
                                                         boolean firstTwoBothLandscape) {
        if (visibleCount <= 1) {
            return AlbumLayoutType.SINGLE;
        }
        if (visibleCount == 2) {
            return firstTwoBothLandscape
                    ? AlbumLayoutType.TWO_ROWS_1_1
                    : AlbumLayoutType.TWO_COLUMNS_3_2;
        }
        if (visibleCount == 3) {
            return AlbumLayoutType.ONE_LEFT_TWO_RIGHT_1_1;
        }
        if (visibleCount == 4) {
            return AlbumLayoutType.GRID_2X2_1_1;
        }
        return AlbumLayoutType.GRID_2X2_OVERFLOW_1_1;
    }

    @NonNull
    public static SizePx computeAlbumContainerSize(int chatWidthPx,
                                                   int visibleCount,
                                                   boolean firstTwoBothLandscape) {
        int safeChatW = Math.max(240, chatWidthPx);
        int width = Math.max(160, Math.round(safeChatW * ALBUM_MAX_WIDTH_RATIO));
        AlbumLayoutType type = resolveAlbumLayoutType(visibleCount, firstTwoBothLandscape);
        int height = (type == AlbumLayoutType.TWO_COLUMNS_3_2)
                ? Math.round(width * (2f / 3f))
                : width;
        return new SizePx(width, height, false);
    }

    public static int computeOverflowExtraCount(int visibleCount) {
        return Math.max(0, visibleCount - 4);
    }
}
