package com.prosumerchat.app.ui.chatlist;

import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.text.format.DateUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.ColorInt;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.graphics.ColorUtils;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.ListAdapter;
import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.Glide;
import com.google.android.material.color.MaterialColors;
import com.prosumerchat.app.R;
import com.prosumerchat.app.call.model.CallMessageCodec;
import com.prosumerchat.app.data.local.room.ChatEntity;
import com.prosumerchat.app.data.local.room.ChatTagEntity;
import com.prosumerchat.app.databinding.ItemChatBinding;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * ChatListAdapter — RecyclerView Adapter hiển thị danh sách hội thoại:
 * - Icon ghim nhỏ & icon chuông gạch chéo nhỏ cạnh tên cuộc trò chuyện.
 * - Nút "..." (3 chấm) ở cuối dòng mở dropdown menu gom đủ 6 tác vụ.
 * - Chế độ chọn nhiều (Multi-Select): chuyển avatar sang vòng tròn / dấu tick chọn.
 * - Hiển thị chip nhãn màu dưới preview tin nhắn.
 */
public class ChatListAdapter extends ListAdapter<ChatEntity, ChatListAdapter.ChatViewHolder> {

    public interface OnChatActionListener {
        void onChatClick(@NonNull ChatEntity chat);
        void onChatMoreClick(@NonNull ChatEntity chat, @NonNull View anchorView);
        void onChatToggleSelect(@NonNull ChatEntity chat);
    }

    private static final String PAYLOAD_ONLINE_STATUS = "payload_online_status";
    private static final String PAYLOAD_CHAT_TAGS = "payload_chat_tags";
    private static final String PAYLOAD_SELECTION = "payload_selection";
    private static final int MAX_VISIBLE_TAG_CHIPS = 3;

    private final OnChatActionListener listener;
    private Map<String, Boolean> onlineStatusMap = Collections.emptyMap();
    private Map<String, List<ChatTagEntity>> chatTagsMap = Collections.emptyMap();
    private boolean multiSelectMode = false;
    private Set<String> selectedChatIds = Collections.emptySet();

    public ChatListAdapter(@NonNull OnChatActionListener listener) {
        super(DIFF_CALLBACK);
        this.listener = listener;
    }

    public void setOnlineStatusMap(@NonNull Map<String, Boolean> newMap) {
        Map<String, Boolean> oldMap = this.onlineStatusMap;
        this.onlineStatusMap = new HashMap<>(newMap);

        int count = getItemCount();
        for (int i = 0; i < count; i++) {
            String chatId = getItem(i).getChatId();
            boolean wasOnline = Boolean.TRUE.equals(oldMap.get(chatId));
            boolean isOnline = Boolean.TRUE.equals(this.onlineStatusMap.get(chatId));
            if (wasOnline != isOnline) {
                notifyItemChanged(i, PAYLOAD_ONLINE_STATUS);
            }
        }
    }

    public void setChatTagsMap(@NonNull Map<String, List<ChatTagEntity>> newMap) {
        Map<String, List<ChatTagEntity>> oldMap = this.chatTagsMap;
        this.chatTagsMap = new HashMap<>(newMap);

        int count = getItemCount();
        for (int i = 0; i < count; i++) {
            String chatId = getItem(i).getChatId();
            List<ChatTagEntity> oldTags = oldMap.get(chatId);
            List<ChatTagEntity> newTags = this.chatTagsMap.get(chatId);
            if (!Objects.equals(oldTags, newTags)) {
                notifyItemChanged(i, PAYLOAD_CHAT_TAGS);
            }
        }
    }

    public void setSelectionState(boolean multiSelect, @NonNull Set<String> selectedIds) {
        boolean modeChanged = this.multiSelectMode != multiSelect;
        Set<String> oldSelected = this.selectedChatIds;
        this.multiSelectMode = multiSelect;
        this.selectedChatIds = new HashSet<>(selectedIds);

        int count = getItemCount();
        if (modeChanged) {
            if (count > 0) {
                notifyItemRangeChanged(0, count, PAYLOAD_SELECTION);
            }
            return;
        }
        for (int i = 0; i < count; i++) {
            String chatId = getItem(i).getChatId();
            if (oldSelected.contains(chatId) != this.selectedChatIds.contains(chatId)) {
                notifyItemChanged(i, PAYLOAD_SELECTION);
            }
        }
    }

