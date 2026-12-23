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
import androidx.core.graphics.ColorUtils;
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
import com.prosumerchat.app.ui.widget.WaveformView;
import com.prosumerchat.app.util.TimeZoneAwareDateFormatter;

import java.io.File;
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

    public interface OnVoiceSeekListener {
        void onVoiceSeek(@NonNull MessageEntity message, float fraction);
    }

    public interface OnReplyQuoteClickListener {
        void onReplyQuoteClick(@NonNull String replyToMessageId);
    }

    private static final int VIEW_TYPE_SENT = 1;
    private static final int VIEW_TYPE_RECEIVED = 2;
    /** Thẻ 7: bong bóng thẻ việc và dòng đổi trạng thái. */
    private static final int VIEW_TYPE_TASK = 3;
    private static final int VIEW_TYPE_TASK_EVENT = 4;
    private static final String PAYLOAD_GROUP_MODE = "payload_group_mode";
    private static final String PAYLOAD_STATUS_BADGE = "payload_status_badge";
    private static final String PAYLOAD_VOICE_PLAYBACK = "payload_voice_playback";

    private final String currentUserId;
    @Nullable
    private final OnMessageRetryListener retryListener;
    @Nullable
    private OnMessageLongClickListener longClickListener;
    @Nullable
    private OnMessageMediaClickListener mediaClickListener;
    @Nullable
    private OnReplyQuoteClickListener replyQuoteClickListener;
    @Nullable
    private com.prosumerchat.app.ui.task.TaskBubbleBinder.Listener taskListener;
    /** Thẻ 7: dữ liệu thẻ việc của chat (Room), theo taskId và theo batchId. */
    private final java.util.Map<String, com.prosumerchat.app.data.local.room.TaskEntity> tasksById =
            new java.util.HashMap<>();
    private final java.util.Map<String, List<com.prosumerchat.app.data.local.room.TaskEntity>> tasksByBatch =
            new java.util.HashMap<>();
    private boolean isGroupChat = false;
    private int latestOutgoingPosition = RecyclerView.NO_POSITION;
    private int latestSeenPosition = RecyclerView.NO_POSITION;
    @Nullable
    private String playingVoiceMessageId;
    private boolean playingVoiceActive = false;
    private boolean playingVoiceLoading = false;
    @Nullable
    private OnVoiceSeekListener voiceSeekListener;
    @Nullable
    private java.util.function.Consumer<MessageEntity> voiceBoundListener;
    private long playingVoicePositionMs = 0L;
    private long playingVoiceDurationMs = 0L;
    private final java.util.Map<String, List<MessageEntity>> albumCache =
            new java.util.concurrent.ConcurrentHashMap<>();
    private final java.util.Set<String> loadingAlbumKeys =
            java.util.Collections.synchronizedSet(new java.util.HashSet<>());
    /** Album đã nạp sau lần đổi dữ liệu gần nhất; dữ liệu đổi -> nạp lại ở nền (ảnh mới tới, đổi trạng thái, thu hồi, ẩn). */
    private final java.util.Set<String> freshAlbumKeys =
            java.util.Collections.synchronizedSet(new java.util.HashSet<>());

    public MessageAdapter(@NonNull String currentUserId,
                          @Nullable OnMessageRetryListener retryListener) {
        super(DIFF_CALLBACK);
        this.currentUserId = currentUserId;
        this.retryListener = retryListener;
        addOnPagesUpdatedListener(() -> {
            freshAlbumKeys.clear();
            return kotlin.Unit.INSTANCE;
        });
    }

    public void setOnMessageLongClickListener(@Nullable OnMessageLongClickListener listener) {
        this.longClickListener = listener;
    }

    public void setOnMessageMediaClickListener(@Nullable OnMessageMediaClickListener listener) {
        this.mediaClickListener = listener;
    }

    /** Báo khi bong bóng tin thoại được gắn lên danh sách (để tải sẵn tệp). */
    public void setOnVoiceBoundListener(@Nullable java.util.function.Consumer<MessageEntity> listener) {
        this.voiceBoundListener = listener;
    }

    public void setOnVoiceSeekListener(@Nullable OnVoiceSeekListener listener) {
        this.voiceSeekListener = listener;
    }

    public void setOnReplyQuoteClickListener(@Nullable OnReplyQuoteClickListener listener) {
        this.replyQuoteClickListener = listener;
    }

    public void setTaskListener(@Nullable com.prosumerchat.app.ui.task.TaskBubbleBinder.Listener listener) {
        this.taskListener = listener;
    }

    /** Thẻ 7: cập nhật dữ liệu thẻ việc rồi vẽ lại các bong bóng TASK / TASK_EVENT đang có. */
    public void setTasks(@Nullable List<com.prosumerchat.app.data.local.room.TaskEntity> tasks) {
        tasksById.clear();
        tasksByBatch.clear();
        if (tasks != null) {
            for (com.prosumerchat.app.data.local.room.TaskEntity t : tasks) {
                tasksById.put(t.getTaskId(), t);
                if (t.getBatchId() != null) {
                    List<com.prosumerchat.app.data.local.room.TaskEntity> list = tasksByBatch.get(t.getBatchId());
                    if (list == null) {
                        list = new java.util.ArrayList<>();
                        tasksByBatch.put(t.getBatchId(), list);
                    }
                    list.add(t);
                }
            }
        }
        int count = getItemCount();
        for (int i = 0; i < count; i++) {
            MessageEntity m = peek(i);
            if (m != null && ("TASK".equals(m.getType()) || "TASK_EVENT".equals(m.getType()))) {
                notifyItemChanged(i);
            }
        }
    }

    @Nullable
    private com.prosumerchat.app.data.local.room.TaskEntity taskFor(@NonNull MessageEntity m) {
        return m.getTaskId() != null ? tasksById.get(m.getTaskId()) : null;
    }

    @NonNull
    private List<com.prosumerchat.app.data.local.room.TaskEntity> batchFor(@NonNull MessageEntity m) {
        List<com.prosumerchat.app.data.local.room.TaskEntity> list =
                m.getTaskBatchId() != null ? tasksByBatch.get(m.getTaskBatchId()) : null;
        return list != null ? list : java.util.Collections.emptyList();
    }

    private static boolean isTaskBubble(@Nullable MessageEntity m) {
        return m != null && !m.isRecalled() && "TASK".equals(m.getType());
    }

    private static boolean isTaskEventLine(@Nullable MessageEntity m) {
        return m != null && !m.isRecalled() && "TASK_EVENT".equals(m.getType());
    }

    public void updateVoicePlaybackState(@Nullable String messageId,
                                         boolean isPlaying,
                                         boolean isLoading,
                                         long positionMs,
                                         long durationMs) {
        String previousId = this.playingVoiceMessageId;
        this.playingVoiceMessageId = messageId;
        this.playingVoiceActive = isPlaying;
        this.playingVoiceLoading = isLoading;
        this.playingVoicePositionMs = Math.max(0L, positionMs);
        this.playingVoiceDurationMs = Math.max(0L, durationMs);

        if (previousId != null && !previousId.equals(messageId)) {
            int oldPos = findPositionByMessageId(previousId);
            if (oldPos >= 0) {
                notifyItemChanged(oldPos, PAYLOAD_VOICE_PLAYBACK);
            }
        }
        if (messageId != null) {
            int newPos = findPositionByMessageId(messageId);
            if (newPos >= 0) {
                notifyItemChanged(newPos, PAYLOAD_VOICE_PLAYBACK);
            }
        }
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

    /**
     * Tính lại vị trí tin nhắn gửi đi mới nhất và tin đã xem gần nhất (chỉ dùng peek, không tải trang).
     */
    public void recomputeOutgoingStatusPositions() {
        int oldOutgoing = latestOutgoingPosition;
        int oldSeen = latestSeenPosition;
        int newOutgoing = RecyclerView.NO_POSITION;
        int newSeen = RecyclerView.NO_POSITION;

        int count = getItemCount();
        for (int i = 0; i < count; i++) {
            MessageEntity msg = peek(i);
            if (msg == null) {
                continue;
            }
            if (!Objects.equals(msg.getSenderId(), currentUserId)) {
                continue;
            }
            if (!isStatusCandidateMessage(msg.getType(), msg.isRecalled())) {
                continue;
            }
            if (newOutgoing == RecyclerView.NO_POSITION) {
                newOutgoing = i;
            }
            if ("SEEN".equals(msg.getStatus()) && newSeen == RecyclerView.NO_POSITION) {
                newSeen = i;
            }
            if (newOutgoing != RecyclerView.NO_POSITION && newSeen != RecyclerView.NO_POSITION) {
                break;
            }
        }

        latestOutgoingPosition = newOutgoing;
        latestSeenPosition = newSeen;

        notifyStatusPositionChanged(oldOutgoing, count);
        notifyStatusPositionChanged(oldSeen, count);
        notifyStatusPositionChanged(newOutgoing, count);
        notifyStatusPositionChanged(newSeen, count);
    }

    private void notifyStatusPositionChanged(int pos, int count) {
        if (pos >= 0 && pos < count) {
            notifyItemChanged(pos, PAYLOAD_STATUS_BADGE);
        }
    }

    public static boolean isStatusCandidateMessage(@Nullable String type, boolean isRecalled) {
        return !isRecalled && !"CALL".equals(type) && !"TASK".equals(type) && !"TASK_EVENT".equals(type);
    }

    public static boolean shouldShowOutgoingStatus(int position,
                                                  int latestOutgoingPos,
                                                  int latestSeenPos,
                                                  @Nullable String status) {
        if ("PENDING".equals(status)
                || "SENDING".equals(status)
                || "UPLOADING".equals(status)
                || "FAILED".equals(status)) {
            return true;
        }
        if ("SEEN".equals(status)) {
            return position == latestOutgoingPos || position == latestSeenPos;
        }
        return position == latestOutgoingPos;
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
                            && oldItem.isRecalled() == newItem.isRecalled()
                            && oldItem.isEdited() == newItem.isEdited()
                            && Objects.equals(oldItem.getReactionsJson(), newItem.getReactionsJson());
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
        if (isTaskBubble(item)) {
            return VIEW_TYPE_TASK;
        }
        if (isTaskEventLine(item)) {
            return VIEW_TYPE_TASK_EVENT;
        }
        if (item != null && Objects.equals(item.getSenderId(), currentUserId)) {
            return VIEW_TYPE_SENT;
        }
        return VIEW_TYPE_RECEIVED;
    }

    @NonNull
    @Override
    public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        LayoutInflater inflater = LayoutInflater.from(parent.getContext());
        if (viewType == VIEW_TYPE_TASK) {
            return new com.prosumerchat.app.ui.task.TaskBubbleBinder.TaskViewHolder(
                    com.prosumerchat.app.databinding.ItemMessageTaskBinding.inflate(inflater, parent, false));
        }
        if (viewType == VIEW_TYPE_TASK_EVENT) {
            return new com.prosumerchat.app.ui.task.TaskBubbleBinder.EventViewHolder(
                    com.prosumerchat.app.databinding.ItemMessageTaskEventBinding.inflate(inflater, parent, false));
        }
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
        if (!payloads.isEmpty()) {
            MessageEntity message = getItem(position);
            if (message != null) {
                if (payloads.contains(PAYLOAD_GROUP_MODE) && holder instanceof ReceivedMessageViewHolder) {
                    ((ReceivedMessageViewHolder) holder).bindSenderName(message, isGroupChat);
                    return;
                }
                if (payloads.contains(PAYLOAD_STATUS_BADGE) && holder instanceof SentMessageViewHolder) {
                    boolean show = isStatusCandidateMessage(message.getType(), message.isRecalled())
                            && shouldShowOutgoingStatus(position, latestOutgoingPosition, latestSeenPosition, message.getStatus());
                    ((SentMessageViewHolder) holder).refreshStatusOnly(message.getStatus(), isVisualMedia(message), show);
                    return;
                }
                if (payloads.contains(PAYLOAD_VOICE_PLAYBACK)) {
                    boolean isVoicePlaying = playingVoiceActive && Objects.equals(message.getMessageId(), playingVoiceMessageId);
                    if (holder instanceof SentMessageViewHolder) {
                        ((SentMessageViewHolder) holder).refreshVoicePlaybackOnly(
                                message, isVoicePlaying, playingVoicePositionMs, playingVoiceDurationMs);
                        return;
                    } else if (holder instanceof ReceivedMessageViewHolder) {
                        ((ReceivedMessageViewHolder) holder).refreshVoicePlaybackOnly(
                                message, isVoicePlaying, playingVoicePositionMs, playingVoiceDurationMs);
                        return;
                    }
                }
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
        if (holder instanceof com.prosumerchat.app.ui.task.TaskBubbleBinder.TaskViewHolder) {
            ((com.prosumerchat.app.ui.task.TaskBubbleBinder.TaskViewHolder) holder).bind(
                    message, taskFor(message), batchFor(message), currentUserId, isGroupChat, taskListener);
            return;
        }
        if (holder instanceof com.prosumerchat.app.ui.task.TaskBubbleBinder.EventViewHolder) {
            ((com.prosumerchat.app.ui.task.TaskBubbleBinder.EventViewHolder) holder).bind(
                    message, taskFor(message), taskListener);
            return;
        }
        boolean isVoicePlaying = playingVoiceActive && Objects.equals(message.getMessageId(), playingVoiceMessageId);
        if (holder instanceof SentMessageViewHolder) {
            boolean showStatus = isStatusCandidateMessage(message.getType(), message.isRecalled())
                    && shouldShowOutgoingStatus(position, latestOutgoingPosition, latestSeenPosition, message.getStatus());
            ((SentMessageViewHolder) holder).bind(
                    message, showStatus, isVoicePlaying, playingVoicePositionMs, playingVoiceDurationMs,
                    retryListener, longClickListener, mediaClickListener, replyQuoteClickListener);
        } else if (holder instanceof ReceivedMessageViewHolder) {
            ((ReceivedMessageViewHolder) holder).bind(
                    message, isGroupChat, isVoicePlaying, playingVoicePositionMs, playingVoiceDurationMs,
                    longClickListener, mediaClickListener, replyQuoteClickListener);
        }
    }

    private static boolean isVisualMedia(@NonNull MessageEntity message) {
        if (message.isRecalled()) {
            return false;
        }
        String type = message.getType();
        return "IMAGE".equals(type) || "VIDEO".equals(type);
    }

    class SentMessageViewHolder extends RecyclerView.ViewHolder {

        private final ItemMessageSentBinding binding;
        private final ColorStateList defaultTintList;
        private final ColorStateList mediaDefaultTintList;
        private final ColorStateList seenTintList;
        private final ColorStateList mediaSeenTintList;
        private final ColorStateList errorTintList;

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
                  boolean showStatus,
                  boolean isVoicePlaying,
                  long voicePositionMs,
                  long voiceDurationMs,
                  @Nullable OnMessageRetryListener retryListener,
                  @Nullable OnMessageLongClickListener longClickListener,
                  @Nullable OnMessageMediaClickListener mediaClickListener,
                  @Nullable OnReplyQuoteClickListener replyQuoteClickListener) {
            String formattedTime = TimeZoneAwareDateFormatter.formatMessageTime(message.getTimestamp());
            boolean visualMedia = isVisualMedia(message);

            if (visualMedia) {
                binding.layoutBubble.setVisibility(View.GONE);
                binding.layoutMetaSent.setVisibility(View.GONE);
                binding.cardMediaBubble.setVisibility(View.VISIBLE);
                binding.tvMediaForwarded.setVisibility(message.isForwarded() ? View.VISIBLE : View.GONE);
                bindVisualMediaCard(
                        message,
                        binding.ivMessageImage,
                        binding.albumGridView,
                        binding.layoutVideoPlayBadge,
                        retryListener,
                        longClickListener,
                        mediaClickListener
                );
                binding.tvMediaTime.setText(formattedTime);
                bindReactions(binding.tvMediaReactions, message);
                binding.tvReactions.setVisibility(View.GONE);
                bindStatus(binding.ivMediaStatus, message.getStatus(), true, showStatus);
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
                        isVoicePlaying,
                        voicePositionMs,
                        voiceDurationMs,
                        binding.layoutAttachment,
                        binding.ivAttachmentIcon,
                        binding.tvAttachmentName,
                        binding.tvAttachmentMeta,
                        binding.tvMessageContent
                );
                binding.tvMessageTime.setText(withEditedLabel(binding.tvMessageTime.getContext(), formattedTime, message));
                bindVoiceWaveform(binding.waveformVoice, binding.tvAttachmentName, message, true);
                bindVoiceLoading(binding.progressAttachment, binding.ivAttachmentIcon, message);
                bindReactions(binding.tvReactions, message);
                binding.tvMediaReactions.setVisibility(View.GONE);
                bindStatus(binding.ivMessageStatus, message.getStatus(), false, showStatus);
                attachInteractions(binding.layoutBubble, message, isFileAttachment, retryListener, longClickListener, mediaClickListener);
                binding.cardMediaBubble.setOnClickListener(null);
                binding.cardMediaBubble.setOnLongClickListener(null);
            }
        }

        void refreshStatusOnly(@Nullable String status, boolean visualMedia, boolean showStatus) {
            if (visualMedia) {
                bindStatus(binding.ivMediaStatus, status, true, showStatus);
            } else {
                bindStatus(binding.ivMessageStatus, status, false, showStatus);
            }
        }

        void refreshVoicePlaybackOnly(@NonNull MessageEntity message,
                                      boolean isVoicePlaying,
                                      long voicePositionMs,
                                      long voiceDurationMs) {
            if ("VOICE".equals(message.getType()) && !message.isRecalled()) {
                bindVoiceAttachmentUi(
                        message, true, isVoicePlaying, voicePositionMs, voiceDurationMs,
                        binding.ivAttachmentIcon, binding.tvAttachmentMeta
                );
                updateWaveformProgress(binding.waveformVoice, message);
                bindVoiceLoading(binding.progressAttachment, binding.ivAttachmentIcon, message);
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

        private void bindStatus(@NonNull ImageView statusIcon, String status, boolean onMediaScrim, boolean showStatus) {
            if (!showStatus) {
                statusIcon.setVisibility(View.GONE);
                return;
            }
            statusIcon.setVisibility(View.VISIBLE);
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

    class ReceivedMessageViewHolder extends RecyclerView.ViewHolder {

        private final ItemMessageReceivedBinding binding;

        ReceivedMessageViewHolder(@NonNull ItemMessageReceivedBinding binding) {
            super(binding.getRoot());
            this.binding = binding;
        }

        void bind(@NonNull MessageEntity message,
                  boolean isGroupChat,
                  boolean isVoicePlaying,
                  long voicePositionMs,
                  long voiceDurationMs,
                  @Nullable OnMessageLongClickListener longClickListener,
                  @Nullable OnMessageMediaClickListener mediaClickListener,
                  @Nullable OnReplyQuoteClickListener replyQuoteClickListener) {
            bindSenderName(message, isGroupChat);
            String formattedTime = TimeZoneAwareDateFormatter.formatMessageTime(message.getTimestamp());
            boolean visualMedia = isVisualMedia(message);

            if (visualMedia) {
                binding.layoutBubble.setVisibility(View.GONE);
                binding.tvMessageTime.setVisibility(View.GONE);
                binding.cardMediaBubble.setVisibility(View.VISIBLE);
                binding.tvMediaForwarded.setVisibility(message.isForwarded() ? View.VISIBLE : View.GONE);
                bindVisualMediaCard(
                        message,
                        binding.ivMessageImage,
                        binding.albumGridView,
                        binding.layoutVideoPlayBadge,
                        null,
                        longClickListener,
                        mediaClickListener
                );
                binding.tvMediaTime.setText(formattedTime);
                bindReactions(binding.tvMediaReactions, message);
                binding.tvReactions.setVisibility(View.GONE);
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
                        isVoicePlaying,
                        voicePositionMs,
                        voiceDurationMs,
                        binding.layoutAttachment,
                        binding.ivAttachmentIcon,
                        binding.tvAttachmentName,
                        binding.tvAttachmentMeta,
                        binding.tvMessageContent
                );
                binding.tvMessageTime.setText(withEditedLabel(binding.tvMessageTime.getContext(), formattedTime, message));
                bindVoiceWaveform(binding.waveformVoice, binding.tvAttachmentName, message, false);
                bindVoiceLoading(binding.progressAttachment, binding.ivAttachmentIcon, message);
                bindReactions(binding.tvReactions, message);
                binding.tvMediaReactions.setVisibility(View.GONE);
                attachInteractions(binding.layoutBubble, message, isFileAttachment, longClickListener, mediaClickListener);
                binding.cardMediaBubble.setOnClickListener(null);
                binding.cardMediaBubble.setOnLongClickListener(null);
            }
        }

        void refreshVoicePlaybackOnly(@NonNull MessageEntity message,
                                      boolean isVoicePlaying,
                                      long voicePositionMs,
                                      long voiceDurationMs) {
            if ("VOICE".equals(message.getType()) && !message.isRecalled()) {
                bindVoiceAttachmentUi(
                        message, false, isVoicePlaying, voicePositionMs, voiceDurationMs,
                        binding.ivAttachmentIcon, binding.tvAttachmentMeta
                );
                updateWaveformProgress(binding.waveformVoice, message);
                bindVoiceLoading(binding.progressAttachment, binding.ivAttachmentIcon, message);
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

    private void reloadAlbumAsync(@NonNull Context appCtx,
                                  @NonNull String cacheKey,
                                  @NonNull String chatId,
                                  @NonNull String albumId,
                                  @NonNull String anchorMessageId) {
        if (!loadingAlbumKeys.add(cacheKey)) {
            return;
        }
        com.prosumerchat.app.util.AppExecutors.getInstance().diskIO().execute(() -> {
            try {
                List<MessageEntity> loaded = com.prosumerchat.app.data.local.room.AppDatabase
                        .getInstance(appCtx)
                        .messageDao()
                        .getVisibleAlbumItemsSync(chatId, albumId);
                if (loaded == null) {
                    loaded = java.util.Collections.emptyList();
                }
                List<MessageEntity> previous = albumCache.put(cacheKey, loaded);
                freshAlbumKeys.add(cacheKey);
                if (!sameAlbumContent(previous, loaded)) {
                    com.prosumerchat.app.util.AppExecutors.getInstance().mainThread().execute(() -> {
                        int pos = findPositionByMessageId(anchorMessageId);
                        if (pos >= 0) {
                            notifyItemChanged(pos);
                        }
                    });
                }
            } finally {
                loadingAlbumKeys.remove(cacheKey);
            }
        });
    }

    /** So sánh những gì ô album hiển thị: ảnh nào, trạng thái gửi, đường dẫn ảnh. */
    private static boolean sameAlbumContent(@Nullable List<MessageEntity> a, @NonNull List<MessageEntity> b) {
        if (a == null) {
            return b.size() < 2; // trước chưa có album, nay vẫn chưa đủ 2 ảnh: giữ nguyên ảnh đơn
        }
        if (a.size() != b.size()) {
            return false;
        }
        for (int i = 0; i < a.size(); i++) {
            MessageEntity x = a.get(i);
            MessageEntity y = b.get(i);
            if (!Objects.equals(x.getMessageId(), y.getMessageId())
                    || !Objects.equals(x.getStatus(), y.getStatus())
                    || x.isRecalled() != y.isRecalled()
                    || !Objects.equals(x.getMediaUrl(), y.getMediaUrl())
                    || !Objects.equals(x.getLocalCachePath(), y.getLocalCachePath())) {
                return false;
            }
        }
        return true;
    }

    private void bindVisualMediaCard(@NonNull MessageEntity message,
                                     @NonNull ImageView ivImage,
                                     @NonNull AlbumGridView albumGridView,
                                     @NonNull FrameLayout playBadge,
                                     @Nullable OnMessageRetryListener retryListener,
                                     @Nullable OnMessageLongClickListener longClickListener,
                                     @Nullable OnMessageMediaClickListener mediaClickListener) {
        Context ctx = ivImage.getContext();
        int chatW = ivImage.getParent() instanceof View && ((View) ivImage.getParent()).getParent() instanceof View
                && ((View) ((View) ivImage.getParent()).getParent()).getParent() instanceof View
                ? ((View) ((View) ((View) ivImage.getParent()).getParent()).getParent()).getWidth()
                : 0;
        if (chatW <= 0) {
            chatW = ctx.getResources().getDisplayMetrics().widthPixels;
        }
        int chatH = ctx.getResources().getDisplayMetrics().heightPixels;

        String albumId = message.getAlbumId();
        if ("IMAGE".equals(message.getType()) && !TextUtils.isEmpty(albumId)) {
            String cacheKey = message.getChatId() + "_" + albumId;
            List<MessageEntity> cachedAlbum = albumCache.get(cacheKey);
            if (!freshAlbumKeys.contains(cacheKey)) {
                reloadAlbumAsync(ctx.getApplicationContext(), cacheKey, message.getChatId(), albumId,
                        message.getMessageId());
            }
            if (cachedAlbum != null && cachedAlbum.size() >= 2) {
                ivImage.setVisibility(View.GONE);
                playBadge.setVisibility(View.GONE);
                albumGridView.setVisibility(View.VISIBLE);
                albumGridView.bindAlbum(cachedAlbum, chatW, new AlbumGridView.OnTileInteractionListener() {
                    @Override
                    public void onTileClick(@NonNull MessageEntity item) {
                        if (mediaClickListener != null) {
                            mediaClickListener.onMessageMediaClick(item);
                        }
                    }

                    @Override
                    public void onTileLongClick(@NonNull MessageEntity item, @NonNull View anchor) {
                        if (longClickListener != null) {
                            longClickListener.onMessageLongClick(item, anchor);
                        }
                    }

                    @Override
                    public void onTileRetry(@NonNull MessageEntity item) {
                        if (retryListener != null) {
                            retryListener.onRetryMessage(item);
                        }
                    }
                });
                return;
            }
        }

        albumGridView.setVisibility(View.GONE);
        ivImage.setVisibility(View.VISIBLE);

        boolean isVideo = "VIDEO".equals(message.getType());
        playBadge.setVisibility(isVideo ? View.VISIBLE : View.GONE);

        Bitmap microThumb = ImageCompressor.decodeMicroThumbnail(message.getThumbnailBase64());
        BitmapDrawable placeholder = microThumb != null
                ? new BitmapDrawable(ctx.getResources(), microThumb)
                : null;

        int mediaW = message.getMediaWidth();
        int mediaH = message.getMediaHeight();
        if ((mediaW <= 0 || mediaH <= 0) && microThumb != null) {
            mediaW = microThumb.getWidth();
            mediaH = microThumb.getHeight();
        }
        AlbumLayoutPolicy.SizePx targetSize = AlbumLayoutPolicy.computeSingleImageSize(
                chatW, chatH, mediaW, mediaH);
        ViewGroup.LayoutParams lp = ivImage.getLayoutParams();
        if (lp != null && (lp.width != targetSize.widthPx || lp.height != targetSize.heightPx)) {
            lp.width = targetSize.widthPx;
            lp.height = targetSize.heightPx;
            ivImage.setLayoutParams(lp);
        }
        ivImage.setScaleType(targetSize.croppedExtremeTall
                ? ImageView.ScaleType.CENTER_CROP
                : ImageView.ScaleType.FIT_CENTER);

        Object model = null;
        if (!TextUtils.isEmpty(message.getLocalCachePath())
                && new File(message.getLocalCachePath()).exists()) {
            model = new File(message.getLocalCachePath());
        } else if (!TextUtils.isEmpty(message.getMediaUrl())) {
            model = message.getMediaUrl();
        }

        if (model != null) {
            com.bumptech.glide.RequestBuilder<android.graphics.drawable.Drawable> req = Glide.with(ctx)
                    .load(model)
                    .placeholder(placeholder)
                    .error(isVideo ? R.drawable.ic_video_file : R.drawable.ic_image)
                    .diskCacheStrategy(DiskCacheStrategy.ALL);
            if (targetSize.croppedExtremeTall) {
                req = req.centerCrop();
            } else {
                req = req.fitCenter();
            }
            req.into(ivImage);
        } else if (placeholder != null) {
            ivImage.setImageDrawable(placeholder);
        } else {
            ivImage.setImageResource(isVideo ? R.drawable.ic_video_file : R.drawable.ic_image);
        }
    }

    private static boolean bindTextOrFileBubble(@NonNull MessageEntity message,
                                                boolean isOutgoing,
                                                boolean isVoicePlaying,
                                                long voicePositionMs,
                                                long voiceDurationMs,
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
            boolean isVi = com.prosumerchat.app.util.AppLocale.isVietnamese(ctx);
            tvAttachmentName.setText(CallMessageCodec.formatSummary(message.getContent(), isOutgoing, isVi));
            tvAttachmentMeta.setText(R.string.call_tap_to_callback);
            return true;
        }
        if ("VOICE".equals(type)) {
            layoutAttachment.setVisibility(View.VISIBLE);
            tvContent.setVisibility(View.GONE);
            tvAttachmentName.setText(R.string.chat_voice_message);
            bindVoiceAttachmentUi(
                    message, isOutgoing, isVoicePlaying, voicePositionMs, voiceDurationMs,
                    ivAttachmentIcon, tvAttachmentMeta
            );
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

    private static void bindVoiceAttachmentUi(@NonNull MessageEntity message,
                                              boolean isOutgoing,
                                              boolean isVoicePlaying,
                                              long voicePositionMs,
                                              long voiceDurationMs,
                                              @NonNull ImageView ivAttachmentIcon,
                                              @NonNull TextView tvAttachmentMeta) {
        Context ctx = ivAttachmentIcon.getContext();
        ivAttachmentIcon.setImageResource(isVoicePlaying ? R.drawable.ic_pause : R.drawable.ic_play);
        int iconColor = isOutgoing ? Color.WHITE : ContextCompat.getColor(ctx, R.color.otter_accent_blue);
        ImageViewCompat.setImageTintList(ivAttachmentIcon, ColorStateList.valueOf(iconColor));

        long totalMs = voiceDurationMs > 0L ? voiceDurationMs : message.getVoiceDurationMs();
        String meta = isVoicePlaying
                ? WaveformCodec.formatDuration(voicePositionMs) + " / " + WaveformCodec.formatDuration(totalMs)
                : WaveformCodec.formatDuration(message.getVoiceDurationMs());
        if ("UPLOADING".equals(message.getStatus())) {
            meta = meta + " • " + ctx.getString(R.string.msg_status_sending);
        }
        tvAttachmentMeta.setText(meta);
    }

    /** 2.4: sóng âm tin thoại trong khung chat; chạm / kéo để tua. */
    private void bindVoiceWaveform(@NonNull WaveformView waveform,
                                   @NonNull TextView tvAttachmentName,
                                   @NonNull MessageEntity message,
                                   boolean isOutgoing) {
        boolean isVoice = "VOICE".equals(message.getType()) && !message.isRecalled();
        tvAttachmentName.setVisibility(isVoice ? View.GONE : View.VISIBLE);
        waveform.setVisibility(isVoice ? View.VISIBLE : View.GONE);
        if (!isVoice) {
            waveform.setOnSeekListener(null);
            return;
        }
        if (voiceBoundListener != null) {
            voiceBoundListener.accept(message);
        }
        int active = isOutgoing
                ? Color.WHITE
                : ContextCompat.getColor(waveform.getContext(), R.color.otter_accent_blue);
        waveform.setBarColors(active, ColorUtils.setAlphaComponent(active, 0x59));
        waveform.setBars(WaveformCodec.decode(message.getWaveformData()));
        updateWaveformProgress(waveform, message);
        boolean canPlay = !TextUtils.isEmpty(message.getMediaUrl())
                || !TextUtils.isEmpty(message.getLocalCachePath());
        waveform.setOnSeekListener(!canPlay ? null : fraction -> {
            if (voiceSeekListener != null) {
                voiceSeekListener.onVoiceSeek(message, fraction);
            }
        });
    }

    /** Vòng xoay thay cho nút phát trong lúc chờ tệp tải về. */
    private void bindVoiceLoading(@NonNull View progress, @NonNull View icon, @NonNull MessageEntity message) {
        boolean loading = playingVoiceLoading
                && !message.isRecalled()
                && Objects.equals(message.getMessageId(), playingVoiceMessageId);
        progress.setVisibility(loading ? View.VISIBLE : View.GONE);
        icon.setVisibility(loading ? View.INVISIBLE : View.VISIBLE);
    }

    private void updateWaveformProgress(@NonNull WaveformView waveform, @NonNull MessageEntity message) {
        if (waveform.isDragging()) {
            return;
        }
        boolean active = Objects.equals(message.getMessageId(), playingVoiceMessageId);
        long duration = playingVoiceDurationMs > 0L ? playingVoiceDurationMs : message.getVoiceDurationMs();
        waveform.setProgressFraction(active ? WaveformCodec.progressFraction(playingVoicePositionMs, duration) : 0f);
    }

    private static void bindReactions(@NonNull TextView target, @NonNull MessageEntity message) {
        String summary = message.isRecalled()
                ? ""
                : MessageReactionPolicy.formatSummary(MessageReactionPolicy.decode(message.getReactionsJson()));
        target.setText(summary);
        target.setVisibility(summary.isEmpty() ? View.GONE : View.VISIBLE);
    }

    @NonNull
    private static String withEditedLabel(@NonNull Context ctx,
                                          @NonNull String formattedTime,
                                          @NonNull MessageEntity message) {
        if (!message.isEdited() || message.isRecalled()) {
            return formattedTime;
        }
        return ctx.getString(R.string.msg_time_edited_format, formattedTime);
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
}
