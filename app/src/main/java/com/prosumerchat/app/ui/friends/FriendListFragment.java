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

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.prosumerchat.app.R;
import com.prosumerchat.app.data.local.room.FriendEntity;
import com.prosumerchat.app.data.remote.firebase.PublicProfileModel;
import com.prosumerchat.app.data.remote.firebase.PublicProfilePolicy;
import com.prosumerchat.app.data.repository.PublicProfileRepository;
import com.prosumerchat.app.databinding.FragmentFriendListBinding;
import com.prosumerchat.app.ui.main.MainActivity;
import com.prosumerchat.app.ui.search.SearchActivity;
import com.prosumerchat.app.viewmodel.FriendViewModel;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * FriendListFragment — Hiển thị danh sách bạn bè chính thức (Offline-First)
 * kèm bộ lọc cục bộ theo tên hoặc email.
 *
 * Phụ trách: Dev B (Friends & Search).
 */
public class FriendListFragment extends Fragment {

    private FragmentFriendListBinding binding;
    private FriendViewModel viewModel;
    private FriendAdapter adapter;
    private PublicProfileRepository publicProfileRepository;
    private Map<String, String> currentNicknames = Collections.emptyMap();
    @NonNull
    private String myLastSeenPrivacy = PublicProfileModel.PRIVACY_EVERYONE;
    private Map<String, String> usersLastSeenPrivacy = Collections.emptyMap();
    private String currentFilterQuery = "";

    @Nullable
    @Override
    public View onCreateView(
            @NonNull LayoutInflater inflater,
            @Nullable ViewGroup container,
            @Nullable Bundle savedInstanceState
    ) {
        binding = FragmentFriendListBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        viewModel = new ViewModelProvider(requireActivity()).get(FriendViewModel.class);
        publicProfileRepository = PublicProfileRepository.getInstance(requireContext());

        setupRecyclerView();
        setupEmptyAction();
        observeViewModel();
        publicProfileRepository.syncAllContactNicknames();
    }

    private void setupRecyclerView() {
        adapter = new FriendAdapter(new FriendAdapter.OnFriendActionListener() {
            @Override
            public void onFriendClick(@NonNull FriendEntity friend) {
                openPublicProfile(friend);
            }

            @Override
            public void onChatClick(@NonNull FriendEntity friend) {
                viewModel.openDirectChat(requireContext(), friend, resolveDisplayTitle(friend));
            }

            @Override
            public void onUnfriendClick(@NonNull FriendEntity friend) {
                confirmUnfriend(friend);
            }

            @Override
            public void onBlockClick(@NonNull FriendEntity friend) {
                confirmBlock(friend);
            }
        });

        binding.rvFriends.setLayoutManager(new LinearLayoutManager(requireContext()));
        binding.rvFriends.setAdapter(adapter);
    }

    private void setupEmptyAction() {
        binding.btnEmptyFriendsSearch.setOnClickListener(v ->
                startActivity(new Intent(requireContext(), SearchActivity.class)));
    }

    private void observeViewModel() {
        viewModel.getOfflineFilterQuery().observe(getViewLifecycleOwner(), query -> {
            currentFilterQuery = query != null ? query.trim() : "";
        });

        viewModel.getAcceptedFriends().observe(getViewLifecycleOwner(), friends -> {
            List<FriendEntity> safeList = friends != null ? friends : Collections.emptyList();
            adapter.submitList(safeList);

            if (!safeList.isEmpty()) {
                List<String> uids = new ArrayList<>(safeList.size());
                for (FriendEntity f : safeList) {
                    uids.add(f.getFriendUserId());
                }
                publicProfileRepository.refreshUsersLastSeenPrivacy(uids);
            }

            boolean isEmpty = safeList.isEmpty();
            binding.rvFriends.setVisibility(isEmpty ? View.GONE : View.VISIBLE);
            binding.layoutEmptyFriends.setVisibility(isEmpty ? View.VISIBLE : View.GONE);

            if (isEmpty) {
                boolean hasFilter = !currentFilterQuery.isEmpty();
                binding.tvEmptyFriendsTitle.setText(hasFilter
                        ? R.string.friends_empty_filter_title
                        : R.string.friends_empty_list_title);
                binding.tvEmptyFriendsSubtitle.setText(hasFilter
                        ? R.string.friends_empty_filter_subtitle
                        : R.string.friends_empty_list_subtitle);
                binding.btnEmptyFriendsSearch.setVisibility(hasFilter ? View.GONE : View.VISIBLE);
            }
        });

        viewModel.getFriendsPresence().observe(getViewLifecycleOwner(), presenceMap -> {
            if (presenceMap != null) {
                adapter.setPresenceMap(presenceMap);
            }
        });

        publicProfileRepository.observeCurrentUserLastSeenPrivacy().observe(getViewLifecycleOwner(), level -> {
            myLastSeenPrivacy = PublicProfilePolicy.normalizePrivacyLevel(level);
            adapter.setPrivacyState(myLastSeenPrivacy, usersLastSeenPrivacy);
        });

        publicProfileRepository.getUsersLastSeenPrivacyMap().observe(getViewLifecycleOwner(), privacyMap -> {
            usersLastSeenPrivacy = privacyMap != null ? privacyMap : Collections.emptyMap();
            adapter.setPrivacyState(myLastSeenPrivacy, usersLastSeenPrivacy);
        });

        publicProfileRepository.getNicknamesMap().observe(getViewLifecycleOwner(), nicknameMap -> {
            Map<String, String> safeMap = nicknameMap != null ? nicknameMap : Collections.emptyMap();
            currentNicknames = safeMap;
            adapter.setNicknameMap(safeMap);
            viewModel.setNicknameMap(safeMap);
        });

        viewModel.getOpenChatEvent().observe(getViewLifecycleOwner(), chat -> {
            if (chat != null) {
                viewModel.consumeOpenChatEvent();
                startActivity(MainActivity.createOpenChatIntent(
                        requireContext(),
                        chat.getChatId(),
                        chat.getTitle()
                ));
            }
        });
    }

    private void openPublicProfile(@NonNull FriendEntity friend) {
        Intent intent = PublicProfileActivity.createIntent(
                requireContext(),
                friend.getFriendUserId(),
                friend.getFriendDisplayName(),
                friend.getFriendAvatarUrl(),
                friend.getFriendBio(),
                null
        );
        startActivity(intent);
    }

    private void confirmUnfriend(@NonNull FriendEntity friend) {
        new MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.friends_confirm_unfriend_title)
                .setMessage(getString(R.string.friends_confirm_unfriend_message, resolveDisplayTitle(friend)))
                .setNegativeButton(R.string.common_cancel, null)
                .setPositiveButton(R.string.friends_action_unfriend, (dialog, which) -> viewModel.unfriend(friend))
                .show();
    }

    private void confirmBlock(@NonNull FriendEntity friend) {
        new MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.friends_confirm_block_title)
                .setMessage(getString(R.string.friends_confirm_block_message, resolveDisplayTitle(friend)))
                .setNegativeButton(R.string.common_cancel, null)
                .setPositiveButton(R.string.friends_action_block, (dialog, which) -> viewModel.blockUser(friend))
                .show();
    }

    @NonNull
    private String resolveDisplayTitle(@NonNull FriendEntity friend) {
        return PublicProfilePolicy.resolvePrimaryTitle(
                friend.getFriendDisplayName(),
                currentNicknames.get(friend.getFriendUserId()),
                null,
                friend.getFriendUserId()
        );
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        binding = null;
    }
}
