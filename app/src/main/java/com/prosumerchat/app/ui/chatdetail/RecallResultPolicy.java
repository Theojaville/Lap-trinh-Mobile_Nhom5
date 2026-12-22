package com.prosumerchat.app.ui.chatdetail;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.firebase.firestore.FirebaseFirestoreException;

import java.io.IOException;
import java.util.concurrent.TimeoutException;

/**
 * RecallResultPolicy — Phân loại kết quả lỗi khi thu hồi tin nhắn (thuần Java)
 * để quyết định thông báo hiển thị cho người dùng.
 */
public final class RecallResultPolicy {

    public enum Outcome {
        SUCCESS,
        NO_NETWORK,
        TIMEOUT,
        DENIED
    }

    private RecallResultPolicy() {
    }

    @NonNull
    public static Outcome classify(@Nullable Throwable error) {
        if (error == null) {
            return Outcome.SUCCESS;
        }
        Throwable cur = error;
        int depth = 0;
        while (cur != null && depth < 12) {
            if (cur instanceof TimeoutException) {
                return Outcome.TIMEOUT;
            }
            if (cur instanceof IOException) {
                return Outcome.NO_NETWORK;
            }
            if (cur instanceof FirebaseFirestoreException) {
                FirebaseFirestoreException.Code code = ((FirebaseFirestoreException) cur).getCode();
                return classifyFirestoreCodeName(code != null ? code.name() : null);
            }
            cur = cur.getCause();
            depth++;
        }
        return Outcome.DENIED;
    }

    @NonNull
    public static Outcome classifyFirestoreCodeName(@Nullable String codeName) {
        if (codeName == null) {
            return Outcome.DENIED;
        }
        switch (codeName) {
            case "UNAVAILABLE":
                return Outcome.NO_NETWORK;
            case "DEADLINE_EXCEEDED":
                return Outcome.TIMEOUT;
            default:
                return Outcome.DENIED;
        }
    }
}
