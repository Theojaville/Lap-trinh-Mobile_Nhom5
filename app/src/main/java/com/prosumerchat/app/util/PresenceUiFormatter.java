package com.prosumerchat.app.util;

import android.content.Context;
import android.text.format.DateUtils;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.prosumerchat.app.R;
import com.prosumerchat.app.data.remote.firebase.PresenceModel;

/**
 * PresenceUiFormatter — Chuẩn hóa định dạng văn bản trạng thái Online / Hoạt động gần đây
 * dùng chung cho PublicProfileActivity, FriendAdapter và ChatDetailFragment (FR-02.04).
 */
public final class PresenceUiFormatter {

    private PresenceUiFormatter() {
        // Utility class
    }

    /**
     * Trả về chuỗi hiển thị trạng thái hiện diện nhất quán trên toàn ứng dụng:
     * - Online: R.string.presence_online ("Đang hoạt động" / "Online")
     * - Offline có lastSeen > 0: R.string.presence_last_seen ("Hoạt động X phút trước")
     * - Không có dữ liệu: null
     */
    @Nullable
    public static String formatPresenceText(@NonNull Context context, @Nullable PresenceModel presence) {
        if (presence == null) {
            return null;
        }
        if (presence.isOnline()) {
            return context.getString(R.string.presence_online);
        }
        if (presence.getLastSeen() > 0L) {
            CharSequence relativeTime = DateUtils.getRelativeTimeSpanString(
                    presence.getLastSeen(),
                    System.currentTimeMillis(),
                    DateUtils.MINUTE_IN_MILLIS,
                    DateUtils.FORMAT_ABBREV_RELATIVE
            );
            return context.getString(R.string.presence_last_seen, relativeTime);
        }
        return null;
    }
}