    private static final DiffUtil.ItemCallback<ChatEntity> DIFF_CALLBACK =
            new DiffUtil.ItemCallback<ChatEntity>() {
                @Override
                public boolean areItemsTheSame(@NonNull ChatEntity oldItem, @NonNull ChatEntity newItem) {
                    return oldItem.getChatId().equals(newItem.getChatId());
                }

                @Override
                public boolean areContentsTheSame(@NonNull ChatEntity oldItem, @NonNull ChatEntity newItem) {
                    return Objects.equals(oldItem.getTitle(), newItem.getTitle())
                            && Objects.equals(oldItem.getAvatarUrl(), newItem.getAvatarUrl())
                            && Objects.equals(oldItem.getLastMessagePreview(), newItem.getLastMessagePreview())
                            && Objects.equals(oldItem.getLastMessageSenderName(), newItem.getLastMessageSenderName())
                            && oldItem.getLastMessageTimestamp() == newItem.getLastMessageTimestamp()
                            && oldItem.getUnreadCount() == newItem.getUnreadCount()
                            && oldItem.isPinned() == newItem.isPinned()
                            && oldItem.isMuted() == newItem.isMuted()
                            && oldItem.getMutedUntil() == newItem.getMutedUntil()
                            && oldItem.isArchived() == newItem.isArchived()
                            && oldItem.isSecureMode() == newItem.isSecureMode();
                }
            };

