package com.prosumerchat.app.ui.common;

import android.text.Editable;
import android.text.InputType;
import android.view.InputDevice;
import android.view.KeyCharacterMap;
import android.view.KeyEvent;
import android.view.inputmethod.BaseInputConnection;
import android.widget.EditText;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * Shared external/hardware keyboard Vietnamese input handler for both
 * {@link OtterEditText} and {@link OtterTextInputEditText}.
 */
public final class ExternalVietnameseKeyHelper {

    private ExternalVietnameseKeyHelper() {
    }

    public static boolean handleKeyMultiple(@NonNull EditText editText,
                                            int keyCode,
                                            @Nullable KeyEvent event) {
        if (event != null && keyCode == KeyEvent.KEYCODE_UNKNOWN) {
            String chars = event.getCharacters();
            if (chars != null && !chars.isEmpty()) {
                insertTextAtSelection(editText, chars);
                return true;
            }
        }
        return false;
    }

    public static boolean handleKeyDown(@NonNull EditText editText, @Nullable KeyEvent event) {
        if (event == null || event.getAction() != KeyEvent.ACTION_DOWN) {
            return false;
        }
        if (event.isCtrlPressed() || event.isAltPressed() || event.isMetaPressed()) {
            return false;
        }
        if (event.getDeviceId() == KeyCharacterMap.VIRTUAL_KEYBOARD) {
            return false;
        }
        if ((event.getSource() & InputDevice.SOURCE_KEYBOARD) == 0) {
            return false;
        }

        // 1. Direct non-ASCII Unicode character from external IME (UniKey / EVKey / macOS / scrcpy)
        int unicodeChar = event.getUnicodeChar();
        if (unicodeChar > 127 && (unicodeChar & KeyCharacterMap.COMBINING_ACCENT) == 0) {
            insertTextAtSelection(editText, new String(Character.toChars(unicodeChar)));
            return true;
        }

        // 2. Raw ASCII letter from hardware keyboard -> Vietnamese Telex composition
        if (!isVietnameseTelexAllowed(editText.getInputType())) {
            return false;
        }
        Editable editable = editText.getText();
        if (editable == null) {
            return false;
        }
        if (BaseInputConnection.getComposingSpanStart(editable) != -1) {
            return false;
        }
        if (unicodeChar < 'A' || (unicodeChar > 'Z' && unicodeChar < 'a') || unicodeChar > 'z') {
            return false;
        }

        int selStart = editText.getSelectionStart();
        int selEnd = editText.getSelectionEnd();
        if (selStart < 0 || selEnd < 0 || selStart != selEnd) {
            return false;
        }

        int wordStart = selStart;
        while (wordStart > 0 && Character.isLetter(editable.charAt(wordStart - 1))) {
            wordStart--;
        }
        String currentWord = editable.subSequence(wordStart, selStart).toString();
        String transformed = VietnameseTelexEngine.processKey(currentWord, (char) unicodeChar);
        if (transformed == null) {
            return false;
        }

        editable.replace(wordStart, selStart, transformed);
        editText.setSelection(wordStart + transformed.length());
        return true;
    }

    private static boolean isVietnameseTelexAllowed(int inputType) {
        int klass = inputType & InputType.TYPE_MASK_CLASS;
        if (klass != InputType.TYPE_CLASS_TEXT) {
            return false;
        }
        int variation = inputType & InputType.TYPE_MASK_VARIATION;
        if (variation == InputType.TYPE_TEXT_VARIATION_PASSWORD
                || variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
                || variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD
                || variation == InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS
                || variation == InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS
                || variation == InputType.TYPE_TEXT_VARIATION_URI) {
            return false;
        }
        return (inputType & InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS) == 0;
    }

    private static void insertTextAtSelection(@NonNull EditText editText, @NonNull String text) {
        Editable editable = editText.getText();
        if (editable == null) {
            editText.setText(text);
            editText.setSelection(text.length());
            return;
        }
        int start = Math.max(0, editText.getSelectionStart());
        int end = Math.max(0, editText.getSelectionEnd());
        int min = Math.min(start, end);
        int max = Math.max(start, end);
        editable.replace(min, max, text);
        editText.setSelection(min + text.length());
    }
}
