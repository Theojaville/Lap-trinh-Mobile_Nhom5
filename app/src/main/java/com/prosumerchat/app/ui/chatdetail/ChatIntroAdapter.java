package com.prosumerchat.app.ui.chatdetail;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.prosumerchat.app.R;
import com.prosumerchat.app.databinding.ItemChatIntroBinding;

/**
 * Khối mở đầu cuộc trò chuyện theo thiết kế OTTER (otter_chat_thread_*): pill "Xem hồ sơ"
 * (hoặc "Xem thông tin nhóm") + dòng ghi chú mã hoá. Ghép sau {@link MessageAdapter} trong
 * ConcatAdapter; do danh sách đảo ngược (reverseLayout) nên khối này nằm trên cùng màn hình.
 * Chỉ hiển thị khi đã tải hết lịch sử để không chen giữa các trang tin nhắn cũ.
 */
public class ChatIntroAdapter extends RecyclerView.Adapter<ChatIntroAdapter.IntroViewHolder> {

    private final View.OnClickListener onViewProfileClick;
    private boolean visible;
    private boolean groupChat;
    private boolean profileActionVisible = true;

    public ChatIntroAdapter(@NonNull View.OnClickListener onViewProfileClick) {
        this.onViewProfileClick = onViewProfileClick;
    }

    public void setVisible(boolean visible) {
        if (this.visible == visible) {
            return;
        }
        this.visible = visible;
        if (visible) {
            notifyItemInserted(0);
        } else {
            notifyItemRemoved(0);
        }
    }

    public void setGroupChat(boolean groupChat) {
        if (this.groupChat == groupChat) {
            return;
        }
        this.groupChat = groupChat;
        if (visible) {
            notifyItemChanged(0);
        }
    }

    /** Ẩn pill "Xem hồ sơ" ở hội thoại không có hồ sơ để mở (Tin nhắn đã lưu). */
    public void setProfileActionVisible(boolean profileActionVisible) {
        if (this.profileActionVisible == profileActionVisible) {
            return;
        }
        this.profileActionVisible = profileActionVisible;
        if (visible) {
            notifyItemChanged(0);
        }
    }

    @NonNull
    @Override
    public IntroViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        ItemChatIntroBinding binding = ItemChatIntroBinding.inflate(
                LayoutInflater.from(parent.getContext()), parent, false);
        return new IntroViewHolder(binding);
    }

    @Override
    public void onBindViewHolder(@NonNull IntroViewHolder holder, int position) {
        holder.binding.btnIntroViewProfile.setText(groupChat
                ? R.string.chat_view_group_info_pill
                : R.string.chat_view_profile_pill);
        holder.binding.btnIntroViewProfile.setOnClickListener(onViewProfileClick);
        holder.binding.btnIntroViewProfile.setVisibility(profileActionVisible ? View.VISIBLE : View.GONE);
    }

    @Override
    public int getItemCount() {
        return visible ? 1 : 0;
    }

    static class IntroViewHolder extends RecyclerView.ViewHolder {
        final ItemChatIntroBinding binding;

        IntroViewHolder(@NonNull ItemChatIntroBinding binding) {
            super(binding.getRoot());
            this.binding = binding;
        }
    }
}
