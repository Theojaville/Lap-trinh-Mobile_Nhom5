package com.prosumerchat.app.ui.search;

import android.content.res.ColorStateList;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.ListAdapter;
import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.Glide;
import com.google.android.material.color.MaterialColors;
import com.prosumerchat.app.R;
import com.prosumerchat.app.data.local.room.FriendEntity;
import com.prosumerchat.app.data.remote.firebase.UserSearchModel;
import com.prosumerchat.app.databinding.ItemUserSearchBinding;

import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

/**
 * UserSearchAdapter — Adapter hiển thị kết quả tìm kiếm người dùng theo tiền tố Firestore,
 * tự động đổi nút hành động (Kết bạn / Hủy lời mời / Chấp nhận / Bạn bè) theo trạng thái quan hệ.
 *
 * Phụ trách: Dev B (Friends & Search).
 */
public class UserSearchAdapter extends ListAdapter<UserSearchModel, UserSearchAdapter.SearchUserViewHolder> {

    public interface OnUserSearchActionListener {
        void onUserClick(@NonNull UserSearchModel user);
        void onAddFriendClick(@NonNull UserSearchModel user);
        void onCancelRequestClick(@NonNull UserSearchModel user);
        void onAcceptRequestClick(@NonNull UserSearchModel user);
    }

    private final OnUserSearchActionListener listener;
    private Set<String> pendingUserIds = Collections.emptySet();

    public UserSearchAdapter(@NonNull OnUserSearchActionListener listener) {
        super(DIFF_CALLBACK);
        this.listener = listener;
    }

    public void setPendingUserIds(@NonNull Set<String> newPendingIds) {
        Set<String> oldPending = this.pendingUserIds;
        this.pendingUserIds = new HashSet<>(newPendingIds);

        int count = getItemCount();
        for (int i = 0; i < count; i++) {
            String uid = getItem(i).getUid();
            if (oldPending.contains(uid) != this.pendingUserIds.contains(uid)) {
                notifyItemChanged(i);
            }
        }
    }

