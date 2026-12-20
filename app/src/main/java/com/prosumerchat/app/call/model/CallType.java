package com.prosumerchat.app.call.model;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * CallType — Loại cuộc gọi 1-1 được hỗ trợ bởi Agora RTC.
 */
public final class CallType {

    public static final String VOICE = "VOICE";
    public static final String VIDEO = "VIDEO";

    private CallType() {
    }

    public static boolean isValid(@Nullable String type) {
        return VOICE.equals(type) || VIDEO.equals(type);
    }

    @NonNull
    public static String normalize(@Nullable String type) {
        return VIDEO.equals(type) ? VIDEO : VOICE;
    }
}
