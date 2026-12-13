package com.prosumerchat.app.ui.chat;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.drawable.BitmapDrawable;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.ListAdapter;
import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.Glide;
import com.bumptech.glide.load.engine.DiskCacheStrategy;
import com.bumptech.glide.load.resource.bitmap.RoundedCorners;
import com.prosumerchat.app.R;
import com.prosumerchat.app.data.local.room.MessageEntity;
import com.prosumerchat.app.databinding.ItemMessageFileBinding;
import com.prosumerchat.app.databinding.ItemMessageImageBinding;
import com.prosumerchat.app.databinding.ItemMessageTextBinding;
import com.prosumerchat.app.databinding.ItemMessageVoiceBinding;
import com.prosumerchat.app.media.cache.MediaCachePolicy;
import com.prosumerchat.app.media.image.ImageCompressor;
import com.prosumerchat.app.media.voice.VoicePlayerManager;
import com.prosumerchat.app.media.voice.WaveformCodec;

import java.io.File;
import java.util.Collections;
import java.util.Map;
import java.util.Objects;

/**
 * RecyclerView Adapter hiển thị bong bóng Text, Ảnh (Micro-thumbnail + Glide 4 + % tiến trình),
 * Tài liệu (PDF/DOCX/ZIP) và Voice Note (Waveform + Media3 1.0x/1.5x/2.0x).
 */
public class MediaChatAdapter extends ListAdapter<MessageEntity, RecyclerView.ViewHolder> {
    private static final int TYPE_TEXT = 1;
    private static final int TYPE_IMAGE = 2;
    private static final int TYPE_FILE = 3;
    private static final int TYPE_VOICE = 4;

    public interface MessageInteractionListener {
        void onImageClicked(@NonNull MessageEntity message);

        void onFileClicked(@NonNull MessageEntity message);

        void onRetryClicked(@NonNull MessageEntity message);

        void onMessageLongClicked(@NonNull MessageEntity message);
    }

    private final MessageInteractionListener listener;
    private final VoicePlayerManager voicePlayer;
    private Map<String, Integer> uploadProgressMap = Collections.emptyMap();

    private String activeVoiceMsgId;
    private boolean activeVoicePlaying;
    private long activeVoicePosMs;
    private long activeVoiceDurationMs;
    private float currentSpeed = 1.0f;

    public MediaChatAdapter(@NonNull Context context, @NonNull MessageInteractionListener listener) {
        super(DIFF_CALLBACK);
        this.listener = listener;
        this.voicePlayer = VoicePlayerManager.getInstance(context);
    }

    public void updateUploadProgress(@NonNull Map<String, Integer> map) {
        this.uploadProgressMap = map;
        notifyDataSetChanged();
    }

    public void updateVoicePlaybackState(String activeMsgId,
                                         boolean isPlaying,
                                         long positionMs,
                                         long durationMs,
                                         float speed) {
        this.activeVoiceMsgId = activeMsgId;
        this.activeVoicePlaying = isPlaying;
        this.activeVoicePosMs = positionMs;
        this.activeVoiceDurationMs = durationMs;
        this.currentSpeed = speed;
        notifyDataSetChanged();
    }

    @Override
    public int getItemViewType(int position) {
        MessageEntity item = getItem(position);
        if (item.isRecalled()) {
            return TYPE_TEXT;
        }
        String type = item.getType() != null ? item.getType() : "TEXT";
        switch (type) {
            case "IMAGE":
                return TYPE_IMAGE;
            case "FILE":
                return TYPE_FILE;
            case "VOICE":
                return TYPE_VOICE;
            default:
                return TYPE_TEXT;
        }
    }

