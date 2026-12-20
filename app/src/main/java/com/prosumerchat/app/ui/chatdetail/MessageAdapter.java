package com.prosumerchat.app.ui.chatdetail;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.drawable.BitmapDrawable;
import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.core.widget.ImageViewCompat;
import androidx.paging.PagingDataAdapter;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.Glide;
import com.bumptech.glide.load.engine.DiskCacheStrategy;
import com.prosumerchat.app.R;
import com.prosumerchat.app.call.model.CallMessageCodec;
import com.prosumerchat.app.data.local.room.MessageEntity;
import com.prosumerchat.app.databinding.ItemMessageReceivedBinding;
import com.prosumerchat.app.databinding.ItemMessageSentBinding;
import com.prosumerchat.app.media.cache.MediaCachePolicy;
import com.prosumerchat.app.media.image.ImageCompressor;
import com.prosumerchat.app.media.voice.WaveformCodec;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * MessageAdapter — PagingDataAdapter hiển thị bong bóng tin nhắn (tách riêng style theo loại nội dung):
 * - Text / File / Thu hồi: dùng layout_bubble có nền màu (xanh dương cho tin gửi, xám/đen cho tin nhận) + padding.
 * - Image / Video: dùng card_media_bubble không nền màu, không viền — chỉ bo góc 18dp, có lớp scrim gradient mờ
 *   phía dưới để timestamp và icon trạng thái dễ đọc trên nền ảnh sáng.
 */
public class MessageAdapter extends PagingDataAdapter<MessageEntity, RecyclerView.ViewHolder> {

    public interface OnMessageRetryListener {
        void onRetryMessage(@NonNull MessageEntity message);
    }

    public interface OnMessageLongClickListener {
        void onMessageLongClick(@NonNull MessageEntity message, @NonNull View anchorView);
    }

    public interface OnMessageMediaClickListener {
        void onMessageMediaClick(@NonNull MessageEntity message);
    }

    public interface OnReplyQuoteClickListener {
        void onReplyQuoteClick(@NonNull String replyToMessageId);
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
    @Nullable
    private OnMessageLongClickListener longClickListener;
    @Nullable
    private OnMessageMediaClickListener mediaClickListener;
    @Nullable
    private OnReplyQuoteClickListener replyQuoteClickListener;
    private boolean isGroupChat = false;

    public MessageAdapter(@NonNull String currentUserId,
                          @Nullable OnMessageRetryListener retryListener) {
        super(DIFF_CALLBACK);
        this.currentUserId = currentUserId;
        this.retryListener = retryListener;
    }

    public void setOnMessageLongClickListener(@Nullable OnMessageLongClickListener listener) {
        this.longClickListener = listener;
    }

    public void setOnMessageMediaClickListener(@Nullable OnMessageMediaClickListener listener) {
        this.mediaClickListener = listener;
    }

    public void setOnReplyQuoteClickListener(@Nullable OnReplyQuoteClickListener listener) {
        this.replyQuoteClickListener = listener;
    }

    public int findPositionByMessageId(@NonNull String targetMessageId) {
        List<MessageEntity> items = snapshot().getItems();
        for (int i = 0; i < items.size(); i++) {
            MessageEntity item = items.get(i);
            if (item != null && targetMessageId.equals(item.getMessageId())) {
                return i;
            }
        }
        return -1;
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
                            && Objects.equals(oldItem.getSenderName(), newItem.getSenderName())
                            && Objects.equals(oldItem.getType(), newItem.getType())
                            && Objects.equals(oldItem.getMediaUrl(), newItem.getMediaUrl())
                            && Objects.equals(oldItem.getLocalCachePath(), newItem.getLocalCachePath())
                            && Objects.equals(oldItem.getFileName(), newItem.getFileName())
                            && Objects.equals(oldItem.getReplyToMessageId(), newItem.getReplyToMessageId())
                            && Objects.equals(oldItem.getReplyToSenderName(), newItem.getReplyToSenderName())
                            && Objects.equals(oldItem.getReplyToPreview(), newItem.getReplyToPreview())
                            && oldItem.isForwarded() == newItem.isForwarded()
                            && oldItem.isRecalled() == newItem.isRecalled();
                }
            };

