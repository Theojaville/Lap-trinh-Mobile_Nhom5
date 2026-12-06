package com.prosumerchat.app.ui.friends;

import android.content.Intent;
import android.os.Bundle;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;

import com.google.android.material.badge.BadgeDrawable;
import com.google.android.material.snackbar.Snackbar;
import com.google.android.material.tabs.TabLayout;
import com.prosumerchat.app.R;
import com.prosumerchat.app.databinding.ActivityFriendsBinding;
import com.prosumerchat.app.ui.search.SearchActivity;
import com.prosumerchat.app.viewmodel.FriendViewModel;

/**
 * FriendsActivity — Màn hình điều phối Bạn bè & Lời mời kết bạn với TabLayout Material 3
 * (hiển thị BadgeDrawable đếm số lời mời đang chờ duyệt) và điều hướng sang SearchActivity.
 *
 * Phụ trách: Dev B (Friends & Search).
 */
public class FriendsActivity extends AppCompatActivity {

    public static final String EXTRA_INITIAL_TAB = "extra_initial_tab";
    public static final int TAB_FRIENDS = 0;
    public static final int TAB_REQUESTS = 1;
    public static final int TAB_BLOCKED = 2;

    private static final String STATE_SELECTED_TAB = "state_selected_tab";

    private ActivityFriendsBinding binding;
    private FriendViewModel viewModel;
    private int currentTab = TAB_FRIENDS;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        binding = ActivityFriendsBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        viewModel = new ViewModelProvider(this).get(FriendViewModel.class);

        applyWindowInsets();
        setupToolbarAndFab();

        if (savedInstanceState != null) {
            currentTab = savedInstanceState.getInt(STATE_SELECTED_TAB, TAB_FRIENDS);
        } else {
            currentTab = getIntent().getIntExtra(EXTRA_INITIAL_TAB, TAB_FRIENDS);
        }

        setupTabs(savedInstanceState == null);
        observeViewModel();
    }

    @Override
    protected void onStart() {
        super.onStart();
        viewModel.ensureSyncStarted();
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putInt(STATE_SELECTED_TAB, currentTab);
    }

    private void applyWindowInsets() {
        ViewCompat.setOnApplyWindowInsetsListener(binding.rootFriends, (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            binding.appBarFriends.setPadding(
                    binding.appBarFriends.getPaddingLeft(),
                    systemBars.top,
                    binding.appBarFriends.getPaddingRight(),
                    binding.appBarFriends.getPaddingBottom()
            );
            binding.friendsFragmentContainer.setPadding(
                    systemBars.left,
                    0,
                    systemBars.right,
                    systemBars.bottom
            );
            return insets;
        });
    }

    private void setupToolbarAndFab() {
        binding.toolbarFriends.setNavigationOnClickListener(v -> getOnBackPressedDispatcher().onBackPressed());
        binding.toolbarFriends.setOnMenuItemClickListener(item -> {
            if (item.getItemId() == R.id.action_search_users) {
                openSearchScreen();
                return true;
            }
            return false;
        });
        binding.fabFindFriends.setOnClickListener(v -> openSearchScreen());
    }

    private void setupTabs(boolean attachInitialFragment) {
        TabLayout.Tab friendsTab = binding.tabLayoutFriends.newTab()
                .setText(R.string.friends_tab_list);
        TabLayout.Tab requestsTab = binding.tabLayoutFriends.newTab()
                .setText(R.string.friends_tab_requests);
        TabLayout.Tab blockedTab = binding.tabLayoutFriends.newTab()
                .setText(R.string.friends_tab_blocked);

        binding.tabLayoutFriends.addTab(friendsTab, currentTab == TAB_FRIENDS);
        binding.tabLayoutFriends.addTab(requestsTab, currentTab == TAB_REQUESTS);
        binding.tabLayoutFriends.addTab(blockedTab, currentTab == TAB_BLOCKED);

        binding.tabLayoutFriends.addOnTabSelectedListener(new TabLayout.OnTabSelectedListener() {
            @Override
            public void onTabSelected(TabLayout.Tab tab) {
                int position = tab.getPosition();
                if (position != currentTab) {
                    currentTab = position;
                    switchToTabFragment(position);
                }
            }

            @Override
            public void onTabUnselected(TabLayout.Tab tab) {
                // Không xử lý
            }

            @Override
            public void onTabReselected(TabLayout.Tab tab) {
                // Không xử lý
            }
        });

        if (attachInitialFragment) {
            switchToTabFragment(currentTab);
        }
    }

    private void switchToTabFragment(int tabPosition) {
        Fragment fragment;
        if (tabPosition == TAB_REQUESTS) {
            fragment = new FriendRequestsFragment();
        } else if (tabPosition == TAB_BLOCKED) {
            fragment = new BlockedUsersFragment();
        } else {
            fragment = new FriendListFragment();
        }

        getSupportFragmentManager()
                .beginTransaction()
                .replace(R.id.friends_fragment_container, fragment)
                .commit();
    }

    private void observeViewModel() {
        viewModel.getIncomingRequestCount().observe(this, count -> {
            TabLayout.Tab requestsTab = binding.tabLayoutFriends.getTabAt(TAB_REQUESTS);
            if (requestsTab == null) {
                return;
            }
            int safeCount = count != null ? count : 0;
            if (safeCount > 0) {
                BadgeDrawable badge = requestsTab.getOrCreateBadge();
                badge.setVisible(true);
                badge.setNumber(safeCount);
                badge.setMaxCharacterCount(3);
            } else {
                requestsTab.removeBadge();
            }
        });

        viewModel.isSyncing().observe(this, syncing -> {
            boolean show = Boolean.TRUE.equals(syncing);
            binding.progressSyncing.setVisibility(show ? View.VISIBLE : View.GONE);
        });

        viewModel.getFeedbackMessage().observe(this, message -> {
            if (message != null) {
                String text = message.resolve(this);
                if (!text.trim().isEmpty()) {
                    Snackbar.make(binding.rootFriends, text, Snackbar.LENGTH_SHORT).show();
                }
                viewModel.consumeFeedbackMessage();
            }
        });

        viewModel.getSyncError().observe(this, error -> {
            if (error != null && !error.trim().isEmpty()) {
                String resolved = com.prosumerchat.app.viewmodel.UiMessage.fromError(
                        new IllegalStateException(error), R.string.error_generic).resolve(this);
                Snackbar.make(binding.rootFriends, resolved, Snackbar.LENGTH_LONG).show();
            }
        });

        if (!viewModel.isUserSignedIn()) {
            Snackbar.make(binding.rootFriends, R.string.friends_not_signed_in, Snackbar.LENGTH_LONG).show();
        }
    }

    private void openSearchScreen() {
        startActivity(new Intent(this, SearchActivity.class));
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        binding = null;
    }
}
