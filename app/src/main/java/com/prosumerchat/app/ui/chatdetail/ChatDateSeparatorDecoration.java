package com.prosumerchat.app.ui.chatdetail;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.Rect;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.RecyclerView;

import com.prosumerchat.app.R;
import com.prosumerchat.app.data.local.room.MessageEntity;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.Locale;

/**
 * Vẽ nhãn ngày dạng pill ("Hôm nay", "Hôm qua", "dd/MM/yyyy") phía trên tin nhắn đầu tiên của
 * mỗi ngày, theo thiết kế OTTER (otter_chat_thread_*). Danh sách đảo ngược (position 0 = mới nhất)
 * nên tin "đầu ngày" là tin có ngày khác với tin ở position + 1 (cũ hơn) hoặc là tin cũ nhất.
 * Dùng {@link MessageAdapter#peekMessage(int)} để không kích hoạt tải trang Paging khi vẽ.
 */
public class ChatDateSeparatorDecoration extends RecyclerView.ItemDecoration {

    private final MessageAdapter adapter;
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF pillRect = new RectF();
    private final Rect textBounds = new Rect();
    private final Calendar calA = Calendar.getInstance();
    private final Calendar calB = Calendar.getInstance();
    private final SimpleDateFormat dateFormat = new SimpleDateFormat("dd/MM/yyyy", Locale.getDefault());
    private final String todayLabel;
    private final String yesterdayLabel;
    private final int separatorHeight;
    private final int pillHeight;
    private final int pillPaddingH;

    public ChatDateSeparatorDecoration(@NonNull Context context, @NonNull MessageAdapter adapter) {
        this.adapter = adapter;
        float density = context.getResources().getDisplayMetrics().density;
        float scaled = context.getResources().getDisplayMetrics().scaledDensity;
        separatorHeight = Math.round(40 * density);
        pillHeight = Math.round(24 * density);
        pillPaddingH = Math.round(12 * density);
        textPaint.setTextSize(12 * scaled);
        textPaint.setTypeface(Typeface.MONOSPACE);
        textPaint.setColor(ContextCompat.getColor(context, R.color.chat_timestamp_text));
        pillPaint.setColor(ContextCompat.getColor(context, R.color.otter_btn_flat_inner_bg));
        todayLabel = context.getString(R.string.chat_date_today);
        yesterdayLabel = context.getString(R.string.chat_date_yesterday);
    }

    @Override
    public void getItemOffsets(@NonNull Rect outRect, @NonNull View view,
                               @NonNull RecyclerView parent, @NonNull RecyclerView.State state) {
        int position = parent.getChildAdapterPosition(view);
        if (needsSeparator(position)) {
            outRect.top = separatorHeight;
        }
    }

    @Override
    public void onDraw(@NonNull Canvas canvas, @NonNull RecyclerView parent,
                       @NonNull RecyclerView.State state) {
        float centerX = parent.getWidth() / 2f;
        for (int i = 0; i < parent.getChildCount(); i++) {
            View child = parent.getChildAt(i);
            int position = parent.getChildAdapterPosition(child);
            if (!needsSeparator(position)) {
                continue;
            }
            MessageEntity message = adapter.peekMessage(position);
            if (message == null) {
                continue;
            }
            String label = buildLabel(message.getTimestamp());
            textPaint.getTextBounds(label, 0, label.length(), textBounds);
            float pillWidth = textPaint.measureText(label) + pillPaddingH * 2f;
            float centerY = child.getTop() + child.getTranslationY() - separatorHeight / 2f;
            pillRect.set(centerX - pillWidth / 2f, centerY - pillHeight / 2f,
                    centerX + pillWidth / 2f, centerY + pillHeight / 2f);
            canvas.drawRoundRect(pillRect, pillHeight / 2f, pillHeight / 2f, pillPaint);
            canvas.drawText(label, centerX - textPaint.measureText(label) / 2f,
                    centerY - textBounds.exactCenterY(), textPaint);
        }
    }

    private boolean needsSeparator(int position) {
        if (position == RecyclerView.NO_POSITION || position >= adapter.getItemCount()) {
            return false;
        }
        MessageEntity current = adapter.peekMessage(position);
        if (current == null) {
            return false;
        }
        if (position + 1 >= adapter.getItemCount()) {
            return true;
        }
        MessageEntity older = adapter.peekMessage(position + 1);
        return older == null || !isSameDay(current.getTimestamp(), older.getTimestamp());
    }

    private boolean isSameDay(long a, long b) {
        calA.setTimeInMillis(a);
        calB.setTimeInMillis(b);
        return calA.get(Calendar.YEAR) == calB.get(Calendar.YEAR)
                && calA.get(Calendar.DAY_OF_YEAR) == calB.get(Calendar.DAY_OF_YEAR);
    }

    @NonNull
    private String buildLabel(long timestamp) {
        long now = System.currentTimeMillis();
        if (isSameDay(timestamp, now)) {
            return todayLabel;
        }
        if (isSameDay(timestamp, now - 24L * 60 * 60 * 1000)) {
            return yesterdayLabel;
        }
        return dateFormat.format(new Date(timestamp));
    }
}
