package com.prosumerchat.app.task;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.annotation.NonNull;

import com.google.firebase.database.DataSnapshot;
import com.google.firebase.database.DatabaseError;
import com.google.firebase.database.FirebaseDatabase;
import com.google.firebase.database.ValueEventListener;

/**
 * Thẻ 7 — Giờ server ước lượng (giờ máy + .info/serverTimeOffset của Realtime Database).
 * Lưu độ lệch gần nhất vào SharedPreferences để Worker chạy khi app tắt vẫn dùng được.
 */
public final class ServerClock {

    private static final String PREFS = "task_server_clock";
    private static final String KEY_OFFSET = "offset_ms";

    private static volatile ServerClock instance;

    private final SharedPreferences prefs;
    private volatile long offsetMs;
    private volatile boolean listening;

    private ServerClock(@NonNull Context appContext) {
        prefs = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        offsetMs = prefs.getLong(KEY_OFFSET, 0L);
    }

    @NonNull
    public static ServerClock getInstance(@NonNull Context context) {
        if (instance == null) {
            synchronized (ServerClock.class) {
                if (instance == null) {
                    instance = new ServerClock(context.getApplicationContext());
                }
            }
        }
        return instance;
    }

    /** Bắt đầu theo dõi độ lệch (gọi nhiều lần an toàn). */
    public void start() {
        if (listening) {
            return;
        }
        listening = true;
        try {
            FirebaseDatabase.getInstance()
                    .getReference(".info/serverTimeOffset")
                    .addValueEventListener(new ValueEventListener() {
                        @Override
                        public void onDataChange(@NonNull DataSnapshot snapshot) {
                            Long offset = snapshot.getValue(Long.class);
                            if (offset != null) {
                                offsetMs = offset;
                                prefs.edit().putLong(KEY_OFFSET, offset).apply();
                            }
                        }

                        @Override
                        public void onCancelled(@NonNull DatabaseError error) {
                        }
                    });
        } catch (Exception e) {
            listening = false;
        }
    }

    public long nowMs() {
        return TaskTimePolicy.estimateServerNow(System.currentTimeMillis(), offsetMs);
    }

    public long getOffsetMs() {
        return offsetMs;
    }
}
