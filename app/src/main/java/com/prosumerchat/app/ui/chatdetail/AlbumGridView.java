package com.prosumerchat.app.ui.chatdetail;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.text.TextUtils;
import android.util.AttributeSet;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.bumptech.glide.Glide;
import com.bumptech.glide.load.engine.DiskCacheStrategy;
import com.prosumerchat.app.R;
import com.prosumerchat.app.data.local.room.MessageEntity;
import com.prosumerchat.app.media.image.ImageCompressor;

import java.io.File;
import java.util.List;

/**
 * AlbumGridView — Hiển thị cụm 2–10 ảnh trong khung chat (Đợt 10) với khe 3dp,
 * hỗ trợ bố cục 2 cột (3:2), 2 hàng (1:1), 1 trái + 2 phải, lưới 2x2 và ô "+N".
 */
public class AlbumGridView extends FrameLayout {

    public interface OnTileInteractionListener {
        void onTileClick(@NonNull MessageEntity item);

        void onTileLongClick(@NonNull MessageEntity item, @NonNull android.view.View anchor);

        void onTileRetry(@NonNull MessageEntity item);
    }

    public AlbumGridView(@NonNull Context context) {
        super(context);
    }

    public AlbumGridView(@NonNull Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
    }

    public void bindAlbum(@NonNull List<MessageEntity> items,
                          int containerWidthPx,
                          @Nullable OnTileInteractionListener listener) {
        removeAllViews();
        int count = items.size();
        if (count < 2) {
            return;
        }
        boolean firstTwoLandscape = items.get(0).getMediaWidth() > items.get(0).getMediaHeight()
                && items.get(1).getMediaWidth() > items.get(1).getMediaHeight()
                && items.get(0).getMediaWidth() > 0
                && items.get(1).getMediaWidth() > 0;

        AlbumLayoutPolicy.AlbumLayoutType layoutType =
                AlbumLayoutPolicy.resolveAlbumLayoutType(count, firstTwoLandscape);
        AlbumLayoutPolicy.SizePx size =
                AlbumLayoutPolicy.computeAlbumContainerSize(containerWidthPx, count, firstTwoLandscape);

        ViewGroup.LayoutParams rootLp = getLayoutParams();
        if (rootLp != null) {
            rootLp.width = size.widthPx;
            rootLp.height = size.heightPx;
            setLayoutParams(rootLp);
        }

        int gap = Math.round(3f * getResources().getDisplayMetrics().density);
        int w = size.widthPx;
        int h = size.heightPx;
        int visibleTiles = Math.min(count, 4);
        int overflow = AlbumLayoutPolicy.computeOverflowExtraCount(count);

        for (int i = 0; i < visibleTiles; i++) {
            MessageEntity item = items.get(i);
            int[] rect = computeTileRect(layoutType, i, w, h, gap);
            FrameLayout tile = new FrameLayout(getContext());
            LayoutParams lp = new LayoutParams(rect[2], rect[3]);
            lp.leftMargin = rect[0];
            lp.topMargin = rect[1];
            tile.setLayoutParams(lp);

            ImageView iv = new ImageView(getContext());
            iv.setLayoutParams(new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            loadTileImage(iv, item);
            tile.addView(iv);

            if ("FAILED".equals(item.getStatus())) {
                TextView retryBadge = new TextView(getContext());
                retryBadge.setLayoutParams(new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
                retryBadge.setBackgroundColor(Color.parseColor("#88000000"));
                retryBadge.setGravity(Gravity.CENTER);
                retryBadge.setText("!");
                retryBadge.setTextColor(Color.WHITE);
                retryBadge.setTextSize(22f);
                tile.addView(retryBadge);
            } else if (i == 3 && overflow > 0) {
                TextView overlay = new TextView(getContext());
                overlay.setLayoutParams(new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
                overlay.setBackgroundColor(Color.parseColor("#88000000"));
                overlay.setGravity(Gravity.CENTER);
                overlay.setText("+" + overflow);
                overlay.setTextColor(Color.WHITE);
                overlay.setTextSize(22f);
                overlay.setTypeface(null, android.graphics.Typeface.BOLD);
                tile.addView(overlay);
            }

            if (listener != null) {
                tile.setOnClickListener(v -> {
                    if ("FAILED".equals(item.getStatus())) {
                        listener.onTileRetry(item);
                    } else {
                        listener.onTileClick(item);
                    }
                });
                tile.setOnLongClickListener(v -> {
                    listener.onTileLongClick(item, v);
                    return true;
                });
            }
            addView(tile);
        }
    }

    private static int[] computeTileRect(@NonNull AlbumLayoutPolicy.AlbumLayoutType type,
                                         int index,
                                         int w,
                                         int h,
                                         int gap) {
        int halfW = (w - gap) / 2;
        int halfH = (h - gap) / 2;
        switch (type) {
            case TWO_COLUMNS_3_2:
                return index == 0
                        ? new int[]{0, 0, halfW, h}
                        : new int[]{halfW + gap, 0, w - (halfW + gap), h};
            case TWO_ROWS_1_1:
                return index == 0
                        ? new int[]{0, 0, w, halfH}
                        : new int[]{0, halfH + gap, w, h - (halfH + gap)};
            case ONE_LEFT_TWO_RIGHT_1_1: {
                int leftW = Math.round((w - gap) * (2f / 3f));
                int rightW = w - gap - leftW;
                if (index == 0) {
                    return new int[]{0, 0, leftW, h};
                } else if (index == 1) {
                    return new int[]{leftW + gap, 0, rightW, halfH};
                } else {
                    return new int[]{leftW + gap, halfH + gap, rightW, h - (halfH + gap)};
                }
            }
            case GRID_2X2_1_1:
            case GRID_2X2_OVERFLOW_1_1:
            default: {
                int col = index % 2;
                int row = index / 2;
                int x = col == 0 ? 0 : halfW + gap;
                int y = row == 0 ? 0 : halfH + gap;
                int tw = col == 0 ? halfW : (w - x);
                int th = row == 0 ? halfH : (h - y);
                return new int[]{x, y, tw, th};
            }
        }
    }

    private static void loadTileImage(@NonNull ImageView iv, @NonNull MessageEntity message) {
        Context ctx = iv.getContext();
        Bitmap microThumb = ImageCompressor.decodeMicroThumbnail(message.getThumbnailBase64());
        Drawable placeholder = microThumb != null
                ? new BitmapDrawable(ctx.getResources(), microThumb)
                : null;
        Object model = null;
        if (!TextUtils.isEmpty(message.getLocalCachePath())
                && new File(message.getLocalCachePath()).exists()) {
            model = new File(message.getLocalCachePath());
        } else if (!TextUtils.isEmpty(message.getMediaUrl())) {
            model = message.getMediaUrl();
        }
        if (model != null) {
            Glide.with(ctx)
                    .load(model)
                    .placeholder(placeholder)
                    .error(R.drawable.ic_image)
                    .diskCacheStrategy(DiskCacheStrategy.ALL)
                    .centerCrop()
                    .into(iv);
        } else if (placeholder != null) {
            iv.setImageDrawable(placeholder);
        } else {
            iv.setImageResource(R.drawable.ic_image);
        }
    }
}
