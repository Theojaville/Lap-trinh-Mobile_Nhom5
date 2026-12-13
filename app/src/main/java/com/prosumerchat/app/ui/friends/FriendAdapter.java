package com.prosumerchat.app.ui.friends;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.widget.PopupMenu;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.ListAdapter;
import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.Glide;
import com.google.android.material.color.MaterialColors;
import com.prosumerchat.app.R;
import com.prosumerchat.app.data.local.room.FriendEntity;
import com.prosumerchat.app.data.remote.firebase.PresenceModel;
import com.prosumerchat.app.data.remote.firebase.PublicProfileModel;
import com.prosumerchat.app.data.remote.firebase.PublicProfilePolicy;
import com.prosumerchat.app.databinding.ItemFriendBinding;
import com.prosumerchat.app.util.PresenceUiFormatter;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

/**
 * FriendAdapter — Adapter hiển thị danh sách bạn bè chính thức (status = ACCEPTED)
 * kèm trạng thái Online / Last seen realtime từ RTDB Presence.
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
    private Map<String, PresenceModel> presenceMap = Collections.emptyMap();
    private Map<String, String> nicknameMap = Collections.emptyMap();
    @NonNull
    private String viewerLastSeenPrivacy = PublicProfileModel.PRIVACY_EVERYONE;
    private Map<String, String> targetLastSeenPrivacyMap = Collections.emptyMap();

    public FriendAdapter(@NonNull OnFriendActionListener listener) {
        super(DIFF_CALLBACK);
        this.listener = listener;
    }

    /**
     * Cập nhật cài đặt quyền riêng tư privacy.lastSeen (FR-07.04) của người xem và các bạn bè,
     * chỉ refresh các hàng có trạng thái được phép xem thay đổi.
     */
    public void setPrivacyState(
            @Nullable String newViewerLastSeenPrivacy,
            @NonNull Map<String, String> newTargetPrivacyMap
    ) {
        String normalizedViewer = PublicProfilePolicy.normalizePrivacyLevel(newViewerLastSeenPrivacy);
        String oldViewer = this.viewerLastSeenPrivacy;
        Map<String, String> oldTargets = this.targetLastSeenPrivacyMap;

        this.viewerLastSeenPrivacy = normalizedViewer;
        this.targetLastSeenPrivacyMap = new HashMap<>(newTargetPrivacyMap);

        int count = getItemCount();
        for (int i = 0; i < count; i++) {
            String uid = getItem(i).getFriendUserId();
            boolean oldCanView = PublicProfilePolicy.canViewPresence(oldViewer, oldTargets.get(uid), true);
            boolean newCanView = PublicProfilePolicy.canViewPresence(normalizedViewer, this.targetLastSeenPrivacyMap.get(uid), true);
            if (oldCanView != newCanView) {
                notifyItemChanged(i);
            }
        }
    }

    /**
     * Cập nhật map trạng thái Online / Last seen từ RTDB, chỉ refresh các hàng có thay đổi.
     */
    public void setPresenceMap(@NonNull Map<String, PresenceModel> newPresenceMap) {
        Map<String, PresenceModel> oldMap = this.presenceMap;
        this.presenceMap = new HashMap<>(newPresenceMap);

        int count = getItemCount();
        for (int i = 0; i < count; i++) {
            String uid = getItem(i).getFriendUserId();
            if (!Objects.equals(oldMap.get(uid), this.presenceMap.get(uid))) {
                notifyItemChanged(i);
            }
        }
    }

    /**
     * Cập nhật map biệt danh (uid -> nickname) từ PublicProfileRepository,
     * chỉ refresh các hàng có biệt danh thay đổi.
     */
    public void setNicknameMap(@NonNull Map<String, String> newNicknameMap) {
        Map<String, String> oldMap = this.nicknameMap;
        this.nicknameMap = new HashMap<>(newNicknameMap);

        int count = getItemCount();
        for (int i = 0; i < count; i++) {
            String uid = getItem(i).getFriendUserId();
            if (!Objects.equals(oldMap.get(uid), this.nicknameMap.get(uid))) {
                notifyItemChanged(i);
            }
        }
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
        FriendEntity friend = getItem(position);
        String uid = friend.getFriendUserId();
        boolean canViewPresence = PublicProfilePolicy.canViewPresence(
                viewerLastSeenPrivacy,
                targetLastSeenPrivacyMap.get(uid),
                true
        );
        PresenceModel presence = canViewPresence ? presenceMap.get(uid) : null;
        String nickname = nicknameMap.get(uid);
        holder.bind(friend, presence, nickname, listener);
    }

    static class FriendViewHolder extends RecyclerView.ViewHolder {

        private final ItemFriendBinding binding;

        FriendViewHolder(@NonNull ItemFriendBinding binding) {
            super(binding.getRoot());
            this.binding = binding;
        }

        void bind(
                @NonNull FriendEntity friend,
                @Nullable PresenceModel presence,
                @Nullable String nickname,
                @NonNull OnFriendActionListener listener
        ) {
            Context context = binding.getRoot().getContext();
            String resolvedTitle = PublicProfilePolicy.resolvePrimaryTitle(
                    friend.getFriendDisplayName(),
                    nickname,
                    null,
                    friend.getFriendUserId()
            );
            binding.tvFriendName.setText(resolvedTitle);

            boolean isOnline = presence != null && presence.isOnline();
            binding.viewFriendOnlineDot.setVisibility(isOnline ? View.VISIBLE : View.GONE);

            int defaultSubtitleColor = MaterialColors.getColor(
                    binding.getRoot(),
                    com.google.android.material.R.attr.colorOnSurfaceVariant,
                    0
            );

            String presenceText = PresenceUiFormatter.formatPresenceText(context, presence);
            if (isOnline && presenceText != null) {
                binding.tvFriendSubtitle.setText(presenceText);
                binding.tvFriendSubtitle.setTextColor(ContextCompat.getColor(context, R.color.status_online));
                binding.tvFriendSubtitle.setVisibility(View.VISIBLE);
            } else if (presenceText != null) {
                binding.tvFriendSubtitle.setText(presenceText);
                binding.tvFriendSubtitle.setTextColor(defaultSubtitleColor);
                binding.tvFriendSubtitle.setVisibility(View.VISIBLE);
            } else {
                String subtitle = friend.getFriendBio();
                if (subtitle == null || subtitle.trim().isEmpty()) {
                    subtitle = friend.getFriendEmail();
                }
                if (subtitle != null && !subtitle.trim().isEmpty()) {
                    binding.tvFriendSubtitle.setText(subtitle);
                    binding.tvFriendSubtitle.setTextColor(defaultSubtitleColor);
                    binding.tvFriendSubtitle.setVisibility(View.VISIBLE);
                } else {
                    binding.tvFriendSubtitle.setVisibility(View.GONE);
                }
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
