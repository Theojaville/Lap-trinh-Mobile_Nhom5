package com.prosumerchat.app.ui.avatar;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * Khung ngắm cắt vuông 1:1 (kèm vòng tròn preview Avatar) cho AvatarCropActivity.
 */
public class CropOverlayView extends View {
    private final Paint dimPaint = new Paint();
    private final Paint borderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF cropRect = new RectF();

    public CropOverlayView(@NonNull Context context) {
        super(context);
        init();
    }

    public CropOverlayView(@NonNull Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    private void init() {
        dimPaint.setColor(Color.parseColor("#88000000"));
        borderPaint.setColor(Color.WHITE);
        borderPaint.setStyle(Paint.Style.STROKE);
        borderPaint.setStrokeWidth(4f);
    }

    @NonNull
    public RectF getCropRect() {
        return cropRect;
    }

    @Override
    protected void onDraw(@NonNull Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth();
        float h = getHeight();
        float side = Math.min(w, h) * 0.78f;
        float left = (w - side) / 2f;
        float top = (h - side) / 2f;
        cropRect.set(left, top, left + side, top + side);

        // Vẽ vùng tối 4 cạnh ngoài ô cắt vuông
        canvas.drawRect(0, 0, w, top, dimPaint);
        canvas.drawRect(0, top + side, w, h, dimPaint);
        canvas.drawRect(0, top, left, top + side, dimPaint);
        canvas.drawRect(left + side, top, w, top + side, dimPaint);

        canvas.drawRect(cropRect, borderPaint);
        canvas.drawCircle(cropRect.centerX(), cropRect.centerY(), side / 2f, borderPaint);
    }
}
