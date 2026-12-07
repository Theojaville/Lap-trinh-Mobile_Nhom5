package com.prosumerchat.app.ui.friends;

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
import com.prosumerchat.app.data.local.room.FriendEntity;
import com.prosumerchat.app.databinding.ItemFriendRequestBinding;

import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

/**
 * FriendRequestAdapter — Adapter hiển thị danh sách Lời mời kết bạn (Đã nhận & Đã gửi)
 * dùng ListAdapter + DiffUtil và quản lý trạng thái đang xử lý theo từng item.
 *
 * Phụ trách: Dev B (Friends & Search).
 */
public class FriendRequestAdapter extends ListAdapter<FriendEntity, FriendRequestAdapter.RequestViewHolder> {

    public interface OnRequestActionListener {
        void onUserClick(@NonNull FriendEntity request);
        void onAcceptClick(@NonNull FriendEntity request);
        void onDeclineClick(@NonNull FriendEntity request);
        void onCancelOutgoingClick(@NonNull FriendEntity request);
    }

    private final OnRequestActionListener listener;
    private Set<String> pendingIds = Collections.emptySet();

    public FriendRequestAdapter(@NonNull OnRequestActionListener listener) {
        super(DIFF_CALLBACK);
        this.listener = listener;
    }

    public void setPendingIds(@NonNull Set<String> newPendingIds) {
        Set<String> oldPending = this.pendingIds;
        this.pendingIds = new HashSet<>(newPendingIds);

        // Chỉ cập nhật lại các hàng có trạng thái pending thay đổi
        int count = getItemCount();
        for (int i = 0; i < count; i++) {
            String id = getItem(i).getFriendshipId();
            if (oldPending.contains(id) != this.pendingIds.contains(id)) {
                notifyItemChanged(i);
            }
        }
    }

    @NonNull
    @Override
    public RequestViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        ItemFriendRequestBinding binding = ItemFriendRequestBinding.inflate(
                LayoutInflater.from(parent.getContext()),
                parent,
                false
        );
        return new RequestViewHolder(binding);
    }

    @Override
    public void onBindViewHolder(@NonNull RequestViewHolder holder, int position) {
        FriendEntity item = getItem(position);
        boolean isPending = pendingIds.contains(item.getFriendshipId());
        holder.bind(item, isPending, listener);
    }

    static class RequestViewHolder extends RecyclerView.ViewHolder {

        private final ItemFriendRequestBinding binding;

        RequestViewHolder(@NonNull ItemFriendRequestBinding binding) {
            super(binding.getRoot());
            this.binding = binding;
        }

        void bind(
                @NonNull FriendEntity item,
                boolean isPending,
                @NonNull OnRequestActionListener listener
        ) {
            binding.tvRequestName.setText(item.getFriendDisplayName());

            String subtitle = item.getFriendEmail();
            if (subtitle == null || subtitle.trim().isEmpty()) {
                subtitle = item.getFriendBio();
            }
            if (subtitle != null && !subtitle.trim().isEmpty()) {
                binding.tvRequestSubtitle.setText(subtitle);
                binding.tvRequestSubtitle.setVisibility(View.VISIBLE);
            } else {
                binding.tvRequestSubtitle.setVisibility(View.GONE);
            }

            long timestamp = item.getUpdatedAt() > 0 ? item.getUpdatedAt() : item.getCreatedAt();
            if (timestamp > 0) {
                CharSequence relativeTime = DateUtils.getRelativeTimeSpanString(
                        timestamp,
                        System.currentTimeMillis(),
                        DateUtils.MINUTE_IN_MILLIS,
                        DateUtils.FORMAT_ABBREV_RELATIVE
                );
                binding.tvRequestTime.setText(relativeTime);
                binding.tvRequestTime.setVisibility(View.VISIBLE);
            } else {
                binding.tvRequestTime.setVisibility(View.GONE);
            }

            // Load ảnh đại diện bằng Glide, tránh hiển thị nhầm ảnh khi tái sử dụng ViewHolder
            String avatarUrl = item.getFriendAvatarUrl();
            if (avatarUrl != null && !avatarUrl.trim().isEmpty()) {
                Glide.with(binding.ivRequestAvatar)
                        .load(avatarUrl)
                        .placeholder(R.drawable.ic_person_placeholder)
                        .error(R.drawable.ic_person_placeholder)
                        .circleCrop()
                        .into(binding.ivRequestAvatar);
            } else {
                Glide.with(binding.ivRequestAvatar).clear(binding.ivRequestAvatar);
                binding.ivRequestAvatar.setImageResource(R.drawable.ic_person_placeholder);
            }

            boolean isIncoming = item.isPendingReceived();
            binding.tvOutgoingStatusLabel.setVisibility(isIncoming ? View.GONE : View.VISIBLE);

            if (isPending) {
                binding.layoutIncomingActions.setVisibility(View.GONE);
                binding.layoutOutgoingActions.setVisibility(View.GONE);
                binding.progressRequestAction.setVisibility(View.VISIBLE);
            } else {
                binding.progressRequestAction.setVisibility(View.GONE);
                binding.layoutIncomingActions.setVisibility(isIncoming ? View.VISIBLE : View.GONE);
                binding.layoutOutgoingActions.setVisibility(isIncoming ? View.GONE : View.VISIBLE);
            }

            binding.btnAcceptRequest.setEnabled(!isPending);
            binding.btnDeclineRequest.setEnabled(!isPending);
            binding.btnCancelRequest.setEnabled(!isPending);

            binding.getRoot().setOnClickListener(v -> listener.onUserClick(item));
            binding.btnAcceptRequest.setOnClickListener(v -> listener.onAcceptClick(item));
            binding.btnDeclineRequest.setOnClickListener(v -> listener.onDeclineClick(item));
            binding.btnCancelRequest.setOnClickListener(v -> listener.onCancelOutgoingClick(item));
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
