package com.prosumerchat.app.ui.search;

import android.content.Intent;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.view.inputmethod.EditorInfo;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.lifecycle.ViewModelProvider;
import androidx.recyclerview.widget.LinearLayoutManager;

import com.google.android.material.snackbar.Snackbar;
import com.prosumerchat.app.R;
import com.prosumerchat.app.data.remote.firebase.UserSearchModel;
import com.prosumerchat.app.databinding.ActivitySearchBinding;
import com.prosumerchat.app.ui.auth.VerifyEmailActivity;
import com.prosumerchat.app.ui.friends.PublicProfileActivity;
import com.prosumerchat.app.viewmodel.SearchViewModel;
import com.prosumerchat.app.viewmodel.UiMessage;

import java.util.Collections;

/**
 * SearchActivity — Màn hình tìm kiếm người dùng theo tiền tố (Firestore startAt/endAt, debounce 300ms)
 * và gửi/hủy/chấp nhận lời mời kết bạn trực tiếp.
 *
 * Phụ trách: Dev B (Friends & Search).
 */
public class SearchActivity extends AppCompatActivity {

    private ActivitySearchBinding binding;
    private SearchViewModel viewModel;
    private UserSearchAdapter adapter;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        binding = ActivitySearchBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        viewModel = new ViewModelProvider(this).get(SearchViewModel.class);

        applyWindowInsets();
        setupToolbar();
        setupSearchInput();
        setupRecyclerView();
        observeViewModel();

        if (Boolean.TRUE.equals(viewModel.isEmailVerified().getValue())) {
            binding.etSearchUsers.requestFocus();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (viewModel != null) {
            viewModel.refreshEmailVerificationState();
        }
    }

