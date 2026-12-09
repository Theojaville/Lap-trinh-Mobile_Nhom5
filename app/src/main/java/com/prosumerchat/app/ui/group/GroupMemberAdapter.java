package com.prosumerchat.app.ui.group;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.widget.PopupMenu;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.ListAdapter;
import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.Glide;
import com.prosumerchat.app.R;
import com.prosumerchat.app.data.local.room.ChatMemberEntity;
import com.prosumerchat.app.data.remote.firebase.GroupRbacPolicy;
import com.prosumerchat.app.databinding.ItemGroupMemberBinding;

import java.util.Objects;

/**
 * GroupMemberAdapter — Hiển thị thành viên nhóm kèm vai trò RBAC & menu thao tác theo quyền (FR-04.01).
 */
public class GroupMemberAdapter extends ListAdapter<ChatMemberEntity, GroupMemberAdapter.MemberViewHolder> {

    public interface OnMemberActionListener {
        void onToggleModerator(@NonNull ChatMemberEntity member);
        void onTransferOwnership(@NonNull ChatMemberEntity member);
        void onRemoveMember(@NonNull ChatMemberEntity member);
    }

    private final OnMemberActionListener listener;
    @Nullable
    private String currentUserId;
    @NonNull
    private String currentUserRole = ChatMemberEntity.ROLE_MEMBER;

    public GroupMemberAdapter(@NonNull OnMemberActionListener listener) {
        super(DIFF_CALLBACK);
        this.listener = listener;
    }

    public void setActorContext(@Nullable String currentUserId, @NonNull String currentUserRole) {
        this.currentUserId = currentUserId;
        this.currentUserRole = GroupRbacPolicy.normalizeRole(currentUserRole);
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public MemberViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        ItemGroupMemberBinding binding = ItemGroupMemberBinding.inflate(
                LayoutInflater.from(parent.getContext()),
                parent,
                false
        );
        return new MemberViewHolder(binding);
    }

    @Override
    public void onBindViewHolder(@NonNull MemberViewHolder holder, int position) {
        holder.bind(getItem(position), currentUserId, currentUserRole, listener);
    }

    static class MemberViewHolder extends RecyclerView.ViewHolder {

        private final ItemGroupMemberBinding binding;

        MemberViewHolder(@NonNull ItemGroupMemberBinding binding) {
            super(binding.getRoot());
            this.binding = binding;
        }

        void bind(
                @NonNull ChatMemberEntity member,
                @Nullable String currentUserId,
                @NonNull String actorRole,
                @NonNull OnMemberActionListener listener
        ) {
            Context context = binding.getRoot().getContext();
            boolean isSelf = member.getUserId().equals(currentUserId);
            String name = member.getDisplayName();
            if (isSelf) {
                name = context.getString(R.string.group_member_you, name);
            }
            binding.tvGroupMemberName.setText(name);
            binding.tvGroupMemberRole.setText(formatRoleLabel(context, member.getRole()));

            if (member.getAvatarUrl() != null && !member.getAvatarUrl().trim().isEmpty()) {
                Glide.with(binding.ivGroupMemberAvatar)
                        .load(member.getAvatarUrl())
                        .placeholder(R.drawable.ic_person_placeholder)
                        .error(R.drawable.ic_person_placeholder)
                        .circleCrop()
                        .into(binding.ivGroupMemberAvatar);
            } else {
                Glide.with(binding.ivGroupMemberAvatar).clear(binding.ivGroupMemberAvatar);
                binding.ivGroupMemberAvatar.setImageResource(R.drawable.ic_person_placeholder);
            }

            boolean canManage = GroupRbacPolicy.canRemoveMember(actorRole, member.getRole(), isSelf)
                    || GroupRbacPolicy.canAssignModerator(actorRole, member.getRole(), isSelf)
                    || GroupRbacPolicy.canTransferOwnership(actorRole, isSelf);

            binding.btnGroupMemberMore.setVisibility(canManage ? View.VISIBLE : View.GONE);
            if (canManage) {
                binding.btnGroupMemberMore.setOnClickListener(v ->
                        showMemberMenu(v, member, isSelf, actorRole, listener)
                );
            }
        }

        private void showMemberMenu(
                @NonNull View anchor,
                @NonNull ChatMemberEntity member,
                boolean isSelf,
                @NonNull String actorRole,
                @NonNull OnMemberActionListener listener
        ) {
            Context context = anchor.getContext();
            PopupMenu menu = new PopupMenu(context, anchor);
            if (GroupRbacPolicy.canAssignModerator(actorRole, member.getRole(), isSelf)) {
                boolean isMod = ChatMemberEntity.ROLE_MODERATOR.equals(member.getRole());
                menu.getMenu().add(0, 1, 0,
                        isMod ? R.string.group_action_demote_mod : R.string.group_action_promote_mod);
            }
            if (GroupRbacPolicy.canTransferOwnership(actorRole, isSelf)) {
                menu.getMenu().add(0, 2, 1, R.string.group_action_transfer_owner);
            }
            if (GroupRbacPolicy.canRemoveMember(actorRole, member.getRole(), isSelf)) {
                menu.getMenu().add(0, 3, 2, R.string.group_action_remove_member);
            }
            menu.setOnMenuItemClickListener(item -> {
                if (item.getItemId() == 1) {
                    listener.onToggleModerator(member);
                    return true;
                }
                if (item.getItemId() == 2) {
                    listener.onTransferOwnership(member);
                    return true;
                }
                if (item.getItemId() == 3) {
                    listener.onRemoveMember(member);
                    return true;
                }
                return false;
            });
            menu.show();
        }

        @NonNull
        private String formatRoleLabel(@NonNull Context context, @NonNull String role) {
            if (ChatMemberEntity.ROLE_OWNER.equals(role)) {
                return context.getString(R.string.group_role_owner);
            }
            if (ChatMemberEntity.ROLE_MODERATOR.equals(role)) {
                return context.getString(R.string.group_role_moderator);
            }
            return context.getString(R.string.group_role_member);
        }
    }

    private static final DiffUtil.ItemCallback<ChatMemberEntity> DIFF_CALLBACK =
            new DiffUtil.ItemCallback<ChatMemberEntity>() {
                @Override
                public boolean areItemsTheSame(@NonNull ChatMemberEntity oldItem, @NonNull ChatMemberEntity newItem) {
                    return oldItem.getUserId().equals(newItem.getUserId());
                }

                @Override
                public boolean areContentsTheSame(@NonNull ChatMemberEntity oldItem, @NonNull ChatMemberEntity newItem) {
                    return Objects.equals(oldItem.getDisplayName(), newItem.getDisplayName())
                            && Objects.equals(oldItem.getRole(), newItem.getRole())
                            && Objects.equals(oldItem.getAvatarUrl(), newItem.getAvatarUrl());
                }
            };
}
