package com.prosumerchat.app.ui.group;

import android.view.LayoutInflater;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.ListAdapter;
import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.Glide;
import com.prosumerchat.app.R;
import com.prosumerchat.app.data.local.room.FriendEntity;
import com.prosumerchat.app.databinding.ItemSelectMemberBinding;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * SelectGroupMemberAdapter — Chọn bạn bè để tạo nhóm chat (FR-04.01).
 */
public class SelectGroupMemberAdapter extends ListAdapter<FriendEntity, SelectGroupMemberAdapter.MemberViewHolder> {

    public interface OnSelectionChangedListener {
        void onSelectionChanged(int selectedCount);
    }

    private final Set<String> selectedUserIds = new HashSet<>();
    private final OnSelectionChangedListener listener;

    public SelectGroupMemberAdapter(@NonNull OnSelectionChangedListener listener) {
        super(DIFF_CALLBACK);
        this.listener = listener;
    }

    @NonNull
    public List<String> getSelectedUserIds() {
        return new ArrayList<>(selectedUserIds);
    }

    @NonNull
    @Override
    public MemberViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        ItemSelectMemberBinding binding = ItemSelectMemberBinding.inflate(
                LayoutInflater.from(parent.getContext()),
                parent,
                false
        );
        return new MemberViewHolder(binding);
    }

    @Override
    public void onBindViewHolder(@NonNull MemberViewHolder holder, int position) {
        FriendEntity item = getItem(position);
        boolean selected = selectedUserIds.contains(item.getFriendUserId());
        holder.bind(item, selected, friend -> {
            String uid = friend.getFriendUserId();
            if (selectedUserIds.contains(uid)) {
                selectedUserIds.remove(uid);
            } else {
                selectedUserIds.add(uid);
            }
            notifyItemChanged(holder.getBindingAdapterPosition());
            listener.onSelectionChanged(selectedUserIds.size());
        });
    }

    interface OnItemToggleListener {
        void onToggle(@NonNull FriendEntity item);
    }

    static class MemberViewHolder extends RecyclerView.ViewHolder {

        private final ItemSelectMemberBinding binding;

        MemberViewHolder(@NonNull ItemSelectMemberBinding binding) {
            super(binding.getRoot());
            this.binding = binding;
        }

        void bind(@NonNull FriendEntity item, boolean selected, @NonNull OnItemToggleListener toggleListener) {
            binding.tvMemberName.setText(item.getFriendDisplayName());
            binding.cbMemberSelected.setChecked(selected);

            if (item.getFriendAvatarUrl() != null && !item.getFriendAvatarUrl().trim().isEmpty()) {
                Glide.with(binding.ivMemberAvatar)
                        .load(item.getFriendAvatarUrl())
                        .placeholder(R.drawable.ic_person_placeholder)
                        .error(R.drawable.ic_person_placeholder)
                        .circleCrop()
                        .into(binding.ivMemberAvatar);
            } else {
                Glide.with(binding.ivMemberAvatar).clear(binding.ivMemberAvatar);
                binding.ivMemberAvatar.setImageResource(R.drawable.ic_person_placeholder);
            }

            binding.getRoot().setOnClickListener(v -> toggleListener.onToggle(item));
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
