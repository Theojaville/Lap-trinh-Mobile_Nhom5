package com.prosumerchat.app.ui.chatdetail;

import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.Glide;
import com.prosumerchat.app.R;
import com.prosumerchat.app.data.local.room.ChatEntity;
import com.prosumerchat.app.databinding.ItemForwardTargetChatBinding;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * ForwardTargetAdapter — Danh sách hội thoại đích trong ForwardMessageBottomSheet.
 */
public class ForwardTargetAdapter extends RecyclerView.Adapter<ForwardTargetAdapter.TargetViewHolder> {

    public interface OnSendTargetListener {
        void onSendToTarget(@NonNull ChatEntity chat);
    }

    private final OnSendTargetListener listener;
    private final List<ChatEntity> items = new ArrayList<>();
    private final Set<String> sentChatIds = new HashSet<>();

    public ForwardTargetAdapter(@NonNull OnSendTargetListener listener) {
        this.listener = listener;
    }

    public void submitList(@NonNull List<ChatEntity> newItems) {
        items.clear();
        items.addAll(newItems);
        notifyDataSetChanged();
    }

    public void markSent(@NonNull String chatId) {
        if (sentChatIds.add(chatId)) {
            for (int i = 0; i < items.size(); i++) {
                if (chatId.equals(items.get(i).getChatId())) {
                    notifyItemChanged(i);
                    break;
                }
            }
        }
    }

    @NonNull
    @Override
    public TargetViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        ItemForwardTargetChatBinding binding = ItemForwardTargetChatBinding.inflate(
                LayoutInflater.from(parent.getContext()),
                parent,
                false
        );
        return new TargetViewHolder(binding);
    }

    @Override
    public void onBindViewHolder(@NonNull TargetViewHolder holder, int position) {
        ChatEntity chat = items.get(position);
        boolean alreadySent = sentChatIds.contains(chat.getChatId());
        holder.bind(chat, alreadySent, listener);
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    static class TargetViewHolder extends RecyclerView.ViewHolder {

        private final ItemForwardTargetChatBinding binding;

        TargetViewHolder(@NonNull ItemForwardTargetChatBinding binding) {
            super(binding.getRoot());
            this.binding = binding;
        }

        void bind(@NonNull ChatEntity chat,
                  boolean alreadySent,
                  @NonNull OnSendTargetListener listener) {
            String title = !TextUtils.isEmpty(chat.getTitle()) ? chat.getTitle() : chat.getChatId();
            binding.tvTargetTitle.setText(title);

            if ("GROUP".equals(chat.getType())) {
                binding.tvTargetSubtitle.setVisibility(View.VISIBLE);
                binding.tvTargetSubtitle.setText(R.string.otter_filter_groups);
            } else {
                binding.tvTargetSubtitle.setVisibility(View.GONE);
            }

            if (!TextUtils.isEmpty(chat.getAvatarUrl())) {
                binding.tvTargetInitials.setVisibility(View.GONE);
                binding.ivTargetAvatar.setVisibility(View.VISIBLE);
                Glide.with(binding.ivTargetAvatar).load(chat.getAvatarUrl()).circleCrop().into(binding.ivTargetAvatar);
            } else {
                binding.ivTargetAvatar.setVisibility(View.GONE);
                binding.tvTargetInitials.setVisibility(View.VISIBLE);
                binding.tvTargetInitials.setText(extractInitials(title));
            }

            if (alreadySent) {
                binding.btnForwardSend.setEnabled(false);
                binding.btnForwardSend.setBackgroundResource(R.drawable.bg_otter_pill_inner);
                binding.btnForwardSend.setText(R.string.msg_forward_sent);
                binding.btnForwardSend.setTextColor(
                        ContextCompat.getColor(binding.getRoot().getContext(), R.color.otter_text_secondary));
                binding.btnForwardSend.setOnClickListener(null);
            } else {
                binding.btnForwardSend.setEnabled(true);
                binding.btnForwardSend.setBackgroundResource(R.drawable.bg_otter_pill_active);
                binding.btnForwardSend.setText(R.string.msg_forward_send);
                binding.btnForwardSend.setTextColor(android.graphics.Color.WHITE);
                binding.btnForwardSend.setOnClickListener(v -> listener.onSendToTarget(chat));
            }
        }

        @NonNull
        private static String extractInitials(@NonNull String title) {
            String trimmed = title.trim();
            if (trimmed.isEmpty()) {
                return "?";
            }
            String[] parts = trimmed.split("\\s+");
            if (parts.length == 1) {
                return parts[0].substring(0, Math.min(2, parts[0].length())).toUpperCase();
            }
            return (parts[0].substring(0, 1) + parts[parts.length - 1].substring(0, 1)).toUpperCase();
        }
    }
}