    private void applyWindowInsets() {
        ViewCompat.setOnApplyWindowInsetsListener(binding.rootSearch, (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            Insets ime = insets.getInsets(WindowInsetsCompat.Type.ime());
            int bottomInset = Math.max(systemBars.bottom, ime.bottom);
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, bottomInset);
            return insets;
        });
    }

    private void setupToolbar() {
        binding.toolbarSearch.setNavigationOnClickListener(v -> getOnBackPressedDispatcher().onBackPressed());
        binding.btnScanQr.setOnClickListener(v -> launchQrScanner());
    }

    private void launchQrScanner() {
        try {
            com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions options =
                    new com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions.Builder()
                            .setBarcodeFormats(com.google.mlkit.vision.barcode.common.Barcode.FORMAT_QR_CODE)
                            .enableAutoZoom()
                            .build();
            com.google.mlkit.vision.codescanner.GmsBarcodeScanning.getClient(this, options)
                    .startScan()
                    .addOnSuccessListener(barcode -> {
                        String raw = barcode != null ? barcode.getRawValue() : null;
                        String myUid = com.google.firebase.auth.FirebaseAuth.getInstance().getCurrentUser() != null
                                ? com.google.firebase.auth.FirebaseAuth.getInstance().getCurrentUser().getUid()
                                : null;
                        com.prosumerchat.app.ui.profile.QrPayloadPolicy.ParseResult res =
                                com.prosumerchat.app.ui.profile.QrPayloadPolicy.parseUid(raw, myUid);
                        if (res.status == com.prosumerchat.app.ui.profile.QrPayloadPolicy.Status.SELF) {
                            Snackbar.make(binding.getRoot(), R.string.qr_self_code, Snackbar.LENGTH_SHORT).show();
                        } else if (res.status == com.prosumerchat.app.ui.profile.QrPayloadPolicy.Status.VALID
                                && res.uid != null) {
                            startActivity(PublicProfileActivity.createIntent(
                                    this, res.uid, null, null, null, null));
                        } else {
                            Snackbar.make(binding.getRoot(), R.string.qr_invalid_code, Snackbar.LENGTH_SHORT).show();
                        }
                    })
                    .addOnFailureListener(e -> {
                        if (binding != null) {
                            Snackbar.make(binding.getRoot(), R.string.qr_scanner_unavailable, Snackbar.LENGTH_SHORT).show();
                        }
                    });
        } catch (Exception e) {
            if (binding != null) {
                Snackbar.make(binding.getRoot(), R.string.qr_scanner_unavailable, Snackbar.LENGTH_SHORT).show();
            }
        }
    }

    private void setupSearchInput() {
        binding.etSearchUsers.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
                // Không xử lý
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                viewModel.onSearchQueryChanged(s != null ? s.toString() : "");
            }

            @Override
            public void afterTextChanged(Editable s) {
                // Không xử lý
            }
        });

        binding.etSearchUsers.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                CharSequence text = binding.etSearchUsers.getText();
                viewModel.submitSearchImmediately(text != null ? text.toString() : "");
                return true;
            }
            return false;
        });

        binding.btnSearchRetry.setOnClickListener(v -> viewModel.retryLastSearch());
    }

    private void setupRecyclerView() {
        adapter = new UserSearchAdapter(new UserSearchAdapter.OnUserSearchActionListener() {
            @Override
            public void onUserClick(UserSearchModel user) {
                Intent intent = PublicProfileActivity.createIntent(
                        SearchActivity.this,
                        user.getUid(),
                        user.getDisplayName(),
                        user.getAvatarUrl(),
                        user.getBio(),
                        null
                );
                startActivity(intent);
            }

            @Override
            public void onAddFriendClick(UserSearchModel user) {
                viewModel.sendFriendRequest(user);
            }

            @Override
            public void onCancelRequestClick(UserSearchModel user) {
                viewModel.cancelFriendRequest(user);
            }

            @Override
            public void onAcceptRequestClick(UserSearchModel user) {
                viewModel.acceptFriendRequest(user);
            }
        });

        binding.rvSearchResults.setLayoutManager(new LinearLayoutManager(this));
        binding.rvSearchResults.setAdapter(adapter);
    }

    private void observeViewModel() {
        viewModel.getSearchResults().observe(this, results ->
                adapter.submitList(results != null ? results : Collections.emptyList()));

        viewModel.isLoading().observe(this, loading ->
                binding.progressSearch.setVisibility(Boolean.TRUE.equals(loading) ? View.VISIBLE : View.GONE));

        viewModel.getUiState().observe(this, this::renderUiState);

        viewModel.isEmailVerified().observe(this, verified -> {
            boolean allowed = Boolean.TRUE.equals(verified);
            binding.tilSearchUsers.setEnabled(allowed);
            binding.etSearchUsers.setEnabled(allowed);
        });

        viewModel.getPendingActionUserIds().observe(this, pendingIds -> {
            if (pendingIds != null) {
                adapter.setPendingUserIds(pendingIds);
            }
        });

        viewModel.getFeedbackMessage().observe(this, message -> {
            if (message != null) {
                String text = message.resolve(this);
                if (!text.trim().isEmpty()) {
                    Snackbar.make(binding.rootSearch, text, Snackbar.LENGTH_SHORT).show();
                }
                viewModel.consumeFeedbackMessage();
            }
        });
    }

    private void renderUiState(@Nullable SearchViewModel.SearchUiState state) {
        if (binding == null || state == null) {
            return;
        }
        switch (state) {
            case IDLE_HINT:
                binding.rvSearchResults.setVisibility(View.GONE);
                binding.layoutSearchState.setVisibility(View.VISIBLE);
                binding.ivSearchStateIcon.setImageResource(R.drawable.ic_search);
                binding.tvSearchStateTitle.setText(R.string.search_idle_title);
                binding.tvSearchStateSubtitle.setText(R.string.search_idle_subtitle);
                binding.btnSearchRetry.setVisibility(View.GONE);
                break;

            case LOADING:
                // Giữ kết quả cũ nếu đang có trong lúc tìm kiếm mới, chỉ ẩn placeholder nếu đã có danh sách
                boolean hasItems = adapter.getItemCount() > 0;
                binding.rvSearchResults.setVisibility(hasItems ? View.VISIBLE : View.GONE);
                binding.layoutSearchState.setVisibility(View.GONE);
                break;

            case RESULTS:
                binding.rvSearchResults.setVisibility(View.VISIBLE);
                binding.layoutSearchState.setVisibility(View.GONE);
                break;

            case EMPTY_RESULT:
                binding.rvSearchResults.setVisibility(View.GONE);
                binding.layoutSearchState.setVisibility(View.VISIBLE);
                binding.ivSearchStateIcon.setImageResource(R.drawable.ic_group_empty);
                binding.tvSearchStateTitle.setText(R.string.search_empty_title);
                binding.tvSearchStateSubtitle.setText(R.string.search_empty_subtitle);
                binding.btnSearchRetry.setVisibility(View.GONE);
                break;

            case ERROR:
                binding.rvSearchResults.setVisibility(View.GONE);
                binding.layoutSearchState.setVisibility(View.VISIBLE);
                binding.ivSearchStateIcon.setImageResource(R.drawable.ic_search);
                binding.tvSearchStateTitle.setText(R.string.search_error_title);
                UiMessage err = viewModel.getErrorMessage().getValue();
                String errText = err != null ? err.resolve(this) : "";
                binding.tvSearchStateSubtitle.setText(
                        !errText.trim().isEmpty() ? errText : getString(R.string.search_error_default)
                );
                binding.btnSearchRetry.setText(R.string.common_retry);
                binding.btnSearchRetry.setOnClickListener(v -> viewModel.retryLastSearch());
                binding.btnSearchRetry.setVisibility(View.VISIBLE);
                break;

            case EMAIL_NOT_VERIFIED:
                binding.rvSearchResults.setVisibility(View.GONE);
                binding.layoutSearchState.setVisibility(View.VISIBLE);
                binding.ivSearchStateIcon.setImageResource(R.drawable.ic_mark_email_unread_24);
                binding.tvSearchStateTitle.setText(R.string.search_email_unverified_title);
                binding.tvSearchStateSubtitle.setText(R.string.search_email_unverified_subtitle);
                binding.btnSearchRetry.setText(R.string.action_verify_now);
                binding.btnSearchRetry.setOnClickListener(v ->
                        startActivity(new Intent(this, VerifyEmailActivity.class)));
                binding.btnSearchRetry.setVisibility(View.VISIBLE);
                break;
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        binding = null;
    }
}