    @NonNull
    @Override
    public SearchUserViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        ItemUserSearchBinding binding = ItemUserSearchBinding.inflate(
                LayoutInflater.from(parent.getContext()),
                parent,
                false
        );
        return new SearchUserViewHolder(binding);
    }

    @Override
    public void onBindViewHolder(@NonNull SearchUserViewHolder holder, int position) {
        UserSearchModel item = getItem(position);
        boolean isPending = pendingUserIds.contains(item.getUid());
        holder.bind(item, isPending, listener);
    }

    static class SearchUserViewHolder extends RecyclerView.ViewHolder {

        private final ItemUserSearchBinding binding;

        SearchUserViewHolder(@NonNull ItemUserSearchBinding binding) {
            super(binding.getRoot());
            this.binding = binding;
        }

        void bind(
                @NonNull UserSearchModel user,
                boolean isPending,
                @NonNull OnUserSearchActionListener listener
        ) {
            binding.tvSearchUserName.setText(user.getDisplayName());

            String username = user.getUsername();
            String email = user.getEmail();
            StringBuilder subtitleBuilder = new StringBuilder();
            if (username != null && !username.trim().isEmpty()) {
                subtitleBuilder.append("@").append(username.trim());
            }
            if (email != null && !email.trim().isEmpty()) {
                if (subtitleBuilder.length() > 0) {
                    subtitleBuilder.append(" • ");
                }
                subtitleBuilder.append(email.trim());
            }
            if (subtitleBuilder.length() > 0) {
                binding.tvSearchUserEmail.setText(subtitleBuilder.toString());
                binding.tvSearchUserEmail.setVisibility(View.VISIBLE);
            } else {
                binding.tvSearchUserEmail.setVisibility(View.GONE);
            }

            String avatarUrl = user.getAvatarUrl();
            if (avatarUrl != null && !avatarUrl.trim().isEmpty()) {
                Glide.with(binding.ivSearchUserAvatar)
                        .load(avatarUrl)
                        .placeholder(R.drawable.ic_person_placeholder)
                        .error(R.drawable.ic_person_placeholder)
                        .circleCrop()
                        .into(binding.ivSearchUserAvatar);
            } else {
                Glide.with(binding.ivSearchUserAvatar).clear(binding.ivSearchUserAvatar);
                binding.ivSearchUserAvatar.setImageResource(R.drawable.ic_person_placeholder);
            }

            binding.getRoot().setOnClickListener(v -> listener.onUserClick(user));

            if (isPending) {
                binding.btnSearchUserAction.setVisibility(View.GONE);
                binding.tvSearchUserStatusBadge.setVisibility(View.GONE);
                binding.progressSearchUserAction.setVisibility(View.VISIBLE);
                return;
            }

            binding.progressSearchUserAction.setVisibility(View.GONE);
            bindStatusControls(user, listener);
        }

        private void bindStatusControls(
                @NonNull UserSearchModel user,
                @NonNull OnUserSearchActionListener listener
        ) {
            String status = user.getFriendshipStatus();
            View root = binding.getRoot();

            if (FriendEntity.STATUS_ACCEPTED.equals(status)) {
                binding.btnSearchUserAction.setVisibility(View.GONE);
                binding.tvSearchUserStatusBadge.setVisibility(View.VISIBLE);
                binding.tvSearchUserStatusBadge.setText(R.string.friends_status_accepted);
                return;
            }

            if (FriendEntity.STATUS_BLOCKED.equals(status)
                    || FriendEntity.STATUS_BLOCKED_BY_OTHER.equals(status)) {
                binding.btnSearchUserAction.setVisibility(View.GONE);
                binding.tvSearchUserStatusBadge.setVisibility(View.VISIBLE);
                binding.tvSearchUserStatusBadge.setText(R.string.friends_status_blocked);
                return;
            }

            binding.tvSearchUserStatusBadge.setVisibility(View.GONE);
            binding.btnSearchUserAction.setVisibility(View.VISIBLE);

            if (FriendEntity.STATUS_PENDING_SENT.equals(status)) {
                int bg = MaterialColors.getColor(root, com.google.android.material.R.attr.colorSecondaryContainer, 0);
                int fg = MaterialColors.getColor(root, com.google.android.material.R.attr.colorOnSecondaryContainer, 0);
                binding.btnSearchUserAction.setText(R.string.friends_action_cancel_request);
                binding.btnSearchUserAction.setBackgroundTintList(ColorStateList.valueOf(bg));
                binding.btnSearchUserAction.setTextColor(fg);
                binding.btnSearchUserAction.setOnClickListener(v -> listener.onCancelRequestClick(user));
            } else if (FriendEntity.STATUS_PENDING_RECEIVED.equals(status)) {
                int bg = MaterialColors.getColor(root, androidx.appcompat.R.attr.colorPrimary, 0);
                int fg = MaterialColors.getColor(root, com.google.android.material.R.attr.colorOnPrimary, 0);
                binding.btnSearchUserAction.setText(R.string.friends_action_accept);
                binding.btnSearchUserAction.setBackgroundTintList(ColorStateList.valueOf(bg));
                binding.btnSearchUserAction.setTextColor(fg);
                binding.btnSearchUserAction.setOnClickListener(v -> listener.onAcceptRequestClick(user));
            } else {
                int bg = MaterialColors.getColor(root, com.google.android.material.R.attr.colorPrimaryContainer, 0);
                int fg = MaterialColors.getColor(root, com.google.android.material.R.attr.colorOnPrimaryContainer, 0);
                binding.btnSearchUserAction.setText(R.string.friends_action_add);
                binding.btnSearchUserAction.setBackgroundTintList(ColorStateList.valueOf(bg));
                binding.btnSearchUserAction.setTextColor(fg);
                binding.btnSearchUserAction.setOnClickListener(v -> listener.onAddFriendClick(user));
            }
        }
    }

    private static final DiffUtil.ItemCallback<UserSearchModel> DIFF_CALLBACK =
            new DiffUtil.ItemCallback<UserSearchModel>() {
                @Override
                public boolean areItemsTheSame(@NonNull UserSearchModel oldItem, @NonNull UserSearchModel newItem) {
                    return oldItem.getUid().equals(newItem.getUid());
                }

                @Override
                public boolean areContentsTheSame(@NonNull UserSearchModel oldItem, @NonNull UserSearchModel newItem) {
                    return oldItem.equals(newItem);
                }
            };
}
