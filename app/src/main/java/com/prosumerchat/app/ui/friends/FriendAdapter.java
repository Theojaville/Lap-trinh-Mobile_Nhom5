package com.prosumerchat.app.ui.friends;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.appcompat.widget.PopupMenu;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.ListAdapter;
import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.Glide;
import com.prosumerchat.app.R;
import com.prosumerchat.app.data.local.room.FriendEntity;
import com.prosumerchat.app.databinding.ItemFriendBinding;

/**
 * FriendAdapter — Adapter hiển thị danh sách bạn bè chính thức (status = ACCEPTED).
 *
 * Phụ trách: Dev B (Friends & Search).
 */
public class FriendAdapter extends ListAdapter<FriendEntity, FriendAdapter.FriendViewHolder> {

    public interface OnFriendActionListener {
        void onFriendClick(@NonNull FriendEntity friend);
        void onChatClick(@NonNull FriendEntity friend);
        void onUnfriendClick(@NonNull FriendEntity friend);
        void onBlockClick(@NonNull FriendEntity friend);
    }

    private final OnFriendActionListener listener;

    public FriendAdapter(@NonNull OnFriendActionListener listener) {
        super(DIFF_CALLBACK);
        this.listener = listener;
    }

    @NonNull
    @Override
    public FriendViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        ItemFriendBinding binding = ItemFriendBinding.inflate(
                LayoutInflater.from(parent.getContext()),
                parent,
                false
        );
        return new FriendViewHolder(binding);
    }

    @Override
    public void onBindViewHolder(@NonNull FriendViewHolder holder, int position) {
        holder.bind(getItem(position), listener);
    }

    static class FriendViewHolder extends RecyclerView.ViewHolder {

        private final ItemFriendBinding binding;

        FriendViewHolder(@NonNull ItemFriendBinding binding) {
            super(binding.getRoot());
            this.binding = binding;
        }

        void bind(@NonNull FriendEntity friend, @NonNull OnFriendActionListener listener) {
            binding.tvFriendName.setText(friend.getFriendDisplayName());

            String subtitle = friend.getFriendBio();
            if (subtitle == null || subtitle.trim().isEmpty()) {
                subtitle = friend.getFriendEmail();
            }
            if (subtitle != null && !subtitle.trim().isEmpty()) {
                binding.tvFriendSubtitle.setText(subtitle);
                binding.tvFriendSubtitle.setVisibility(View.VISIBLE);
            } else {
                binding.tvFriendSubtitle.setVisibility(View.GONE);
            }

            String avatarUrl = friend.getFriendAvatarUrl();
            if (avatarUrl != null && !avatarUrl.trim().isEmpty()) {
                Glide.with(binding.ivFriendAvatar)
                        .load(avatarUrl)
                        .placeholder(R.drawable.ic_person_placeholder)
                        .error(R.drawable.ic_person_placeholder)
                        .circleCrop()
                        .into(binding.ivFriendAvatar);
            } else {
                Glide.with(binding.ivFriendAvatar).clear(binding.ivFriendAvatar);
                binding.ivFriendAvatar.setImageResource(R.drawable.ic_person_placeholder);
            }

            binding.getRoot().setOnClickListener(v -> listener.onFriendClick(friend));
            binding.btnFriendChat.setOnClickListener(v -> listener.onChatClick(friend));
            binding.btnFriendMore.setOnClickListener(v -> showMoreMenu(v, friend, listener));
        }

        private void showMoreMenu(
                @NonNull View anchor,
                @NonNull FriendEntity friend,
                @NonNull OnFriendActionListener listener
        ) {
            PopupMenu popup = new PopupMenu(anchor.getContext(), anchor);
            popup.getMenuInflater().inflate(R.menu.menu_friend_item, popup.getMenu());
            popup.setOnMenuItemClickListener(menuItem -> {
                int id = menuItem.getItemId();
                if (id == R.id.action_unfriend) {
                    listener.onUnfriendClick(friend);
                    return true;
                }
                if (id == R.id.action_block_user) {
                    listener.onBlockClick(friend);
                    return true;
                }
                return false;
            });
            popup.show();
        }
    }

    private static final DiffUtil.ItemCallback<FriendEntity> DIFF_CALLBACK =
            new DiffUtil.ItemCallback<FriendEntity>() {
                @Override
                public boolean areItemsTheSame(@NonNull FriendEntity oldItem, @NonNull FriendEntity newItem) {
                    return oldItem.getFriendshipId().equals(newItem.getFriendshipId());
                }

                @Override
                public boolean areContentsTheSame(@NonNull FriendEntity oldItem, @NonNull FriendEntity newItem) {
                    return oldItem.equals(newItem);
                }
            };
}
