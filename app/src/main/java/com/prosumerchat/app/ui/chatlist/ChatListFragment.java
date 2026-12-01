package com.prosumerchat.app.ui.chatlist;

import android.content.Context;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.Menu;
import android.view.View;
import android.view.ViewGroup;
import android.widget.PopupMenu;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;
import androidx.recyclerview.widget.LinearLayoutManager;

import com.google.android.material.tabs.TabLayout;
import com.prosumerchat.app.R;
import com.prosumerchat.app.data.local.room.ChatEntity;
import com.prosumerchat.app.databinding.FragmentChatListBinding;

/**
 * ChatListFragment — Màn hình danh sách cuộc trò chuyện (Pane trái trên SlidingPaneLayout).
 *
 * Chức năng Tuần 1 (FR-03.01):
 * - Quan sát LiveData danh sách hội thoại từ Room DB qua ChatListViewModel.
 * - 2 Focus Tabs: [Tất cả] (tab 0) và [Công việc] (tab 1) theo đúng SRS FR-03.01.
 * - Nhấn vào item để mở ChatDetailFragment trên pane phải của MainActivity.
 * - Nhấn giữ item để mở menu ngữ cảnh: Ghim (Pin), Tắt thông báo (Mute), Lưu trữ (Archive), Công việc (Work).
 */
public class ChatListFragment extends Fragment implements ChatListAdapter.OnChatActionListener {

    public interface OnChatSelectedListener {
        void onChatSelected(@NonNull ChatEntity chat);
    }

    private static final int MENU_PIN = 1;
    private static final int MENU_MUTE = 2;
    private static final int MENU_ARCHIVE = 3;
    private static final int MENU_WORK = 4;

    private FragmentChatListBinding binding;
    private ChatListViewModel viewModel;
    private ChatListAdapter adapter;
    @Nullable
    private OnChatSelectedListener chatSelectedListener;

    @Override
    public void onAttach(@NonNull Context context) {
        super.onAttach(context);
        if (context instanceof OnChatSelectedListener) {
            chatSelectedListener = (OnChatSelectedListener) context;
        }
    }

    @Override
    public void onDetach() {
        super.onDetach();
        chatSelectedListener = null;
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater,
                             @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        binding = FragmentChatListBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        viewModel = new ViewModelProvider(this).get(ChatListViewModel.class);

        setupRecyclerView();
        setupFocusTabs();
        observeViewModel();
    }

    private void setupRecyclerView() {
        adapter = new ChatListAdapter(this);
        binding.rvChatList.setLayoutManager(new LinearLayoutManager(requireContext()));
        binding.rvChatList.setAdapter(adapter);
    }

    private void setupFocusTabs() {
        binding.tabLayoutFocus.addOnTabSelectedListener(new TabLayout.OnTabSelectedListener() {
            @Override
            public void onTabSelected(TabLayout.Tab tab) {
                if (tab.getPosition() == 1) {
                    viewModel.setFocusTab(ChatListViewModel.FocusTab.WORK);
                } else {
                    viewModel.setFocusTab(ChatListViewModel.FocusTab.ALL);
                }
            }

            @Override
            public void onTabUnselected(TabLayout.Tab tab) {
                // Không cần xử lý
            }

            @Override
            public void onTabReselected(TabLayout.Tab tab) {
                if (binding != null) {
                    binding.rvChatList.smoothScrollToPosition(0);
                }
            }
        });
    }

    private void observeViewModel() {
        viewModel.getCurrentTab().observe(getViewLifecycleOwner(), tab -> {
            if (binding == null) return;
            if (tab == ChatListViewModel.FocusTab.WORK) {
                binding.tvEmptyTitle.setText(R.string.empty_work_chats_title);
                binding.tvEmptyMessage.setText(R.string.empty_work_chats_message);
            } else {
                binding.tvEmptyTitle.setText(R.string.empty_chats_title);
                binding.tvEmptyMessage.setText(R.string.empty_chats_message);
            }
        });

        viewModel.getChats().observe(getViewLifecycleOwner(), chats -> {
            if (binding == null) return;
            adapter.submitList(chats);
            boolean isEmpty = chats == null || chats.isEmpty();
            binding.layoutEmptyState.setVisibility(isEmpty ? View.VISIBLE : View.GONE);
            binding.rvChatList.setVisibility(isEmpty ? View.GONE : View.VISIBLE);
        });
    }

    @Override
    public void onChatClick(@NonNull ChatEntity chat) {
        if (chatSelectedListener != null) {
            chatSelectedListener.onChatSelected(chat);
        }
    }

    @Override
    public void onChatLongClick(@NonNull ChatEntity chat, @NonNull View anchorView) {
        PopupMenu popup = new PopupMenu(requireContext(), anchorView);
        Menu menu = popup.getMenu();

        menu.add(0, MENU_PIN, 0,
                chat.isPinned() ? R.string.action_unpin : R.string.action_pin);
        menu.add(0, MENU_MUTE, 1,
                chat.isMuted() ? R.string.action_unmute : R.string.action_mute);
        menu.add(0, MENU_ARCHIVE, 2,
                chat.isArchived() ? R.string.action_unarchive : R.string.action_archive);
        menu.add(0, MENU_WORK, 3,
                chat.isWorkTab() ? R.string.action_unmark_work : R.string.action_mark_work);

        popup.setOnMenuItemClickListener(item -> {
            int id = item.getItemId();
            if (id == MENU_PIN) {
                viewModel.togglePin(chat);
                return true;
            } else if (id == MENU_MUTE) {
                viewModel.toggleMute(chat);
                return true;
            } else if (id == MENU_ARCHIVE) {
                viewModel.toggleArchive(chat);
                return true;
            } else if (id == MENU_WORK) {
                viewModel.toggleWorkTab(chat);
                return true;
            }
            return false;
        });

        popup.show();
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        binding = null;
    }
}
