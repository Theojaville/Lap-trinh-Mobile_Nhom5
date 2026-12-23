package com.prosumerchat.app.ui.widget;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;

import com.prosumerchat.app.R;

/**
 * Custom View vẽ biểu đồ sóng âm (Audio Waveform) và hỗ trợ chạm/kéo tua vị trí phát (FR-05.03).
 */
public class WaveformView extends View {
    public interface OnSeekListener {
        void onSeek(float fraction);
    }

    private final Paint activePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint inactivePaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private int[] bars = new int[]{25, 45, 70, 35, 85, 60, 40, 90, 50, 30, 65, 80, 45, 55, 75, 35};
    private float progressFraction = 0f;
    private OnSeekListener seekListener;

    public WaveformView(@NonNull Context context) {
        super(context);
        init(context);
    }

    public WaveformView(@NonNull Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        init(context);
    }

    public WaveformView(@NonNull Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init(context);
    }

    private void init(@NonNull Context context) {
        activePaint.setColor(ContextCompat.getColor(context, R.color.md_theme_primary));
        activePaint.setStrokeCap(Paint.Cap.ROUND);
        inactivePaint.setColor(ContextCompat.getColor(context, R.color.md_theme_surfaceVariant));
        inactivePaint.setStrokeCap(Paint.Cap.ROUND);
    }

    public void setBars(@Nullable int[] bars) {
        if (bars != null && bars.length > 0) {
            this.bars = bars;
            invalidate();
        }
    }

    public void setProgressFraction(float fraction) {
        this.progressFraction = Math.max(0f, Math.min(1f, fraction));
        invalidate();
    }

    public void setOnSeekListener(@Nullable OnSeekListener listener) {
        this.seekListener = listener;
        if (listener == null) {
            dragging = false; // mất listener giữa cử chỉ thì không nhận được ACTION_UP
        }
    }

    @Override
    protected void onDraw(@NonNull Canvas canvas) {
        super.onDraw(canvas);
        if (bars == null || bars.length == 0) {
            return;
        }
        int width = getWidth() - getPaddingLeft() - getPaddingRight();
        int height = getHeight() - getPaddingTop() - getPaddingBottom();
        if (width <= 0 || height <= 0) {
            return;
        }

        float stepX = (float) width / bars.length;
        float barWidth = Math.max(4f, stepX * 0.55f);
        activePaint.setStrokeWidth(barWidth);
        inactivePaint.setStrokeWidth(barWidth);

        float centerY = getPaddingTop() + height / 2f;
        int activeCount = Math.round(bars.length * progressFraction);

        for (int i = 0; i < bars.length; i++) {
            float x = getPaddingLeft() + i * stepX + stepX / 2f;
            float ampRatio = Math.max(0.12f, Math.min(1f, bars[i] / 100f));
            float halfBar = (height * 0.44f) * ampRatio;
            Paint p = (i < activeCount) ? activePaint : inactivePaint;
            canvas.drawLine(x, centerY - halfBar, x, centerY + halfBar, p);
        }
    }

    /** Đổi màu phần đã phát / chưa phát (ví dụ bong bóng gửi đi nền xanh dùng màu trắng). */
    public void setBarColors(int activeColor, int inactiveColor) {
        if (activePaint.getColor() != activeColor || inactivePaint.getColor() != inactiveColor) {
            activePaint.setColor(activeColor);
            inactivePaint.setColor(inactiveColor);
            invalidate();
        }
    }

    /** Đang kéo tay trên dải sóng: bỏ qua cập nhật tiến độ từ trình phát để không giật. */
    public boolean isDragging() {
        return dragging;
    }

    private boolean dragging;
    private float progressBeforeDrag;

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (seekListener == null || getWidth() <= 0) {
            return super.onTouchEvent(event);
        }
        float fraction = com.prosumerchat.app.media.voice.WaveformCodec.touchFraction(
                event.getX(), getPaddingLeft(), getWidth(), getPaddingRight());
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                dragging = true;
                progressBeforeDrag = progressFraction;
                // Giữ cử chỉ cho dải sóng để kéo ngang không bị danh sách cuộn cướp mất.
                if (getParent() != null) {
                    getParent().requestDisallowInterceptTouchEvent(true);
                }
                setProgressFraction(fraction);
                return true;
            case MotionEvent.ACTION_MOVE:
                setProgressFraction(fraction);
                return true;
            case MotionEvent.ACTION_UP:
                dragging = false;
                setProgressFraction(fraction);
                performClick();
                seekListener.onSeek(fraction);
                return true;
            case MotionEvent.ACTION_CANCEL:
                dragging = false;
                setProgressFraction(progressBeforeDrag);
                return true;
            default:
                return super.onTouchEvent(event);
        }
    }

    @Override
    public boolean performClick() {
        return super.performClick();
    }
}