    @NonNull
    @Override
    public ChatViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        ItemChatBinding binding = ItemChatBinding.inflate(
                LayoutInflater.from(parent.getContext()),
                parent,
                false
        );
        return new ChatViewHolder(binding);
    }

    @Override
    public void onBindViewHolder(@NonNull ChatViewHolder holder, int position, @NonNull List<Object> payloads) {
        if (!payloads.isEmpty()) {
            ChatEntity chat = getItem(position);
            boolean handled = false;
            if (payloads.contains(PAYLOAD_ONLINE_STATUS)) {
                boolean isOnline = !multiSelectMode && "DIRECT".equals(chat.getType())
                        && Boolean.TRUE.equals(onlineStatusMap.get(chat.getChatId()));
                holder.bindOnlineDot(isOnline);
                handled = true;
            }
            if (payloads.contains(PAYLOAD_CHAT_TAGS)) {
                holder.bindTags(chatTagsMap.get(chat.getChatId()));
                handled = true;
            }
            if (payloads.contains(PAYLOAD_SELECTION)) {
                boolean selected = multiSelectMode && selectedChatIds.contains(chat.getChatId());
                holder.bindSelectionUi(chat, multiSelectMode, selected, listener);
                boolean isOnline = !multiSelectMode && "DIRECT".equals(chat.getType())
                        && Boolean.TRUE.equals(onlineStatusMap.get(chat.getChatId()));
                holder.bindOnlineDot(isOnline);
                handled = true;
            }
            if (handled) {
                return;
            }
        }
        onBindViewHolder(holder, position);
    }

    @Override
    public void onBindViewHolder(@NonNull ChatViewHolder holder, int position) {
        ChatEntity chat = getItem(position);
        boolean isOnline = !multiSelectMode && "DIRECT".equals(chat.getType())
                && Boolean.TRUE.equals(onlineStatusMap.get(chat.getChatId()));
        boolean isSelected = multiSelectMode && selectedChatIds.contains(chat.getChatId());
        holder.bind(chat, isOnline, chatTagsMap.get(chat.getChatId()), multiSelectMode, isSelected, listener);
    }

    static class ChatViewHolder extends RecyclerView.ViewHolder {

        private final ItemChatBinding binding;

        ChatViewHolder(@NonNull ItemChatBinding binding) {
            super(binding.getRoot());
            this.binding = binding;
        }

        void bindOnlineDot(boolean isOnline) {
            binding.viewOnlineDot.setVisibility(isOnline ? View.VISIBLE : View.GONE);
        }

        void bindSelectionUi(@NonNull ChatEntity chat,
                             boolean multiSelectMode,
                             boolean isSelected,
                             @NonNull OnChatActionListener listener) {
            if (multiSelectMode) {
                binding.btnChatMore.setVisibility(View.GONE);
                binding.layoutSelectChecked.setVisibility(isSelected ? View.VISIBLE : View.GONE);
                binding.viewSelectRing.setVisibility(isSelected ? View.GONE : View.VISIBLE);
                if (isSelected) {
                    @ColorInt int highlight = MaterialColors.getColor(
                            binding.getRoot(), com.google.android.material.R.attr.colorPrimaryContainer);
                    binding.getRoot().setBackgroundColor(ColorUtils.setAlphaComponent(highlight, 90));
                } else {
                    restoreSelectableBackground();
                }
                binding.getRoot().setOnClickListener(v -> listener.onChatToggleSelect(chat));
            } else {
                binding.btnChatMore.setVisibility(View.VISIBLE);
                binding.layoutSelectChecked.setVisibility(View.GONE);
                binding.viewSelectRing.setVisibility(View.GONE);
                restoreSelectableBackground();
                binding.getRoot().setOnClickListener(v -> listener.onChatClick(chat));
                binding.btnChatMore.setOnClickListener(v -> listener.onChatMoreClick(chat, v));
            }
        }

        private void restoreSelectableBackground() {
            binding.getRoot().setBackgroundResource(R.drawable.bg_otter_row_rounded);
        }

        void bindTags(@Nullable List<ChatTagEntity> tags) {
            LinearLayout container = binding.layoutChatTags;
            container.removeAllViews();
            if (tags == null || tags.isEmpty()) {
                container.setVisibility(View.GONE);
                return;
            }
            container.setVisibility(View.VISIBLE);
            Context context = container.getContext();
            float density = context.getResources().getDisplayMetrics().density;
            int visibleCount = Math.min(tags.size(), MAX_VISIBLE_TAG_CHIPS);
            @ColorInt int textColor = MaterialColors.getColor(
                    container, com.google.android.material.R.attr.colorOnSurface);

            for (int i = 0; i < visibleCount; i++) {
                ChatTagEntity tag = tags.get(i);
                container.addView(buildTagChip(context, density, tag.getName(), tag.getColorInt(), textColor));
            }
            if (tags.size() > MAX_VISIBLE_TAG_CHIPS) {
                int extra = tags.size() - MAX_VISIBLE_TAG_CHIPS;
                @ColorInt int outlineColor = MaterialColors.getColor(
                        container, com.google.android.material.R.attr.colorOutline);
                container.addView(buildTagChip(context, density, "+" + extra, outlineColor, textColor));
            }
        }

        @NonNull
        private static View buildTagChip(@NonNull Context context,
                                         float density,
                                         @NonNull String label,
                                         @ColorInt int tagColor,
                                         @ColorInt int textColor) {
            LinearLayout chip = new LinearLayout(context);
            chip.setOrientation(LinearLayout.HORIZONTAL);
            chip.setGravity(Gravity.CENTER_VERTICAL);

            int padH = Math.round(7 * density);
            int padV = Math.round(2 * density);
            chip.setPadding(padH, padV, padH, padV);

            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
            );
            lp.setMarginEnd(Math.round(6 * density));
            chip.setLayoutParams(lp);

            GradientDrawable bg = new GradientDrawable();
            bg.setShape(GradientDrawable.RECTANGLE);
            bg.setCornerRadius(10 * density);
            bg.setColor(ColorUtils.setAlphaComponent(tagColor, 36));
            bg.setStroke(Math.max(1, Math.round(density)), ColorUtils.setAlphaComponent(tagColor, 100));
            chip.setBackground(bg);

            View dot = new View(context);
            int dotSize = Math.round(6 * density);
            LinearLayout.LayoutParams dotLp = new LinearLayout.LayoutParams(dotSize, dotSize);
            dotLp.setMarginEnd(Math.round(4 * density));
            dot.setLayoutParams(dotLp);
            GradientDrawable dotBg = new GradientDrawable();
            dotBg.setShape(GradientDrawable.OVAL);
            dotBg.setColor(tagColor);
            dot.setBackground(dotBg);
            chip.addView(dot);

            TextView tv = new TextView(context);
            tv.setText(label);
            tv.setTextColor(textColor);
            tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
            tv.setMaxLines(1);
            tv.setEllipsize(TextUtils.TruncateAt.END);
            chip.addView(tv);

            return chip;
        }

        void bind(@NonNull ChatEntity chat,
                  boolean isOnline,
                  @Nullable List<ChatTagEntity> tags,
                  boolean multiSelectMode,
                  boolean isSelected,
                  @NonNull OnChatActionListener listener) {
            Context context = binding.getRoot().getContext();

            // 1. Title + icon ghim nhỏ + icon chuông gạch chéo nhỏ cạnh tên
            String title = !TextUtils.isEmpty(chat.getTitle()) ? chat.getTitle() : chat.getChatId();
            binding.tvChatTitle.setText(title);
            binding.ivBadgePin.setVisibility(chat.isPinned() ? View.VISIBLE : View.GONE);
            binding.ivBadgeMute.setVisibility(
                    chat.isEffectivelyMuted(System.currentTimeMillis()) ? View.VISIBLE : View.GONE
            );

            // 2. Avatar + Chấm xanh Online
            bindOnlineDot(isOnline);
            if (!TextUtils.isEmpty(chat.getAvatarUrl())) {
                binding.tvAvatarLetter.setVisibility(View.GONE);
                binding.ivAvatar.setVisibility(View.VISIBLE);
                Glide.with(binding.ivAvatar)
                        .load(chat.getAvatarUrl())
                        .circleCrop()
                        .into(binding.ivAvatar);
            } else {
                Glide.with(binding.ivAvatar).clear(binding.ivAvatar);
                binding.ivAvatar.setVisibility(View.GONE);
                binding.tvAvatarLetter.setVisibility(View.VISIBLE);
                binding.tvAvatarLetter.setText(extractInitials(title));
            }

            // 3. Last message preview
            boolean isGroup = "GROUP".equals(chat.getType());
            String rawPreview = chat.getLastMessagePreview();
            String displayPreview = CallMessageCodec.isEncodedCallContent(rawPreview)
                    ? CallMessageCodec.formatSummary(
                            rawPreview,
                            false,
                            Locale.getDefault().getLanguage().startsWith("vi"))
                    : rawPreview;
            if (!isGroup && chat.isSecureMode()) {
                binding.tvLastMessage.setText(R.string.secure_message_preview);
            } else if (!TextUtils.isEmpty(displayPreview)) {
                if (isGroup && !TextUtils.isEmpty(chat.getLastMessageSenderName())) {
                    binding.tvLastMessage.setText(
                            chat.getLastMessageSenderName() + ": " + displayPreview
                    );
                } else {
                    binding.tvLastMessage.setText(displayPreview);
                }
            } else {
                binding.tvLastMessage.setText("");
            }

            // 4. Relative timestamp + Unread emphasis (OTTER spec: accent-blue time & primary preview when unread)
            binding.tvTimestamp.setText(formatTimestamp(chat.getLastMessageTimestamp()));
            int unread = chat.getUnreadCount();
            boolean isUnread = unread > 0;
            binding.tvTimestamp.setTextColor(
                    androidx.core.content.ContextCompat.getColor(
                            context,
                            isUnread ? R.color.otter_accent_blue : R.color.otter_text_secondary
                    )
            );
            binding.tvLastMessage.setTextColor(
                    androidx.core.content.ContextCompat.getColor(
                            context,
                            isUnread ? R.color.otter_text_primary : R.color.otter_text_secondary
                    )
            );

            // 5. Unread badge
            if (isUnread) {
                binding.tvUnreadBadge.setVisibility(View.VISIBLE);
                binding.tvUnreadBadge.setText(
                        unread > 99 ? context.getString(R.string.chat_unread_overflow) : String.valueOf(unread)
                );
            } else {
                binding.tvUnreadBadge.setVisibility(View.GONE);
            }

            // 6. Colored tag chips
            bindTags(tags);

            // 7. Selection UI & Interactions (chỉ bấm nút "..." mở dropdown, không gắn long-press menu)
            binding.getRoot().setOnLongClickListener(null);
            bindSelectionUi(chat, multiSelectMode, isSelected, listener);
        }

        @NonNull
        private static String extractInitials(@NonNull String name) {
            String trimmed = name.trim();
            if (trimmed.isEmpty()) {
                return "?";
            }
            String[] parts = trimmed.split("\\s+");
            if (parts.length == 1) {
                return parts[0].substring(0, Math.min(2, parts[0].length())).toUpperCase(Locale.getDefault());
            }
            String first = parts[0].isEmpty() ? "" : parts[0].substring(0, 1);
            String last = parts[parts.length - 1].isEmpty() ? "" : parts[parts.length - 1].substring(0, 1);
            return (first + last).toUpperCase(Locale.getDefault());
        }

        private String formatTimestamp(long timestamp) {
            if (timestamp <= 0L) {
                return "";
            }
            if (DateUtils.isToday(timestamp)) {
                return new SimpleDateFormat("HH:mm", Locale.getDefault()).format(new Date(timestamp));
            }
            Calendar yesterday = Calendar.getInstance();
            yesterday.add(Calendar.DAY_OF_YEAR, -1);
            Calendar msgCal = Calendar.getInstance();
            msgCal.setTimeInMillis(timestamp);
            if (yesterday.get(Calendar.YEAR) == msgCal.get(Calendar.YEAR)
                    && yesterday.get(Calendar.DAY_OF_YEAR) == msgCal.get(Calendar.DAY_OF_YEAR)) {
                return "Hôm qua";
            }
            return new SimpleDateFormat("dd/MM", Locale.getDefault()).format(new Date(timestamp));
        }
    }
}
