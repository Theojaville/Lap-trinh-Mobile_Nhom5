package com.prosumerchat.app.ui.avatar;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * Khung ngắm cắt tròn 1:1 cố định cho AvatarCropActivity (Đợt 8).
 */
public class CropOverlayView extends View {
    private final Paint dimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint borderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF cropRect = new RectF();
    private final Path dimPath = new Path();

    public CropOverlayView(@NonNull Context context) {
        super(context);
        init();
    }

    public CropOverlayView(@NonNull Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    private void init() {
        dimPaint.setColor(Color.parseColor("#99000000"));
        dimPath.setFillType(Path.FillType.EVEN_ODD);
        borderPaint.setColor(Color.WHITE);
        borderPaint.setStyle(Paint.Style.STROKE);
        borderPaint.setStrokeWidth(4f);
    }

    @NonNull
    public RectF getCropRect() {
        float w = getWidth();
        float h = getHeight();
        float side = Math.min(w, h) * 0.78f;
        float left = (w - side) / 2f;
        float top = (h - side) / 2f;
        cropRect.set(left, top, left + side, top + side);
        return cropRect;
    }

    @Override
    protected void onDraw(@NonNull Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth();
        float h = getHeight();
        if (w <= 0f || h <= 0f) {
            return;
        }
        RectF rect = getCropRect();
        float side = rect.width();

        dimPath.reset();
        dimPath.addRect(0f, 0f, w, h, Path.Direction.CW);
        dimPath.addCircle(rect.centerX(), rect.centerY(), side / 2f, Path.Direction.CW);
        canvas.drawPath(dimPath, dimPaint);
        canvas.drawCircle(rect.centerX(), rect.centerY(), side / 2f, borderPaint);
    }
}
