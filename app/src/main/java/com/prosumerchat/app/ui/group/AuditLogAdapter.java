package com.prosumerchat.app.ui.group;

import android.content.Context;
import android.graphics.Typeface;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.StyleSpan;
import android.view.LayoutInflater;
import android.view.ViewGroup;

import androidx.annotation.DrawableRes;
import androidx.annotation.NonNull;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.ListAdapter;
import androidx.recyclerview.widget.RecyclerView;

import com.prosumerchat.app.R;
import com.prosumerchat.app.data.remote.firebase.AuditLogAction;
import com.prosumerchat.app.data.remote.firebase.AuditLogEntry;
import com.prosumerchat.app.databinding.ItemAuditLogBinding;
import com.prosumerchat.app.databinding.ItemAuditLogHeaderBinding;
import com.prosumerchat.app.util.AppLocale;
import com.prosumerchat.app.util.TimeZoneAwareDateFormatter;

import java.text.SimpleDateFormat;
import java.util.Collections;
import java.util.Date;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;

/**
 * Thẻ 4 — Danh sách Nhật ký quản trị: tiêu đề ngày + dòng (biểu tượng, câu mô tả có tên in đậm, giờ).
 */
public class AuditLogAdapter extends ListAdapter<AuditLogListBuilder.Row, RecyclerView.ViewHolder> {

    private static final DiffUtil.ItemCallback<AuditLogListBuilder.Row> DIFF =
            new DiffUtil.ItemCallback<AuditLogListBuilder.Row>() {
                @Override
                public boolean areItemsTheSame(@NonNull AuditLogListBuilder.Row a, @NonNull AuditLogListBuilder.Row b) {
                    return a.stableKey().equals(b.stableKey());
                }

                @Override
                public boolean areContentsTheSame(@NonNull AuditLogListBuilder.Row a, @NonNull AuditLogListBuilder.Row b) {
                    return a.equals(b);
                }
            };

    @NonNull
    private Map<String, String> memberNames = Collections.emptyMap();

    public AuditLogAdapter() {
        super(DIFF);
    }

    public void setMemberNames(@NonNull Map<String, String> names) {
        memberNames = names;
        notifyItemRangeChanged(0, getItemCount());
    }

    @Override
    public int getItemViewType(int position) {
        return getItem(position).type;
    }

    @NonNull
    @Override
    public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        LayoutInflater inflater = LayoutInflater.from(parent.getContext());
        if (viewType == AuditLogListBuilder.Row.TYPE_HEADER) {
            return new HeaderHolder(ItemAuditLogHeaderBinding.inflate(inflater, parent, false));
        }
        return new EntryHolder(ItemAuditLogBinding.inflate(inflater, parent, false));
    }

    @Override
    public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
        AuditLogListBuilder.Row row = getItem(position);
        if (holder instanceof HeaderHolder) {
            ((HeaderHolder) holder).bind(row.timestampMs);
        } else if (holder instanceof EntryHolder && row.entry != null) {
            ((EntryHolder) holder).bind(row.entry, memberNames);
        }
    }

    static final class HeaderHolder extends RecyclerView.ViewHolder {
        private final ItemAuditLogHeaderBinding binding;

        HeaderHolder(@NonNull ItemAuditLogHeaderBinding binding) {
            super(binding.getRoot());
            this.binding = binding;
        }

        void bind(long timestampMs) {
            Context ctx = binding.getRoot().getContext();
            long now = System.currentTimeMillis();
            TimeZone tz = TimeZone.getDefault();
            String label;
            if (timestampMs <= 0L) {
                label = ctx.getString(R.string.group_audit_today);
            } else if (TimeZoneAwareDateFormatter.isSameDay(timestampMs, now, tz)) {
                label = ctx.getString(R.string.group_audit_today);
            } else if (TimeZoneAwareDateFormatter.isYesterday(timestampMs, now, tz)) {
                label = ctx.getString(R.string.group_audit_yesterday);
            } else {
                label = TimeZoneAwareDateFormatter.formatFullDate(timestampMs, tz, Locale.getDefault());
            }
            binding.tvAuditHeader.setText(label);
        }
    }

    static final class EntryHolder extends RecyclerView.ViewHolder {
        private final ItemAuditLogBinding binding;

        EntryHolder(@NonNull ItemAuditLogBinding binding) {
            super(binding.getRoot());
            this.binding = binding;
        }

        void bind(@NonNull AuditLogEntry entry, @NonNull Map<String, String> names) {
            Context ctx = binding.getRoot().getContext();
            String formatted = AuditLogFormatter.format(entry, names, AppLocale.isVietnamese(ctx));
            binding.tvAuditText.setText(toBoldNames(formatted));
            binding.ivAuditIcon.setImageResource(iconFor(entry.getAction()));
            if (entry.getTimestampMs() > 0L) {
                SimpleDateFormat fmt = new SimpleDateFormat("HH:mm", Locale.getDefault());
                fmt.setTimeZone(TimeZone.getDefault());
                binding.tvAuditTime.setText(fmt.format(new Date(entry.getTimestampMs())));
            } else {
                binding.tvAuditTime.setText(R.string.group_audit_just_now);
            }
            binding.getRoot().setContentDescription(AuditLogFormatter.plain(formatted));
        }

        @NonNull
        private static CharSequence toBoldNames(@NonNull String formatted) {
            SpannableStringBuilder out = new SpannableStringBuilder();
            int start = -1;
            for (int i = 0; i < formatted.length(); i++) {
                char c = formatted.charAt(i);
                if (c == AuditLogFormatter.NAME_START) {
                    start = out.length();
                } else if (c == AuditLogFormatter.NAME_END) {
                    if (start >= 0 && out.length() > start) {
                        out.setSpan(new StyleSpan(Typeface.BOLD), start, out.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    }
                    start = -1;
                } else {
                    out.append(c);
                }
            }
            return out;
        }

        @DrawableRes
        private static int iconFor(@NonNull String action) {
            switch (AuditLogAction.categoryOf(action)) {
                case MEMBERS:
                    return R.drawable.ic_person_add;
                case ROLES:
                    return R.drawable.ic_checklist;
                case SETTINGS:
                    return R.drawable.ic_settings;
                case MESSAGES:
                    return AuditLogAction.MESSAGE_DELETED.equals(action)
                            ? R.drawable.ic_delete_outline
                            : R.drawable.ic_pin_outline;
                default:
                    return R.drawable.ic_edit;
            }
        }
    }
}