    @NonNull
    @Override
    public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        LayoutInflater inflater = LayoutInflater.from(parent.getContext());
        switch (viewType) {
            case TYPE_IMAGE:
                return new ImageVH(ItemMessageImageBinding.inflate(inflater, parent, false));
            case TYPE_FILE:
                return new FileVH(ItemMessageFileBinding.inflate(inflater, parent, false));
            case TYPE_VOICE:
                return new VoiceVH(ItemMessageVoiceBinding.inflate(inflater, parent, false));
            default:
                return new TextVH(ItemMessageTextBinding.inflate(inflater, parent, false));
        }
    }

    @Override
    public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
        MessageEntity msg = getItem(position);
        if (holder instanceof ImageVH) {
            ((ImageVH) holder).bind(msg);
        } else if (holder instanceof FileVH) {
            ((FileVH) holder).bind(msg);
        } else if (holder instanceof VoiceVH) {
            ((VoiceVH) holder).bind(msg);
        } else if (holder instanceof TextVH) {
            ((TextVH) holder).bind(msg);
        }
    }

    @NonNull
    private String formatStatusText(@NonNull Context ctx, @NonNull MessageEntity msg) {
        String status = msg.getStatus() != null ? msg.getStatus() : "";
        switch (status) {
            case "UPLOADING":
                Integer pct = uploadProgressMap.get(msg.getMessageId());
                return ctx.getString(R.string.msg_status_uploading, pct != null ? pct : 0);
            case "PENDING":
                return ctx.getString(R.string.msg_status_pending);
            case "FAILED":
                return ctx.getString(R.string.msg_status_failed);
            default:
                return ctx.getString(R.string.msg_status_sent);
        }
    }

    class TextVH extends RecyclerView.ViewHolder {
        private final ItemMessageTextBinding b;

        TextVH(ItemMessageTextBinding b) {
            super(b.getRoot());
            this.b = b;
        }

        void bind(@NonNull MessageEntity msg) {
            Context ctx = b.getRoot().getContext();
            b.tvContent.setText(msg.isRecalled() ? ctx.getString(R.string.msg_recalled) : msg.getContent());
            b.tvStatus.setText(msg.isRecalled() ? "" : formatStatusText(ctx, msg));
            b.getRoot().setOnClickListener(v -> {
                if ("FAILED".equals(msg.getStatus())) listener.onRetryClicked(msg);
            });
            b.getRoot().setOnLongClickListener(v -> {
                listener.onMessageLongClicked(msg);
                return true;
            });
        }
    }

    class ImageVH extends RecyclerView.ViewHolder {
        private final ItemMessageImageBinding b;

        ImageVH(ItemMessageImageBinding b) {
            super(b.getRoot());
            this.b = b;
        }

        void bind(@NonNull MessageEntity msg) {
            Context ctx = b.getRoot().getContext();
            Bitmap microThumb = ImageCompressor.decodeMicroThumbnail(msg.getThumbnailBase64());
            BitmapDrawable placeholder = microThumb != null ? new BitmapDrawable(ctx.getResources(), microThumb) : null;

            Object model = null;
            if (msg.getLocalCachePath() != null && new File(msg.getLocalCachePath()).exists()) {
                model = new File(msg.getLocalCachePath());
            } else if (msg.getMediaUrl() != null) {
                model = msg.getMediaUrl();
            }

            if (model != null) {
                Glide.with(ctx)
                        .load(model)
                        .placeholder(placeholder)
                        .diskCacheStrategy(DiskCacheStrategy.ALL)
                        .transform(new RoundedCorners(24))
                        .into(b.ivMessageImage);
            } else if (placeholder != null) {
                b.ivMessageImage.setImageDrawable(placeholder);
            }

            if ("UPLOADING".equals(msg.getStatus())) {
                Integer progress = uploadProgressMap.get(msg.getMessageId());
                int pct = progress != null ? progress : 0;
                b.progressImageUpload.setVisibility(View.VISIBLE);
                b.progressImageUpload.setProgressCompat(pct, true);
                b.tvUploadPercent.setVisibility(View.VISIBLE);
                b.tvUploadPercent.setText(pct + "%");
            } else {
                b.progressImageUpload.setVisibility(View.GONE);
                b.tvUploadPercent.setVisibility(View.GONE);
            }

            b.tvStatus.setText(formatStatusText(ctx, msg));
            b.getRoot().setOnClickListener(v -> {
                if ("FAILED".equals(msg.getStatus())) {
                    listener.onRetryClicked(msg);
                } else {
                    listener.onImageClicked(msg);
                }
            });
            b.getRoot().setOnLongClickListener(v -> {
                listener.onMessageLongClicked(msg);
                return true;
            });
        }
    }

    class FileVH extends RecyclerView.ViewHolder {
        private final ItemMessageFileBinding b;

        FileVH(ItemMessageFileBinding b) {
            super(b.getRoot());
            this.b = b;
        }

        void bind(@NonNull MessageEntity msg) {
            Context ctx = b.getRoot().getContext();
            b.tvFileName.setText(msg.getFileName() != null ? msg.getFileName() : "document");
            b.tvFileMeta.setText(MediaCachePolicy.formatBytesReadable(msg.getFileSize()));

            if ("UPLOADING".equals(msg.getStatus())) {
                Integer progress = uploadProgressMap.get(msg.getMessageId());
                int pct = progress != null ? progress : 0;
                b.progressFileUpload.setVisibility(View.VISIBLE);
                b.progressFileUpload.setProgressCompat(pct, true);
            } else {
                b.progressFileUpload.setVisibility(View.GONE);
            }

            b.tvStatus.setText(formatStatusText(ctx, msg));
            b.getRoot().setOnClickListener(v -> {
                if ("FAILED".equals(msg.getStatus())) {
                    listener.onRetryClicked(msg);
                } else {
                    listener.onFileClicked(msg);
                }
            });
            b.getRoot().setOnLongClickListener(v -> {
                listener.onMessageLongClicked(msg);
                return true;
            });
        }
    }

    class VoiceVH extends RecyclerView.ViewHolder {
        private final ItemMessageVoiceBinding b;

        VoiceVH(ItemMessageVoiceBinding b) {
            super(b.getRoot());
            this.b = b;
        }

        void bind(@NonNull MessageEntity msg) {
            Context ctx = b.getRoot().getContext();
            b.waveformView.setBars(WaveformCodec.decode(msg.getWaveformData()));

            String msgId = msg.getMessageId();
            boolean isCurrent = msgId.equals(activeVoiceMsgId);
            boolean isPlaying = isCurrent && activeVoicePlaying;
            b.btnPlayPauseVoice.setImageResource(isPlaying ? R.drawable.ic_pause : R.drawable.ic_play);
            b.btnSpeedToggle.setText(String.format(java.util.Locale.US, "%.1fx", currentSpeed));

            long totalMs = (isCurrent && activeVoiceDurationMs > 0) ? activeVoiceDurationMs : msg.getVoiceDurationMs();
            if (isCurrent && totalMs > 0) {
                b.waveformView.setProgressFraction((float) activeVoicePosMs / (float) totalMs);
                b.tvVoiceDuration.setText(
                        WaveformCodec.formatDuration(activeVoicePosMs) + " / " + WaveformCodec.formatDuration(totalMs)
                );
            } else {
                b.waveformView.setProgressFraction(0f);
                b.tvVoiceDuration.setText(WaveformCodec.formatDuration(totalMs));
            }

            b.btnPlayPauseVoice.setOnClickListener(v -> {
                String source = (msg.getLocalCachePath() != null && new File(msg.getLocalCachePath()).exists())
                        ? msg.getLocalCachePath()
                        : msg.getMediaUrl();
                if (source != null) {
                    voicePlayer.togglePlayPause(msgId, source);
                }
            });

            b.btnSpeedToggle.setOnClickListener(v -> voicePlayer.cycleSpeed());
            b.waveformView.setOnSeekListener(fraction -> voicePlayer.seekToFraction(msgId, fraction));

            b.tvStatus.setText(formatStatusText(ctx, msg));
            b.getRoot().setOnLongClickListener(v -> {
                listener.onMessageLongClicked(msg);
                return true;
            });
        }
    }

    private static final DiffUtil.ItemCallback<MessageEntity> DIFF_CALLBACK =
            new DiffUtil.ItemCallback<MessageEntity>() {
                @Override
                public boolean areItemsTheSame(@NonNull MessageEntity oldItem, @NonNull MessageEntity newItem) {
                    return oldItem.getMessageId().equals(newItem.getMessageId());
                }

                @Override
                public boolean areContentsTheSame(@NonNull MessageEntity oldItem, @NonNull MessageEntity newItem) {
                    return Objects.equals(oldItem.getStatus(), newItem.getStatus())
                            && Objects.equals(oldItem.getMediaUrl(), newItem.getMediaUrl())
                            && Objects.equals(oldItem.getLocalCachePath(), newItem.getLocalCachePath())
                            && oldItem.isRecalled() == newItem.isRecalled()
                            && Objects.equals(oldItem.getContent(), newItem.getContent());
                }
            };
}
