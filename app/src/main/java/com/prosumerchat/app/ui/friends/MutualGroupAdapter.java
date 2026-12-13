package com.prosumerchat.app.ui.friends;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.ListAdapter;
import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.Glide;
import com.prosumerchat.app.R;
import com.prosumerchat.app.data.remote.firebase.MutualGroupItem;
import com.prosumerchat.app.databinding.ItemMutualGroupBinding;

/**
 * MutualGroupAdapter — Adapter hiển thị danh sách Nhóm chat chung trên PublicProfileActivity (FR-02.03).
 *
 * Phụ trách: Dev B (Friends & Search).
 */
public class MutualGroupAdapter extends ListAdapter<MutualGroupItem, MutualGroupAdapter.GroupViewHolder> {

    public MutualGroupAdapter() {
        super(DIFF_CALLBACK);
    }

    @NonNull
    @Override
    public GroupViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        ItemMutualGroupBinding binding = ItemMutualGroupBinding.inflate(
                LayoutInflater.from(parent.getContext()),
                parent,
                false
        );
        return new GroupViewHolder(binding);
    }

    @Override
    public void onBindViewHolder(@NonNull GroupViewHolder holder, int position) {
        holder.bind(getItem(position));
    }

    static class GroupViewHolder extends RecyclerView.ViewHolder {

        private final ItemMutualGroupBinding binding;

        GroupViewHolder(@NonNull ItemMutualGroupBinding binding) {
            super(binding.getRoot());
            this.binding = binding;
        }

        void bind(@NonNull MutualGroupItem item) {
            Context context = binding.getRoot().getContext();
            binding.tvGroupTitle.setText(item.getTitle());
            binding.tvGroupMembers.setText(
                    context.getString(R.string.public_profile_group_member_count, item.getMemberCount())
            );

            if (item.getAvatarUrl() != null && !item.getAvatarUrl().trim().isEmpty()) {
                Glide.with(context)
                        .load(item.getAvatarUrl())
                        .placeholder(R.drawable.ic_person_placeholder)
                        .error(R.drawable.ic_person_placeholder)
                        .circleCrop()
                        .into(binding.ivGroupAvatar);
            } else {
                Glide.with(context).clear(binding.ivGroupAvatar);
                binding.ivGroupAvatar.setImageResource(R.drawable.ic_person_placeholder);
            }
        }
    }

    private static final DiffUtil.ItemCallback<MutualGroupItem> DIFF_CALLBACK =
            new DiffUtil.ItemCallback<MutualGroupItem>() {
                @Override
                public boolean areItemsTheSame(@NonNull MutualGroupItem oldItem, @NonNull MutualGroupItem newItem) {
                    return oldItem.getChatId().equals(newItem.getChatId());
                }

                @Override
                public boolean areContentsTheSame(@NonNull MutualGroupItem oldItem, @NonNull MutualGroupItem newItem) {
                    return oldItem.equals(newItem);
                }
            };
}
