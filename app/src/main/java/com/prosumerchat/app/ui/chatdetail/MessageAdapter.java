package com.prosumerchat.app.ui.chatdetail;

import android.content.Context;
import android.content.res.ColorStateList;
import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.widget.ImageViewCompat;
import androidx.paging.PagingDataAdapter;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.color.MaterialColors;
import com.prosumerchat.app.R;
import com.prosumerchat.app.data.local.room.MessageEntity;
import com.prosumerchat.app.databinding.ItemMessageReceivedBinding;
import com.prosumerchat.app.databinding.ItemMessageSentBinding;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * MessageAdapter — PagingDataAdapter tối ưu hiệu năng cuộn >= 55 FPS (NFR-01, FR-03.02 / FR-03.03).
 *
 * Tối ưu Tuần 4:
 * - Loại bỏ notifyDataSetChanged(); cập nhật chế độ nhóm qua payload cục bộ PAYLOAD_GROUP_MODE.
 * - Dùng ThreadLocal<SimpleDateFormat> + tái sử dụng Date/Calendar để tránh cấp phát rác khi cuộn nhanh.
 * - Cache ColorStateList trạng thái ngay trong ViewHolder constructor.
 */
public class MessageAdapter extends PagingDataAdapter<MessageEntity, RecyclerView.ViewHolder> {

    public interface OnMessageRetryListener {
        void onRetryMessage(@NonNull MessageEntity message);
    }

    private static final int VIEW_TYPE_SENT = 1;
    private static final int VIEW_TYPE_RECEIVED = 2;
    private static final String PAYLOAD_GROUP_MODE = "payload_group_mode";

    private static final ThreadLocal<SimpleDateFormat> TIME_FORMAT_TODAY =
            ThreadLocal.withInitial(() -> new SimpleDateFormat("HH:mm", Locale.getDefault()));
    private static final ThreadLocal<SimpleDateFormat> TIME_FORMAT_OLDER =
            ThreadLocal.withInitial(() -> new SimpleDateFormat("dd/MM HH:mm", Locale.getDefault()));
    private static final ThreadLocal<Calendar> CALENDAR_CACHE =
            ThreadLocal.withInitial(Calendar::getInstance);

    private final String currentUserId;
    @Nullable
    private final OnMessageRetryListener retryListener;
    private boolean isGroupChat = false;

    public MessageAdapter(@NonNull String currentUserId,
                          @Nullable OnMessageRetryListener retryListener) {
        super(DIFF_CALLBACK);
        this.currentUserId = currentUserId;
        this.retryListener = retryListener;
    }

    public void setGroupChat(boolean groupChat) {
        if (this.isGroupChat != groupChat) {
            this.isGroupChat = groupChat;
            int count = getItemCount();
            if (count > 0) {
                notifyItemRangeChanged(0, count, PAYLOAD_GROUP_MODE);
            }
        }
    }

    private static final DiffUtil.ItemCallback<MessageEntity> DIFF_CALLBACK =
            new DiffUtil.ItemCallback<>() {
                @Override
                public boolean areItemsTheSame(@NonNull MessageEntity oldItem,
                                               @NonNull MessageEntity newItem) {
                    return oldItem.getMessageId().equals(newItem.getMessageId());
                }

                @Override
                public boolean areContentsTheSame(@NonNull MessageEntity oldItem,
                                                  @NonNull MessageEntity newItem) {
                    return Objects.equals(oldItem.getContent(), newItem.getContent())
                            && oldItem.getTimestamp() == newItem.getTimestamp()
                            && Objects.equals(oldItem.getStatus(), newItem.getStatus())
                            && oldItem.getLocalSeq() == newItem.getLocalSeq()
                            && oldItem.getRetryCount() == newItem.getRetryCount()
                            && Objects.equals(oldItem.getSenderId(), newItem.getSenderId())
                            && Objects.equals(oldItem.getSenderName(), newItem.getSenderName());
                }
            };

    @Override
    public int getItemViewType(int position) {
        MessageEntity item = getItem(position);
        if (item != null && Objects.equals(item.getSenderId(), currentUserId)) {
            return VIEW_TYPE_SENT;
        }
        return VIEW_TYPE_RECEIVED;
    }

