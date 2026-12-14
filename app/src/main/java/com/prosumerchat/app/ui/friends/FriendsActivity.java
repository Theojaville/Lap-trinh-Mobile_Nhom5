package com.prosumerchat.app.ui.friends;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.view.inputmethod.InputMethodManager;

import androidx.activity.OnBackPressedCallback;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;

import com.google.android.material.snackbar.Snackbar;
import com.prosumerchat.app.R;
import com.prosumerchat.app.databinding.ActivityFriendsBinding;
import com.prosumerchat.app.ui.main.MainActivity;
import com.prosumerchat.app.ui.search.SearchActivity;
import com.prosumerchat.app.ui.settings.SettingsActivity;
import com.prosumerchat.app.viewmodel.FriendViewModel;

/**
 * FriendsActivity — Màn hình Danh bạ OTTER Flat (interface/otter_friends_*_flat):
 * - Header: Logo OTTER + nút tròn tìm kiếm live bạn bè hiện có.
 * - 3 tab dạng pill phẳng: Bạn bè / Lời mời (kèm badge số lượng) / Đã chặn.
 * - Nút nổi tròn 56dp Accent Blue mở SearchActivity (tự ẩn khi tab Bạn bè đang ở trạng thái trống
 *   vì thẻ empty state đã có nút "Tìm bạn mới", tránh trùng lặp nút).
 * - Thanh Bottom Navigation 3 tab xuyên suốt (Tin nhắn / Danh bạ / Cài đặt).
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
    private boolean isSearchBarOpen = false;
    private boolean hasAcceptedFriends = false;

    private final OnBackPressedCallback closeSearchBackCallback = new OnBackPressedCallback(false) {
        @Override
        public void handleOnBackPressed() {
            closeFriendsSearchBar();
        }
    };

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        binding = ActivityFriendsBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        viewModel = new ViewModelProvider(this).get(FriendViewModel.class);
        getOnBackPressedDispatcher().addCallback(this, closeSearchBackCallback);

        applyWindowInsets();
        setupToolbarAndFab();
        setupBottomNavigation();

        if (savedInstanceState != null) {
            currentTab = savedInstanceState.getInt(STATE_SELECTED_TAB, TAB_FRIENDS);
        } else {
            currentTab = getIntent().getIntExtra(EXTRA_INITIAL_TAB, TAB_FRIENDS);
        }

        setupTabs(savedInstanceState == null);
        observeViewModel();
    }

    @Override
    protected void onNewIntent(@NonNull Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (intent.hasExtra(EXTRA_INITIAL_TAB) && binding != null) {
            int targetTab = intent.getIntExtra(EXTRA_INITIAL_TAB, TAB_FRIENDS);
            if (targetTab != currentTab) {
                selectPillTab(targetTab, true);
            }
        }
    }

    @Override
    protected void onStart() {
        super.onStart();
        viewModel.ensureSyncStarted();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (binding != null) {
            binding.bottomNavFriends.setSelectedItemId(R.id.nav_contacts);
        }
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putInt(STATE_SELECTED_TAB, currentTab);
    }

    private void applyWindowInsets() {
        ViewCompat.setOnApplyWindowInsetsListener(binding.rootFriends, (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom);
            return insets;
        });
    }

    private void setupBottomNavigation() {
        binding.bottomNavFriends.setSelectedItemId(R.id.nav_contacts);
        binding.bottomNavFriends.setOnItemSelectedListener(item -> {
            int id = item.getItemId();
            if (id == R.id.nav_chats) {
                Intent intent = new Intent(this, MainActivity.class);
                intent.addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
                startActivity(intent);
                overridePendingTransition(0, 0);
                return false;
            }
            if (id == R.id.nav_settings) {
                Intent intent = new Intent(this, SettingsActivity.class);
                intent.addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
                startActivity(intent);
                overridePendingTransition(0, 0);
                return false;
            }
            return id == R.id.nav_contacts;
        });
        binding.bottomNavFriends.setOnItemReselectedListener(item -> {
            // Đang ở tab Danh bạ
        });
    }

    private void setupToolbarAndFab() {
        binding.btnOpenFriendsSearch.setOnClickListener(v -> openFriendsSearchBar());
        binding.btnCloseFriendsSearch.setOnClickListener(v -> closeFriendsSearchBar());
        binding.btnClearFriendsSearch.setOnClickListener(v -> binding.etFriendsSearch.setText(""));
        binding.etFriendsSearch.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                String query = s != null ? s.toString().trim() : "";
                viewModel.setOfflineFilterQuery(query);
                if (binding != null) {
                    binding.btnClearFriendsSearch.setVisibility(query.isEmpty() ? View.GONE : View.VISIBLE);
                }
            }

            @Override
            public void afterTextChanged(Editable s) {
            }
        });

        binding.fabAddFriend.setOnClickListener(v -> openSearchScreen());
    }

    private void openFriendsSearchBar() {
        if (binding == null) {
            return;
        }
        if (currentTab != TAB_FRIENDS) {
            selectPillTab(TAB_FRIENDS, true);
        }
        isSearchBarOpen = true;
        closeSearchBackCallback.setEnabled(true);
        binding.toolbarFriends.setVisibility(View.GONE);
        binding.layoutFriendsSearchBar.setVisibility(View.VISIBLE);
        binding.etFriendsSearch.requestFocus();
        InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null) {
            imm.showSoftInput(binding.etFriendsSearch, InputMethodManager.SHOW_IMPLICIT);
        }
    }

    private void closeFriendsSearchBar() {
        if (binding == null) {
            return;
        }
        isSearchBarOpen = false;
        closeSearchBackCallback.setEnabled(false);
        binding.etFriendsSearch.setText("");
        viewModel.setOfflineFilterQuery("");
        binding.layoutFriendsSearchBar.setVisibility(View.GONE);
        binding.toolbarFriends.setVisibility(View.VISIBLE);
        InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null) {
            imm.hideSoftInputFromWindow(binding.etFriendsSearch.getWindowToken(), 0);
        }
    }

    private void setupTabs(boolean attachInitialFragment) {
        binding.tabPillFriends.setOnClickListener(v -> selectPillTab(TAB_FRIENDS, true));
        binding.layoutTabPillRequests.setOnClickListener(v -> selectPillTab(TAB_REQUESTS, true));
        binding.tabPillBlocked.setOnClickListener(v -> selectPillTab(TAB_BLOCKED, true));

        renderPillTabSelection();
        if (attachInitialFragment) {
            switchToTabFragment(currentTab);
        }
        updateFabVisibility();
    }

    private void selectPillTab(int position, boolean switchFragment) {
        if (binding == null) {
            return;
        }
        boolean changed = position != currentTab;
        currentTab = position;
        renderPillTabSelection();
        if (changed) {
            if (position != TAB_FRIENDS && isSearchBarOpen) {
                closeFriendsSearchBar();
            }
            if (switchFragment) {
                switchToTabFragment(position);
            }
        }
        updateFabVisibility();
    }

    private void renderPillTabSelection() {
        if (binding == null) {
            return;
        }
        binding.tabPillFriends.setSelected(currentTab == TAB_FRIENDS);
        binding.layoutTabPillRequests.setSelected(currentTab == TAB_REQUESTS);
        binding.tabPillBlocked.setSelected(currentTab == TAB_BLOCKED);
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
        updateFabVisibility();
    }

    private void updateFabVisibility() {
        if (binding == null) {
            return;
        }
        if (currentTab == TAB_BLOCKED) {
            binding.fabAddFriend.hide();
        } else if (currentTab == TAB_FRIENDS && !hasAcceptedFriends) {
            // Tránh hiển thị 2 nút Thêm bạn cùng lúc khi thẻ Empty State đang hiện nút "Tìm bạn mới"
            binding.fabAddFriend.hide();
        } else {
            binding.fabAddFriend.show();
        }
    }

    private void observeViewModel() {
        viewModel.getAcceptedFriends().observe(this, friends -> {
            hasAcceptedFriends = friends != null && !friends.isEmpty();
            updateFabVisibility();
        });

        viewModel.getIncomingRequestCount().observe(this, count -> {
            if (binding == null) {
                return;
            }
            int safeCount = count != null ? count : 0;
            if (safeCount > 0) {
                binding.tvRequestsBadge.setText(safeCount > 99 ? "99+" : String.valueOf(safeCount));
                binding.tvRequestsBadge.setVisibility(View.VISIBLE);
            } else {
                binding.tvRequestsBadge.setVisibility(View.GONE);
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
