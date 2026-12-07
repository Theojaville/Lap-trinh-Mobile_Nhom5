package com.prosumerchat.app.ui.friends;

import android.content.Intent;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;
import androidx.recyclerview.widget.LinearLayoutManager;

import com.prosumerchat.app.R;
import com.prosumerchat.app.data.local.room.FriendEntity;
import com.prosumerchat.app.databinding.FragmentFriendRequestsBinding;
import com.prosumerchat.app.ui.search.SearchActivity;
import com.prosumerchat.app.viewmodel.FriendViewModel;

import java.util.Collections;
import java.util.List;

/**
 * FriendRequestsFragment — Màn hình quản lý Lời mời kết bạn (Đã nhận & Đã gửi).
 * Dùng chung FriendViewModel với FriendsActivity.
 *
 * Phụ trách: Dev B (Friends & Search).
 */
public class FriendRequestsFragment extends Fragment {

    private FragmentFriendRequestsBinding binding;
    private FriendViewModel viewModel;
    private FriendRequestAdapter adapter;

    private boolean showingIncoming = true;
    private List<FriendEntity> latestIncoming = Collections.emptyList();
    private List<FriendEntity> latestOutgoing = Collections.emptyList();

    @Nullable
    @Override
    public View onCreateView(
            @NonNull LayoutInflater inflater,
            @Nullable ViewGroup container,
            @Nullable Bundle savedInstanceState
    ) {
        binding = FragmentFriendRequestsBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        viewModel = new ViewModelProvider(requireActivity()).get(FriendViewModel.class);

        setupRecyclerView();
        setupFilterChips();
        setupEmptyAction();
        observeViewModel();
    }

    private void setupRecyclerView() {
        adapter = new FriendRequestAdapter(new FriendRequestAdapter.OnRequestActionListener() {
            @Override
            public void onUserClick(@NonNull FriendEntity request) {
                Intent intent = PublicProfileActivity.createIntent(
                        requireContext(),
                        request.getFriendUserId(),
                        request.getFriendDisplayName(),
                        request.getFriendAvatarUrl(),
                        request.getFriendBio(),
                        null
                );
                startActivity(intent);
            }

            @Override
            public void onAcceptClick(@NonNull FriendEntity request) {
                viewModel.acceptRequest(request);
            }

            @Override
            public void onDeclineClick(@NonNull FriendEntity request) {
                viewModel.declineRequest(request);
            }

            @Override
            public void onCancelOutgoingClick(@NonNull FriendEntity request) {
                viewModel.cancelOutgoingRequest(request);
            }
        });

        binding.rvFriendRequests.setLayoutManager(new LinearLayoutManager(requireContext()));
        binding.rvFriendRequests.setAdapter(adapter);
    }

    private void setupFilterChips() {
        binding.chipGroupRequestFilter.setOnCheckedStateChangeListener((group, checkedIds) -> {
            if (checkedIds.isEmpty()) {
                return;
            }
            int checkedId = checkedIds.get(0);
            showingIncoming = (checkedId == R.id.chip_incoming_requests);
            renderCurrentList();
        });
    }

    private void setupEmptyAction() {
        binding.btnEmptyFindFriends.setOnClickListener(v ->
                startActivity(new Intent(requireContext(), SearchActivity.class)));
    }

    private void observeViewModel() {
        viewModel.getIncomingRequests().observe(getViewLifecycleOwner(), list -> {
            latestIncoming = list != null ? list : Collections.emptyList();
            updateChipLabels();
            if (showingIncoming) {
                renderCurrentList();
            }
        });

        viewModel.getOutgoingRequests().observe(getViewLifecycleOwner(), list -> {
            latestOutgoing = list != null ? list : Collections.emptyList();
            updateChipLabels();
            if (!showingIncoming) {
                renderCurrentList();
            }
        });

        viewModel.getPendingActionIds().observe(getViewLifecycleOwner(), pendingIds -> {
            if (pendingIds != null) {
                adapter.setPendingIds(pendingIds);
            }
        });
    }

    private void updateChipLabels() {
        if (binding == null) {
            return;
        }
        int incomingCount = latestIncoming.size();
        int outgoingCount = latestOutgoing.size();

        binding.chipIncomingRequests.setText(incomingCount > 0
                ? getString(R.string.friends_requests_incoming_count, incomingCount)
                : getString(R.string.friends_requests_incoming));

        binding.chipOutgoingRequests.setText(outgoingCount > 0
                ? getString(R.string.friends_requests_outgoing_count, outgoingCount)
                : getString(R.string.friends_requests_outgoing));
    }

    private void renderCurrentList() {
        if (binding == null) {
            return;
        }
        List<FriendEntity> activeList = showingIncoming ? latestIncoming : latestOutgoing;
        adapter.submitList(activeList);

        boolean isEmpty = activeList.isEmpty();
        binding.rvFriendRequests.setVisibility(isEmpty ? View.GONE : View.VISIBLE);
        binding.layoutEmptyRequests.setVisibility(isEmpty ? View.VISIBLE : View.GONE);

        if (isEmpty) {
            if (showingIncoming) {
                binding.tvEmptyRequestsTitle.setText(R.string.friends_empty_incoming_title);
                binding.tvEmptyRequestsSubtitle.setText(R.string.friends_empty_incoming_subtitle);
            } else {
                binding.tvEmptyRequestsTitle.setText(R.string.friends_empty_outgoing_title);
                binding.tvEmptyRequestsSubtitle.setText(R.string.friends_empty_outgoing_subtitle);
            }
        }
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        binding = null;
    }
}
