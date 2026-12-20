package com.prosumerchat.app.ui.friends;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.ListAdapter;
import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.Glide;
import com.prosumerchat.app.R;
import com.prosumerchat.app.data.local.room.FriendEntity;
import com.prosumerchat.app.databinding.ItemBlockedUserBinding;

import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

/**
 * BlockedUserAdapter — Adapter hiển thị danh sách người dùng đã bị chặn kèm nút Bỏ chặn.
 *
 * Phụ trách: Dev B (Friends & Search).
 */
public class BlockedUserAdapter extends ListAdapter<FriendEntity, BlockedUserAdapter.BlockedViewHolder> {

    public interface OnUnblockClickListener {
        void onUnblockClick(@NonNull FriendEntity blockedUser);
    }

    private final OnUnblockClickListener listener;
    private Set<String> pendingFriendshipIds = Collections.emptySet();

    public BlockedUserAdapter(@NonNull OnUnblockClickListener listener) {
        super(DIFF_CALLBACK);
        this.listener = listener;
    }

    public void setPendingFriendshipIds(@NonNull Set<String> newPendingIds) {
        Set<String> oldPending = this.pendingFriendshipIds;
        this.pendingFriendshipIds = new HashSet<>(newPendingIds);

        int count = getItemCount();
        for (int i = 0; i < count; i++) {
            String key = getItem(i).getFriendshipId();
            if (oldPending.contains(key) != this.pendingFriendshipIds.contains(key)) {
                notifyItemChanged(i);
            }
        }
    }

    @NonNull
    @Override
    public BlockedViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        ItemBlockedUserBinding binding = ItemBlockedUserBinding.inflate(
                LayoutInflater.from(parent.getContext()),
                parent,
                false
        );
        return new BlockedViewHolder(binding);
    }

    @Override
    public void onBindViewHolder(@NonNull BlockedViewHolder holder, int position) {
        FriendEntity item = getItem(position);
        boolean isPending = pendingFriendshipIds.contains(item.getFriendshipId());
        holder.bind(item, isPending, listener);
    }

    static class BlockedViewHolder extends RecyclerView.ViewHolder {

        private final ItemBlockedUserBinding binding;

        BlockedViewHolder(@NonNull ItemBlockedUserBinding binding) {
            super(binding.getRoot());
            this.binding = binding;
        }

        void bind(
                @NonNull FriendEntity item,
                boolean isPending,
                @NonNull OnUnblockClickListener listener
        ) {
            binding.tvBlockedName.setText(item.getFriendDisplayName());

            String email = item.getFriendEmail();
            if (email != null && !email.trim().isEmpty()) {
                binding.tvBlockedEmail.setText(email.trim());
                binding.tvBlockedEmail.setVisibility(View.VISIBLE);
            } else {
                binding.tvBlockedEmail.setVisibility(View.GONE);
            }

            String avatarUrl = item.getFriendAvatarUrl();
            if (avatarUrl != null && !avatarUrl.trim().isEmpty()) {
                Glide.with(binding.ivBlockedAvatar)
                        .load(avatarUrl)
                        .placeholder(R.drawable.ic_person_placeholder)
                        .error(R.drawable.ic_person_placeholder)
                        .circleCrop()
                        .into(binding.ivBlockedAvatar);
            } else {
                Glide.with(binding.ivBlockedAvatar).clear(binding.ivBlockedAvatar);
                binding.ivBlockedAvatar.setImageResource(R.drawable.ic_person_placeholder);
            }

            binding.btnUnblockUser.setVisibility(isPending ? View.INVISIBLE : View.VISIBLE);
            binding.btnUnblockUser.setEnabled(!isPending);
            binding.progressUnblockUser.setVisibility(isPending ? View.VISIBLE : View.GONE);
            binding.btnUnblockUser.setOnClickListener(v -> listener.onUnblockClick(item));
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
