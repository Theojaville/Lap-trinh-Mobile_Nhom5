package com.prosumerchat.app.call.model;

import androidx.annotation.Nullable;

/**
 * CallStatus — Vòng đời trạng thái của tài liệu /calls/{callId} trên Firestore.
 */
public final class CallStatus {

    public static final String RINGING = "RINGING";
    public static final String ACCEPTED = "ACCEPTED";
    public static final String DECLINED = "DECLINED";
    public static final String MISSED = "MISSED";
    public static final String BUSY = "BUSY";
    public static final String ENDED = "ENDED";
    public static final String FAILED = "FAILED";

    private CallStatus() {
    }

    public static boolean isValid(@Nullable String status) {
        return RINGING.equals(status)
                || ACCEPTED.equals(status)
                || DECLINED.equals(status)
                || MISSED.equals(status)
                || BUSY.equals(status)
                || ENDED.equals(status)
                || FAILED.equals(status);
    }

    public static boolean isTerminal(@Nullable String status) {
        return DECLINED.equals(status)
                || MISSED.equals(status)
                || BUSY.equals(status)
                || ENDED.equals(status)
                || FAILED.equals(status);
    }
}