    /**
     * Đọc tin nhắn tại vị trí mà không kích hoạt tải trang Paging (dùng cho ItemDecoration nhãn ngày).
     */
    @androidx.annotation.Nullable
    public MessageEntity peekMessage(int position) {
        if (position < 0 || position >= getItemCount()) {
            return null;
        }
        return peek(position);
    }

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
            ((SentMessageViewHolder) holder).bind(message, retryListener, longClickListener, mediaClickListener, replyQuoteClickListener);
        } else if (holder instanceof ReceivedMessageViewHolder) {
            ((ReceivedMessageViewHolder) holder).bind(message, isGroupChat, longClickListener, mediaClickListener, replyQuoteClickListener);
        }
    }

    private static boolean isVisualMedia(@NonNull MessageEntity message) {
        if (message.isRecalled()) {
            return false;
        }
        String type = message.getType();
        return "IMAGE".equals(type) || "VIDEO".equals(type);
    }

    static class SentMessageViewHolder extends RecyclerView.ViewHolder {

        private final ItemMessageSentBinding binding;
        private final ColorStateList defaultTintList;
        private final ColorStateList mediaDefaultTintList;
        private final ColorStateList seenTintList;
        private final ColorStateList mediaSeenTintList;
        private final ColorStateList errorTintList;
        private final Date reusableDate = new Date();

        SentMessageViewHolder(@NonNull ItemMessageSentBinding binding) {
            super(binding.getRoot());
            this.binding = binding;
            Context ctx = binding.getRoot().getContext();
            this.defaultTintList = ColorStateList.valueOf(ContextCompat.getColor(ctx, R.color.chat_timestamp_text));
            this.mediaDefaultTintList = ColorStateList.valueOf(Color.WHITE);
            this.seenTintList = ColorStateList.valueOf(ContextCompat.getColor(ctx, R.color.otter_accent_blue));
            this.mediaSeenTintList = ColorStateList.valueOf(ContextCompat.getColor(ctx, R.color.otter_bright_cyan));
            this.errorTintList = ColorStateList.valueOf(ContextCompat.getColor(ctx, R.color.otter_error_red));
        }

        void bind(@NonNull MessageEntity message,
                  @Nullable OnMessageRetryListener retryListener,
                  @Nullable OnMessageLongClickListener longClickListener,
                  @Nullable OnMessageMediaClickListener mediaClickListener,
                  @Nullable OnReplyQuoteClickListener replyQuoteClickListener) {
            String formattedTime = formatMessageTime(message.getTimestamp(), reusableDate);
            boolean visualMedia = isVisualMedia(message);

            if (visualMedia) {
                binding.layoutBubble.setVisibility(View.GONE);
                binding.layoutMetaSent.setVisibility(View.GONE);
                binding.cardMediaBubble.setVisibility(View.VISIBLE);
                binding.tvMediaForwarded.setVisibility(message.isForwarded() ? View.VISIBLE : View.GONE);
                bindVisualMediaCard(message, binding.ivMessageImage, binding.layoutVideoPlayBadge);
                binding.tvMediaTime.setText(formattedTime);
                bindStatus(binding.ivMediaStatus, message.getStatus(), true);
                attachInteractions(binding.cardMediaBubble, message, true, retryListener, longClickListener, mediaClickListener);
                binding.layoutBubble.setOnClickListener(null);
                binding.layoutBubble.setOnLongClickListener(null);
            } else {
                binding.cardMediaBubble.setVisibility(View.GONE);
                binding.layoutBubble.setVisibility(View.VISIBLE);
                binding.layoutMetaSent.setVisibility(View.VISIBLE);
                bindReplyAndForwardMeta(
                        message,
                        binding.tvForwardedLabel,
                        binding.layoutReplyQuote,
                        binding.tvReplySender,
                        binding.tvReplyPreview,
                        replyQuoteClickListener
                );
                boolean isFileAttachment = bindTextOrFileBubble(
                        message,
                        true,
                        binding.layoutAttachment,
                        binding.ivAttachmentIcon,
                        binding.tvAttachmentName,
                        binding.tvAttachmentMeta,
                        binding.tvMessageContent
                );
                binding.tvMessageTime.setText(formattedTime);
                bindStatus(binding.ivMessageStatus, message.getStatus(), false);
                attachInteractions(binding.layoutBubble, message, isFileAttachment, retryListener, longClickListener, mediaClickListener);
                binding.cardMediaBubble.setOnClickListener(null);
                binding.cardMediaBubble.setOnLongClickListener(null);
            }
        }

        private void attachInteractions(@NonNull View target,
                                        @NonNull MessageEntity message,
                                        boolean isMediaOrFile,
                                        @Nullable OnMessageRetryListener retryListener,
                                        @Nullable OnMessageLongClickListener longClickListener,
                                        @Nullable OnMessageMediaClickListener mediaClickListener) {
            if ("FAILED".equals(message.getStatus()) && retryListener != null) {
                target.setOnClickListener(v -> retryListener.onRetryMessage(message));
            } else if (isMediaOrFile && mediaClickListener != null) {
                target.setOnClickListener(v -> mediaClickListener.onMessageMediaClick(message));
            } else {
                target.setOnClickListener(null);
                target.setClickable(false);
            }

            if (longClickListener != null) {
                target.setOnLongClickListener(v -> {
                    longClickListener.onMessageLongClick(message, v);
                    return true;
                });
            } else {
                target.setOnLongClickListener(null);
            }
        }

        private void bindStatus(@NonNull ImageView statusIcon, String status, boolean onMediaScrim) {
            Context context = binding.getRoot().getContext();
            ColorStateList normalTint = onMediaScrim ? mediaDefaultTintList : defaultTintList;
            ColorStateList readTint = onMediaScrim ? mediaSeenTintList : seenTintList;
            if ("PENDING".equals(status) || "SENDING".equals(status) || "UPLOADING".equals(status)) {
                statusIcon.setImageResource(R.drawable.ic_msg_sending);
                ImageViewCompat.setImageTintList(statusIcon, normalTint);
                statusIcon.setContentDescription(context.getString(R.string.msg_status_sending));
            } else if ("DELIVERED".equals(status)) {
                statusIcon.setImageResource(R.drawable.ic_msg_delivered);
                ImageViewCompat.setImageTintList(statusIcon, normalTint);
                statusIcon.setContentDescription(context.getString(R.string.msg_status_delivered));
            } else if ("SEEN".equals(status)) {
                statusIcon.setImageResource(R.drawable.ic_msg_delivered);
                ImageViewCompat.setImageTintList(statusIcon, readTint);
                statusIcon.setContentDescription(context.getString(R.string.msg_status_seen));
            } else if ("FAILED".equals(status)) {
                statusIcon.setImageResource(R.drawable.ic_msg_failed);
                ImageViewCompat.setImageTintList(statusIcon, errorTintList);
                statusIcon.setContentDescription(context.getString(R.string.msg_status_failed));
            } else {
                statusIcon.setImageResource(R.drawable.ic_msg_sent);
                ImageViewCompat.setImageTintList(statusIcon, normalTint);
                statusIcon.setContentDescription(context.getString(R.string.msg_status_sent));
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

        void bind(@NonNull MessageEntity message,
                  boolean isGroupChat,
                  @Nullable OnMessageLongClickListener longClickListener,
                  @Nullable OnMessageMediaClickListener mediaClickListener,
                  @Nullable OnReplyQuoteClickListener replyQuoteClickListener) {
            bindSenderName(message, isGroupChat);
            String formattedTime = formatMessageTime(message.getTimestamp(), reusableDate);
            boolean visualMedia = isVisualMedia(message);

            if (visualMedia) {
                binding.layoutBubble.setVisibility(View.GONE);
                binding.tvMessageTime.setVisibility(View.GONE);
                binding.cardMediaBubble.setVisibility(View.VISIBLE);
                binding.tvMediaForwarded.setVisibility(message.isForwarded() ? View.VISIBLE : View.GONE);
                bindVisualMediaCard(message, binding.ivMessageImage, binding.layoutVideoPlayBadge);
                binding.tvMediaTime.setText(formattedTime);
                attachInteractions(binding.cardMediaBubble, message, true, longClickListener, mediaClickListener);
                binding.layoutBubble.setOnClickListener(null);
                binding.layoutBubble.setOnLongClickListener(null);
            } else {
                binding.cardMediaBubble.setVisibility(View.GONE);
                binding.layoutBubble.setVisibility(View.VISIBLE);
                binding.tvMessageTime.setVisibility(View.VISIBLE);
                bindReplyAndForwardMeta(
                        message,
                        binding.tvForwardedLabel,
                        binding.layoutReplyQuote,
                        binding.tvReplySender,
                        binding.tvReplyPreview,
                        replyQuoteClickListener
                );
                boolean isFileAttachment = bindTextOrFileBubble(
                        message,
                        false,
                        binding.layoutAttachment,
                        binding.ivAttachmentIcon,
                        binding.tvAttachmentName,
                        binding.tvAttachmentMeta,
                        binding.tvMessageContent
                );
                binding.tvMessageTime.setText(formattedTime);
                attachInteractions(binding.layoutBubble, message, isFileAttachment, longClickListener, mediaClickListener);
                binding.cardMediaBubble.setOnClickListener(null);
                binding.cardMediaBubble.setOnLongClickListener(null);
            }
        }

        private void attachInteractions(@NonNull View target,
                                        @NonNull MessageEntity message,
                                        boolean isMediaOrFile,
                                        @Nullable OnMessageLongClickListener longClickListener,
                                        @Nullable OnMessageMediaClickListener mediaClickListener) {
            if (isMediaOrFile && mediaClickListener != null) {
                target.setOnClickListener(v -> mediaClickListener.onMessageMediaClick(message));
            } else {
                target.setOnClickListener(null);
                target.setClickable(false);
            }
            if (longClickListener != null) {
                target.setOnLongClickListener(v -> {
                    longClickListener.onMessageLongClick(message, v);
                    return true;
                });
            } else {
                target.setOnLongClickListener(null);
            }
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

    private static void bindVisualMediaCard(@NonNull MessageEntity message,
                                            @NonNull ImageView ivImage,
                                            @NonNull FrameLayout playBadge) {
        Context ctx = ivImage.getContext();
        boolean isVideo = "VIDEO".equals(message.getType());
        playBadge.setVisibility(isVideo ? View.VISIBLE : View.GONE);

        Bitmap microThumb = ImageCompressor.decodeMicroThumbnail(message.getThumbnailBase64());
        BitmapDrawable placeholder = microThumb != null
                ? new BitmapDrawable(ctx.getResources(), microThumb)
                : null;

        Object model = null;
        if (!TextUtils.isEmpty(message.getLocalCachePath())
                && new File(message.getLocalCachePath()).exists()) {
            model = new File(message.getLocalCachePath());
        } else if (!TextUtils.isEmpty(message.getMediaUrl())) {
            model = message.getMediaUrl();
        }

        if (model != null) {
            Glide.with(ctx)
                    .load(model)
                    .placeholder(placeholder)
                    .error(isVideo ? R.drawable.ic_video_file : R.drawable.ic_image)
                    .diskCacheStrategy(DiskCacheStrategy.ALL)
                    .centerCrop()
                    .into(ivImage);
        } else if (placeholder != null) {
            ivImage.setImageDrawable(placeholder);
        } else {
            ivImage.setImageResource(isVideo ? R.drawable.ic_video_file : R.drawable.ic_image);
        }
    }

    private static boolean bindTextOrFileBubble(@NonNull MessageEntity message,
                                                boolean isOutgoing,
                                                @NonNull LinearLayout layoutAttachment,
                                                @NonNull ImageView ivAttachmentIcon,
                                                @NonNull TextView tvAttachmentName,
                                                @NonNull TextView tvAttachmentMeta,
                                                @NonNull TextView tvContent) {
        Context ctx = tvContent.getContext();
        ImageViewCompat.setImageTintList(ivAttachmentIcon, null);
        if (message.isRecalled()) {
            layoutAttachment.setVisibility(View.GONE);
            tvContent.setVisibility(View.VISIBLE);
            tvContent.setText(R.string.msg_recalled);
            return false;
        }
        String type = message.getType();
        if ("CALL".equals(type)) {
            layoutAttachment.setVisibility(View.VISIBLE);
            tvContent.setVisibility(View.GONE);
            CallMessageCodec.DecodedCall decoded = CallMessageCodec.decode(message.getContent());
            ivAttachmentIcon.setImageResource(
                    decoded.isVideo() ? R.drawable.ic_videocam_outline : R.drawable.ic_phone_outline_24);
            int iconColor = (!isOutgoing && decoded.isMissedOrDeclined())
                    ? ContextCompat.getColor(ctx, R.color.otter_error_red)
                    : (isOutgoing ? Color.WHITE : ContextCompat.getColor(ctx, R.color.otter_accent_blue));
            ImageViewCompat.setImageTintList(ivAttachmentIcon, ColorStateList.valueOf(iconColor));
            boolean isVi = Locale.getDefault().getLanguage().startsWith("vi");
            tvAttachmentName.setText(CallMessageCodec.formatSummary(message.getContent(), isOutgoing, isVi));
            tvAttachmentMeta.setText(R.string.call_tap_to_callback);
            return true;
        }
        if ("VOICE".equals(type)) {
            layoutAttachment.setVisibility(View.VISIBLE);
            tvContent.setVisibility(View.GONE);
            ivAttachmentIcon.setImageResource(R.drawable.ic_play);
            tvAttachmentName.setText(R.string.chat_voice_message);
            String meta = WaveformCodec.formatDuration(message.getVoiceDurationMs());
            if ("UPLOADING".equals(message.getStatus())) {
                meta = meta + " • " + ctx.getString(R.string.msg_status_sending);
            }
            tvAttachmentMeta.setText(meta);
            return true;
        }
        if ("FILE".equals(type)) {
            layoutAttachment.setVisibility(View.VISIBLE);
            tvContent.setVisibility(View.GONE);
            ivAttachmentIcon.setImageResource(R.drawable.ic_description);
            String name = !TextUtils.isEmpty(message.getFileName())
                    ? message.getFileName()
                    : message.getContent();
            tvAttachmentName.setText(!TextUtils.isEmpty(name) ? name : "file");
            String meta = message.getFileSize() > 0L
                    ? MediaCachePolicy.formatBytesReadable(message.getFileSize())
                    : "File";
            if ("UPLOADING".equals(message.getStatus())) {
                meta = meta + " • " + ctx.getString(R.string.msg_status_sending);
            }
            tvAttachmentMeta.setText(meta);
            return true;
        }
        layoutAttachment.setVisibility(View.GONE);
        tvContent.setVisibility(View.VISIBLE);
        tvContent.setText(message.getContent());
        return false;
    }

    private static void bindReplyAndForwardMeta(@NonNull MessageEntity message,
                                                @NonNull TextView tvForwardedLabel,
                                                @NonNull LinearLayout layoutReplyQuote,
                                                @NonNull TextView tvReplySender,
                                                @NonNull TextView tvReplyPreview,
                                                @Nullable OnReplyQuoteClickListener replyQuoteClickListener) {
        if (message.isRecalled()) {
            tvForwardedLabel.setVisibility(View.GONE);
            layoutReplyQuote.setVisibility(View.GONE);
            layoutReplyQuote.setOnClickListener(null);
            return;
        }
        tvForwardedLabel.setVisibility(message.isForwarded() ? View.VISIBLE : View.GONE);
        String replyId = message.getReplyToMessageId();
        if (!TextUtils.isEmpty(replyId)) {
            layoutReplyQuote.setVisibility(View.VISIBLE);
            String sender = !TextUtils.isEmpty(message.getReplyToSenderName())
                    ? message.getReplyToSenderName()
                    : tvReplySender.getContext().getString(R.string.app_name);
            tvReplySender.setText(sender);
            tvReplyPreview.setText(message.getReplyToPreview() != null ? message.getReplyToPreview() : "");
            layoutReplyQuote.setOnClickListener(v -> {
                if (replyQuoteClickListener != null) {
                    replyQuoteClickListener.onReplyQuoteClick(replyId);
                }
            });
        } else {
            layoutReplyQuote.setVisibility(View.GONE);
            layoutReplyQuote.setOnClickListener(null);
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
