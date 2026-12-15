package com.prosumerchat.app.ui.common;

import android.content.Context;
import android.util.AttributeSet;
import android.view.KeyEvent;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.android.material.textfield.TextInputEditText;

/**
 * TextInputEditText with Vietnamese external/hardware keyboard support (Unicode + Telex).
 */
public class OtterTextInputEditText extends TextInputEditText {

    public OtterTextInputEditText(@NonNull Context context) {
        super(context);
    }

    public OtterTextInputEditText(@NonNull Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
    }

    public OtterTextInputEditText(@NonNull Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
    }

    @Override
    public boolean onKeyMultiple(int keyCode, int repeatCount, @Nullable KeyEvent event) {
        if (ExternalVietnameseKeyHelper.handleKeyMultiple(this, keyCode, event)) {
            return true;
        }
        return super.onKeyMultiple(keyCode, repeatCount, event);
    }

    @Override
    public boolean onKeyDown(int keyCode, @Nullable KeyEvent event) {
        if (ExternalVietnameseKeyHelper.handleKeyDown(this, event)) {
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }
}
