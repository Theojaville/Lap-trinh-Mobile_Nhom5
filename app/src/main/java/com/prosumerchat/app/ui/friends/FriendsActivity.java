package com.prosumerchat.app.ui.friends;

import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.view.inputmethod.InputMethodManager;

import androidx.activity.OnBackPressedCallback;
import androidx.annotation.ColorInt;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;

import com.google.android.material.snackbar.Snackbar;
import com.prosumerchat.app.R;
import com.prosumerchat.app.databinding.ActivityFriendsBinding;
import com.prosumerchat.app.ui.common.OtterBottomNavHelper;
import com.prosumerchat.app.ui.search.SearchActivity;
import com.prosumerchat.app.viewmodel.FriendViewModel;

/**
 * FriendsActivity — OTTER Friends screen with 3 flat pill tabs (Friends / Requests / Blocked),
 * expandable search bar, circular Add Friend FAB, and minimalist 3-tab bottom navigation.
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
        OtterBottomNavHelper.bind(this, binding.includeBottomNav.getRoot(), OtterBottomNavHelper.TAB_CONTACTS);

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
            Insets ime = insets.getInsets(WindowInsetsCompat.Type.ime());
            v.setPadding(
                    systemBars.left,
                    systemBars.top,
                    systemBars.right,
                    Math.max(systemBars.bottom, ime.bottom)
            );
            return insets;
        });
    }

    private void setupToolbarAndFab() {
        binding.btnFriendsSearch.setOnClickListener(v -> openFriendsSearchBar());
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
            selectTab(TAB_FRIENDS, true);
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
        binding.tabPillFriends.setOnClickListener(v -> selectTab(TAB_FRIENDS, true));
        binding.tabPillRequests.setOnClickListener(v -> selectTab(TAB_REQUESTS, true));
        binding.tabPillBlocked.setOnClickListener(v -> selectTab(TAB_BLOCKED, true));

        renderTabPills();
        if (attachInitialFragment) {
            switchToTabFragment(currentTab);
        }
        updateFabVisibility(currentTab);
    }

    private void selectTab(int tabPosition, boolean switchFragment) {
        boolean changed = currentTab != tabPosition;
        currentTab = tabPosition;
        if (tabPosition != TAB_FRIENDS && isSearchBarOpen) {
            closeFriendsSearchBar();
        }
        renderTabPills();
        if (switchFragment && changed) {
            switchToTabFragment(tabPosition);
        }
    }

    private void renderTabPills() {
        if (binding == null) {
            return;
        }
        @ColorInt int white = Color.WHITE;
        @ColorInt int inactive = ContextCompat.getColor(this, R.color.otter_text_secondary);

        boolean friendsActive = currentTab == TAB_FRIENDS;
        boolean requestsActive = currentTab == TAB_REQUESTS;
        boolean blockedActive = currentTab == TAB_BLOCKED;

        binding.tabPillFriends.setBackgroundResource(
                friendsActive ? R.drawable.bg_otter_pill_active : R.drawable.bg_otter_pill_flat);
        binding.tabPillFriends.setTextColor(friendsActive ? white : inactive);

        binding.tabPillRequests.setBackgroundResource(
                requestsActive ? R.drawable.bg_otter_pill_active : R.drawable.bg_otter_pill_flat);
        binding.tvTabRequestsLabel.setTextColor(requestsActive ? white : inactive);
        @ColorInt int errorRed = ContextCompat.getColor(this, R.color.otter_error_red);
        if (requestsActive) {
            GradientDrawable badgeBg = new GradientDrawable();
            badgeBg.setShape(GradientDrawable.RECTANGLE);
            badgeBg.setCornerRadius(999f);
            badgeBg.setColor(errorRed);
            badgeBg.setStroke(Math.round(getResources().getDisplayMetrics().density), Color.WHITE);
            binding.tvTabRequestsBadge.setBackground(badgeBg);
            binding.tvTabRequestsBadge.setTextColor(Color.WHITE);
        } else {
            binding.tvTabRequestsBadge.setBackgroundResource(R.drawable.bg_red_badge);
            binding.tvTabRequestsBadge.setTextColor(Color.WHITE);
        }

        binding.tabPillBlocked.setBackgroundResource(
                blockedActive ? R.drawable.bg_otter_pill_active : R.drawable.bg_otter_pill_flat);
        binding.tabPillBlocked.setTextColor(blockedActive ? white : inactive);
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
        updateFabVisibility(tabPosition);
    }

    private void updateFabVisibility(int tabPosition) {
        if (binding == null) {
            return;
        }
        if (tabPosition == TAB_BLOCKED) {
            binding.fabAddFriend.hide();
        } else {
            binding.fabAddFriend.show();
        }
    }

    private void observeViewModel() {
        viewModel.getIncomingRequestCount().observe(this, count -> {
            if (binding == null) {
                return;
            }
            int safeCount = count != null ? count : 0;
            if (safeCount > 0) {
                binding.tvTabRequestsBadge.setVisibility(View.VISIBLE);
                binding.tvTabRequestsBadge.setText(safeCount > 99 ? "99+" : String.valueOf(safeCount));
            } else {
                binding.tvTabRequestsBadge.setVisibility(View.GONE);
            }
            renderTabPills();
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