    @NonNull
    @Override
    public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        LayoutInflater inflater = LayoutInflater.from(parent.getContext());
        if (viewType == VIEW_TYPE_SENT) {
            ItemMessageSentBinding binding = ItemMessageSentBinding.inflate(inflater, parent, false);
            return new SentMessageViewHolder(binding);
        } else {
            ItemMessageReceivedBinding binding = ItemMessageReceivedBinding.inflate(inflater, parent, false);
            return new ReceivedMessageViewHolder(binding);
        }
    }

    @Override
    public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder,
                                 int position,
                                 @NonNull List<Object> payloads) {
        if (!payloads.isEmpty() && payloads.contains(PAYLOAD_GROUP_MODE)) {
            MessageEntity message = getItem(position);
            if (message != null && holder instanceof ReceivedMessageViewHolder) {
                ((ReceivedMessageViewHolder) holder).bindSenderName(message, isGroupChat);
                return;
            }
        }
        onBindViewHolder(holder, position);
    }

    @Override
    public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
        MessageEntity message = getItem(position);
        if (message == null) {
            return;
        }
        if (holder instanceof SentMessageViewHolder) {
            ((SentMessageViewHolder) holder).bind(message, retryListener);
        } else if (holder instanceof ReceivedMessageViewHolder) {
            ((ReceivedMessageViewHolder) holder).bind(message, isGroupChat);
        }
    }

    static class SentMessageViewHolder extends RecyclerView.ViewHolder {

        private final ItemMessageSentBinding binding;
        private final ColorStateList defaultTintList;
        private final ColorStateList seenTintList;
        private final ColorStateList errorTintList;
        private final Date reusableDate = new Date();

        SentMessageViewHolder(@NonNull ItemMessageSentBinding binding) {
            super(binding.getRoot());
            this.binding = binding;
            this.defaultTintList = ColorStateList.valueOf(MaterialColors.getColor(
                    binding.ivMessageStatus,
                    com.google.android.material.R.attr.colorOnSurfaceVariant
            ));
            this.seenTintList = ColorStateList.valueOf(MaterialColors.getColor(
                    binding.ivMessageStatus,
                    androidx.appcompat.R.attr.colorPrimary
            ));
            this.errorTintList = ColorStateList.valueOf(MaterialColors.getColor(
                    binding.ivMessageStatus,
                    androidx.appcompat.R.attr.colorError
            ));
        }

        void bind(@NonNull MessageEntity message, @Nullable OnMessageRetryListener retryListener) {
            binding.tvMessageContent.setText(message.getContent());
            binding.tvMessageTime.setText(formatMessageTime(message.getTimestamp(), reusableDate));
            bindStatus(message.getStatus());

            if ("FAILED".equals(message.getStatus()) && retryListener != null) {
                binding.layoutBubble.setOnClickListener(v -> retryListener.onRetryMessage(message));
            } else {
                binding.layoutBubble.setOnClickListener(null);
                binding.layoutBubble.setClickable(false);
            }
        }

        private void bindStatus(String status) {
            Context context = binding.getRoot().getContext();
            if ("PENDING".equals(status) || "SENDING".equals(status) || "UPLOADING".equals(status)) {
                binding.ivMessageStatus.setImageResource(R.drawable.ic_msg_sending);
                ImageViewCompat.setImageTintList(binding.ivMessageStatus, defaultTintList);
                binding.ivMessageStatus.setContentDescription(context.getString(R.string.msg_status_sending));
            } else if ("DELIVERED".equals(status)) {
                binding.ivMessageStatus.setImageResource(R.drawable.ic_msg_delivered);
                ImageViewCompat.setImageTintList(binding.ivMessageStatus, defaultTintList);
                binding.ivMessageStatus.setContentDescription(context.getString(R.string.msg_status_delivered));
            } else if ("SEEN".equals(status)) {
                binding.ivMessageStatus.setImageResource(R.drawable.ic_msg_delivered);
                ImageViewCompat.setImageTintList(binding.ivMessageStatus, seenTintList);
                binding.ivMessageStatus.setContentDescription(context.getString(R.string.msg_status_seen));
            } else if ("FAILED".equals(status)) {
                binding.ivMessageStatus.setImageResource(R.drawable.ic_msg_failed);
                ImageViewCompat.setImageTintList(binding.ivMessageStatus, errorTintList);
                binding.ivMessageStatus.setContentDescription(context.getString(R.string.msg_status_failed));
            } else {
                binding.ivMessageStatus.setImageResource(R.drawable.ic_msg_sent);
                ImageViewCompat.setImageTintList(binding.ivMessageStatus, defaultTintList);
                binding.ivMessageStatus.setContentDescription(context.getString(R.string.msg_status_sent));
            }
        }
    }

    static class ReceivedMessageViewHolder extends RecyclerView.ViewHolder {

        private final ItemMessageReceivedBinding binding;
        private final Date reusableDate = new Date();

        ReceivedMessageViewHolder(@NonNull ItemMessageReceivedBinding binding) {
            super(binding.getRoot());
            this.binding = binding;
        }

        void bind(@NonNull MessageEntity message, boolean isGroupChat) {
            bindSenderName(message, isGroupChat);
            binding.tvMessageContent.setText(message.getContent());
            binding.tvMessageTime.setText(formatMessageTime(message.getTimestamp(), reusableDate));
        }

        void bindSenderName(@NonNull MessageEntity message, boolean isGroupChat) {
            if (isGroupChat && !TextUtils.isEmpty(message.getSenderName())) {
                binding.tvSenderName.setVisibility(View.VISIBLE);
                binding.tvSenderName.setText(message.getSenderName());
            } else {
                binding.tvSenderName.setVisibility(View.GONE);
            }
        }
    }

    private static String formatMessageTime(long timestamp, @NonNull Date reusableDate) {
        if (timestamp <= 0L) {
            return "";
        }
        reusableDate.setTime(timestamp);
        if (isTodayFast(timestamp)) {
            SimpleDateFormat fmt = TIME_FORMAT_TODAY.get();
            return fmt != null ? fmt.format(reusableDate) : "";
        }
        SimpleDateFormat fmt = TIME_FORMAT_OLDER.get();
        return fmt != null ? fmt.format(reusableDate) : "";
    }

    private static boolean isTodayFast(long timestamp) {
        Calendar cal = CALENDAR_CACHE.get();
        if (cal == null) {
            return false;
        }
        cal.setTimeInMillis(System.currentTimeMillis());
        int currentYear = cal.get(Calendar.YEAR);
        int currentDay = cal.get(Calendar.DAY_OF_YEAR);

        cal.setTimeInMillis(timestamp);
        return cal.get(Calendar.YEAR) == currentYear
                && cal.get(Calendar.DAY_OF_YEAR) == currentDay;
    }
}
