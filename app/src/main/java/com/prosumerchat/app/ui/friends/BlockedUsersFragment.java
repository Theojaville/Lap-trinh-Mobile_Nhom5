package com.prosumerchat.app.ui.friends;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;
import androidx.recyclerview.widget.LinearLayoutManager;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.prosumerchat.app.R;
import com.prosumerchat.app.data.local.room.FriendEntity;
import com.prosumerchat.app.databinding.FragmentBlockedUsersBinding;
import com.prosumerchat.app.viewmodel.FriendViewModel;

import java.util.Collections;
import java.util.List;

/**
 * BlockedUsersFragment — Hiển thị danh sách người dùng đã bị chặn (Offline-First từ Room)
 * và cho phép Bỏ chặn kèm hộp thoại xác nhận.
 *
 * Phụ trách: Dev B (Friends & Search).
 */
public class BlockedUsersFragment extends Fragment {

    private FragmentBlockedUsersBinding binding;
    private FriendViewModel viewModel;
    private BlockedUserAdapter adapter;

    @Nullable
    @Override
    public View onCreateView(
            @NonNull LayoutInflater inflater,
            @Nullable ViewGroup container,
            @Nullable Bundle savedInstanceState
    ) {
        binding = FragmentBlockedUsersBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        viewModel = new ViewModelProvider(requireActivity()).get(FriendViewModel.class);

        adapter = new BlockedUserAdapter(this::confirmUnblock);
        binding.rvBlockedUsers.setLayoutManager(new LinearLayoutManager(requireContext()));
        binding.rvBlockedUsers.setAdapter(adapter);

        observeViewModel();
    }

    private void observeViewModel() {
        viewModel.getBlockedUsers().observe(getViewLifecycleOwner(), blockedList -> {
            List<FriendEntity> safeList = blockedList != null ? blockedList : Collections.emptyList();
            adapter.submitList(safeList);

            boolean isEmpty = safeList.isEmpty();
            binding.rvBlockedUsers.setVisibility(isEmpty ? View.GONE : View.VISIBLE);
            binding.layoutEmptyBlocked.setVisibility(isEmpty ? View.VISIBLE : View.GONE);
        });

        viewModel.getPendingActionIds().observe(getViewLifecycleOwner(), pendingIds -> {
            if (pendingIds != null) {
                adapter.setPendingFriendshipIds(pendingIds);
            }
        });
    }

    private void confirmUnblock(@NonNull FriendEntity blockedUser) {
        new MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.friends_confirm_unblock_title)
                .setMessage(getString(R.string.friends_confirm_unblock_message, blockedUser.getFriendDisplayName()))
                .setNegativeButton(R.string.common_cancel, null)
                .setPositiveButton(R.string.friends_action_unblock, (dialog, which) ->
                        viewModel.unblockUser(blockedUser))
                .show();
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        binding = null;
    }
}
