package com.prosumerchat.app.ui.group;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.lifecycle.ViewModelProvider;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.prosumerchat.app.R;
import com.prosumerchat.app.data.remote.firebase.AuditLogAction;
import com.prosumerchat.app.databinding.ActivityGroupAuditLogBinding;
import com.prosumerchat.app.security.SecureModeStore;
import com.prosumerchat.app.security.SecureScreenHelper;

import java.util.List;

/**
 * Thẻ 4 — Màn Nhật ký quản trị nhóm (chỉ OWNER / MODERATOR mở được từ Thông tin nhóm).
 */
public class GroupAuditLogActivity extends AppCompatActivity {

    public static final String EXTRA_CHAT_ID = "extra_chat_id";

    private ActivityGroupAuditLogBinding binding;
    private GroupAuditLogViewModel viewModel;
    private AuditLogAdapter adapter;

    @NonNull
    public static Intent createIntent(@NonNull Context context, @NonNull String chatId) {
        return new Intent(context, GroupAuditLogActivity.class).putExtra(EXTRA_CHAT_ID, chatId);
    }

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        String chatId = getIntent().getStringExtra(EXTRA_CHAT_ID);
        if (chatId == null || chatId.trim().isEmpty()) {
            finish();
            return;
        }
        binding = ActivityGroupAuditLogBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());
        SecureScreenHelper.applySecureMode(this, SecureModeStore.getInstance(this).isSecureMode(chatId));

        ViewCompat.setOnApplyWindowInsetsListener(binding.rootAuditLog, (v, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return insets;
        });
        binding.toolbar.setNavigationOnClickListener(v -> finish());

        adapter = new AuditLogAdapter();
        LinearLayoutManager lm = new LinearLayoutManager(this);
        binding.rvAuditLog.setLayoutManager(lm);
        binding.rvAuditLog.setAdapter(adapter);
        binding.rvAuditLog.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrolled(@NonNull RecyclerView rv, int dx, int dy) {
                if (dy > 0 && viewModel.canLoadMore()
                        && lm.findLastVisibleItemPosition() >= adapter.getItemCount() - 5) {
                    viewModel.loadMore();
                }
            }
        });

        viewModel = new ViewModelProvider(this).get(GroupAuditLogViewModel.class);
        setupFilterChips();
        binding.btnAuditRetry.setOnClickListener(v -> viewModel.refresh());

        viewModel.getRows().observe(this, this::render);
        viewModel.getMemberNames().observe(this, names -> {
            if (names != null) {
                adapter.setMemberNames(names);
            }
        });
        viewModel.isLoading().observe(this, loading -> {
            boolean busy = Boolean.TRUE.equals(loading);
            binding.progressAuditLog.setVisibility(busy ? View.VISIBLE : View.GONE);
            renderEmptyState();
        });
        viewModel.hasError().observe(this, err -> renderEmptyState());
        viewModel.init(chatId);
    }

    private void setupFilterChips() {
        binding.chipAuditAll.setOnClickListener(v -> viewModel.setFilter(AuditLogAction.Category.ALL));
        binding.chipAuditMembers.setOnClickListener(v -> viewModel.setFilter(AuditLogAction.Category.MEMBERS));
        binding.chipAuditRoles.setOnClickListener(v -> viewModel.setFilter(AuditLogAction.Category.ROLES));
        binding.chipAuditSettings.setOnClickListener(v -> viewModel.setFilter(AuditLogAction.Category.SETTINGS));
        binding.chipAuditMessages.setOnClickListener(v -> viewModel.setFilter(AuditLogAction.Category.MESSAGES));
        int checked;
        switch (viewModel.getFilter()) {
            case MEMBERS:
                checked = R.id.chipAuditMembers;
                break;
            case ROLES:
                checked = R.id.chipAuditRoles;
                break;
            case SETTINGS:
                checked = R.id.chipAuditSettings;
                break;
            case MESSAGES:
                checked = R.id.chipAuditMessages;
                break;
            case ALL:
            default:
                checked = R.id.chipAuditAll;
                break;
        }
        binding.chipGroupAuditFilter.check(checked);
    }

    private void render(@Nullable List<AuditLogListBuilder.Row> rows) {
        adapter.submitList(rows);
        renderEmptyState();
    }

    private void renderEmptyState() {
        if (binding == null) {
            return;
        }
        List<AuditLogListBuilder.Row> rows = viewModel.getRows().getValue();
        boolean empty = rows == null || rows.isEmpty();
        boolean loading = Boolean.TRUE.equals(viewModel.isLoading().getValue());
        boolean error = Boolean.TRUE.equals(viewModel.hasError().getValue());
        if (!empty || loading) {
            binding.layoutAuditEmpty.setVisibility(View.GONE);
            return;
        }
        binding.layoutAuditEmpty.setVisibility(View.VISIBLE);
        binding.tvAuditEmpty.setText(error ? R.string.group_audit_load_failed : R.string.group_audit_empty);
        binding.btnAuditRetry.setVisibility(error ? View.VISIBLE : View.GONE);
    }
}
