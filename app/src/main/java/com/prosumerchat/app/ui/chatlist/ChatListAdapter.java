package com.prosumerchat.app.ui.chatlist;

import android.content.Context;
import android.text.TextUtils;
import android.text.format.DateUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.ListAdapter;
import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.Glide;
import com.prosumerchat.app.R;
import com.prosumerchat.app.data.local.room.ChatEntity;
import com.prosumerchat.app.databinding.ItemChatBinding;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.Locale;
import java.util.Objects;

/**
 * ChatListAdapter — RecyclerView Adapter hiển thị danh sách hội thoại (FR-03.01).
 * Sử dụng ListAdapter + DiffUtil và ViewBinding (không dùng findViewById).
 */
public class ChatListAdapter extends ListAdapter<ChatEntity, ChatListAdapter.ChatViewHolder> {

    public interface OnChatActionListener {
        void onChatClick(@NonNull ChatEntity chat);
        void onChatLongClick(@NonNull ChatEntity chat, @NonNull View anchorView);
    }

    private final OnChatActionListener listener;

    public ChatListAdapter(@NonNull OnChatActionListener listener) {
        super(DIFF_CALLBACK);
        this.listener = listener;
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
                            && oldItem.isArchived() == newItem.isArchived()
                            && oldItem.isWorkTab() == newItem.isWorkTab()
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
    public void onBindViewHolder(@NonNull ChatViewHolder holder, int position) {
        holder.bind(getItem(position), listener);
    }

    static class ChatViewHolder extends RecyclerView.ViewHolder {

        private final ItemChatBinding binding;

        ChatViewHolder(@NonNull ItemChatBinding binding) {
            super(binding.getRoot());
            this.binding = binding;
        }

        void bind(@NonNull ChatEntity chat, @NonNull OnChatActionListener listener) {
            Context context = binding.getRoot().getContext();

            // 1. Title
            String title = !TextUtils.isEmpty(chat.getTitle()) ? chat.getTitle() : chat.getChatId();
            binding.tvChatTitle.setText(title);

            // 2. Avatar (Glide hoặc ký tự đầu tiên)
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
                binding.tvAvatarLetter.setText(title.substring(0, 1).toUpperCase(Locale.getDefault()));
            }

            // 3. Last message preview (FR-03.01: nếu isSecureMode = true hiển thị "🔒 Tin nhắn mật")
            if (chat.isSecureMode()) {
                binding.tvLastMessage.setText(R.string.secure_message_preview);
            } else if (!TextUtils.isEmpty(chat.getLastMessagePreview())) {
                if ("GROUP".equals(chat.getType()) && !TextUtils.isEmpty(chat.getLastMessageSenderName())) {
                    binding.tvLastMessage.setText(
                            chat.getLastMessageSenderName() + ": " + chat.getLastMessagePreview()
                    );
                } else {
                    binding.tvLastMessage.setText(chat.getLastMessagePreview());
                }
            } else {
                binding.tvLastMessage.setText("");
            }

            // 4. Relative timestamp
            binding.tvTimestamp.setText(formatTimestamp(chat.getLastMessageTimestamp()));

            // 5. Badges (Work, Mute, Pin, Unread)
            binding.ivBadgeWork.setVisibility(chat.isWorkTab() ? View.VISIBLE : View.GONE);
            binding.ivBadgeMute.setVisibility(chat.isMuted() ? View.VISIBLE : View.GONE);
            binding.ivBadgePin.setVisibility(chat.isPinned() ? View.VISIBLE : View.GONE);

            int unread = chat.getUnreadCount();
            if (unread > 0) {
                binding.tvUnreadBadge.setVisibility(View.VISIBLE);
                binding.tvUnreadBadge.setText(
                        unread > 99 ? context.getString(R.string.chat_unread_overflow) : String.valueOf(unread)
                );
            } else {
                binding.tvUnreadBadge.setVisibility(View.GONE);
            }

            // 6. Interactions
            binding.getRoot().setOnClickListener(v -> listener.onChatClick(chat));
            binding.getRoot().setOnLongClickListener(v -> {
                listener.onChatLongClick(chat, v);
                return true;
            });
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
