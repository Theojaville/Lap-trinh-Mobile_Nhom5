package com.prosumerchat.app.ui.chat;

import android.content.Context;
import android.util.AttributeSet;
import android.view.MotionEvent;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.android.material.button.MaterialButton;

/**
 * Nút Micro hỗ trợ đầy đủ 3 cử chỉ theo SRS FR-05.03:
 * - Nhấn giữ: Bắt đầu ghi âm AAC (.m4a).
 * - Vuốt sang trái (> 120px): Hủy ghi âm.
 * - Vuốt lên trên (> 120px): Khóa rảnh tay (Locked mode) để tiếp tục ghi không cần giữ tay.
 * - Thả tay: Dừng ghi và gửi ngay.
 */
public class VoiceRecordControlView extends MaterialButton {
    public interface GestureListener {
        void onStartRecordRequested();

        void onLockRecordRequested();

        void onCancelRecordRequested();

        void onStopAndSendRequested();
    }

    private static final float GESTURE_THRESHOLD_PX = 120f;

    private GestureListener gestureListener;
    private float downX;
    private float downY;
    private boolean activeGesture;
    private boolean lockedOrCancelled;

    public VoiceRecordControlView(@NonNull Context context) {
        super(context);
    }

    public VoiceRecordControlView(@NonNull Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
    }

    public void setGestureListener(@Nullable GestureListener listener) {
        this.gestureListener = listener;
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (gestureListener == null) {
            return super.onTouchEvent(event);
        }
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = event.getRawX();
                downY = event.getRawY();
                activeGesture = true;
                lockedOrCancelled = false;
                setPressed(true);
                gestureListener.onStartRecordRequested();
                return true;

            case MotionEvent.ACTION_MOVE:
                if (!activeGesture || lockedOrCancelled) {
                    return true;
                }
                float dx = event.getRawX() - downX;
                float dy = event.getRawY() - downY;
                if (dx < -GESTURE_THRESHOLD_PX) {
                    lockedOrCancelled = true;
                    setPressed(false);
                    gestureListener.onCancelRecordRequested();
                } else if (dy < -GESTURE_THRESHOLD_PX) {
                    lockedOrCancelled = true;
                    setPressed(false);
                    gestureListener.onLockRecordRequested();
                }
                return true;

            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                setPressed(false);
                if (activeGesture && !lockedOrCancelled) {
                    gestureListener.onStopAndSendRequested();
                }
                activeGesture = false;
                return true;

            default:
                return super.onTouchEvent(event);
        }
    }
}
