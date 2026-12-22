package com.prosumerchat.app.ui.settings;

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

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.snackbar.Snackbar;
import com.prosumerchat.app.R;
import com.prosumerchat.app.databinding.ActivityLinkedDevicesBinding;
import com.prosumerchat.app.security.LinkedDevicePolicy;
import com.prosumerchat.app.security.SecureModeStore;
import com.prosumerchat.app.security.SecureScreenHelper;

import java.util.List;

/**
 * LinkedDevicesActivity (Thẻ 8) — Xem các máy đang đăng nhập và đăng xuất từ xa.
 */
public class LinkedDevicesActivity extends AppCompatActivity {

    private ActivityLinkedDevicesBinding binding;
    private LinkedDevicesViewModel viewModel;
    private LinkedDeviceAdapter adapter;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        binding = ActivityLinkedDevicesBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        ViewCompat.setOnApplyWindowInsetsListener(binding.rootLinkedDevices, (v, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return insets;
        });
        binding.toolbar.setNavigationOnClickListener(v -> finish());

        adapter = new LinkedDeviceAdapter(this::confirmRevoke);
        binding.rvLinkedDevices.setLayoutManager(new LinearLayoutManager(this));
        binding.rvLinkedDevices.setAdapter(adapter);
        binding.btnRevokeAllOthers.setOnClickListener(v -> confirmRevokeAll());

        viewModel = new ViewModelProvider(this).get(LinkedDevicesViewModel.class);
        viewModel.getDevices().observe(this, this::render);
        viewModel.isLoading().observe(this, loading -> updateProgress());
        viewModel.isBusy().observe(this, busy -> {
            boolean b = Boolean.TRUE.equals(busy);
            adapter.setActionsEnabled(!b);
            binding.btnRevokeAllOthers.setEnabled(!b);
            updateProgress();
        });
        viewModel.getEvents().observe(this, event -> {
            if (event == null) {
                return;
            }
            int msg;
            switch (event) {
                case REVOKED:
                    msg = R.string.linked_devices_revoked;
                    break;
                case REVOKED_ALL:
                    msg = R.string.linked_devices_revoked_all;
                    break;
                case ERROR:
                default:
                    msg = R.string.linked_devices_error;
                    break;
            }
            Snackbar.make(binding.getRoot(), msg, Snackbar.LENGTH_SHORT).show();
            viewModel.consumeEvent();
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        SecureScreenHelper.applySecureMode(this, SecureModeStore.getInstance(this).isGlobalSecureMode());
    }

    private void render(@Nullable List<LinkedDevicePolicy.LinkedDevice> devices) {
        adapter.submitList(devices);
        int others = LinkedDevicePolicy.countOtherActive(devices);
        boolean loaded = !Boolean.TRUE.equals(viewModel.isLoading().getValue());
        binding.btnRevokeAllOthers.setVisibility(others > 0 ? View.VISIBLE : View.GONE);
        binding.tvLinkedDevicesEmpty.setVisibility(loaded && others == 0 ? View.VISIBLE : View.GONE);
    }

    private void updateProgress() {
        boolean show = Boolean.TRUE.equals(viewModel.isLoading().getValue())
                || Boolean.TRUE.equals(viewModel.isBusy().getValue());
        binding.progressLinkedDevices.setVisibility(show ? View.VISIBLE : View.GONE);
        if (!Boolean.TRUE.equals(viewModel.isLoading().getValue())) {
            render(viewModel.getDevices().getValue());
        }
    }

    private void confirmRevoke(@NonNull LinkedDevicePolicy.LinkedDevice device) {
        String name = device.deviceName.isEmpty()
                ? getString(R.string.linked_devices_unknown_device)
                : device.deviceName;
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.linked_devices_revoke_confirm_title)
                .setMessage(getString(R.string.linked_devices_revoke_confirm_message, name))
                .setNegativeButton(R.string.common_cancel, null)
                .setPositiveButton(R.string.linked_devices_revoke, (d, w) -> viewModel.revoke(device))
                .show();
    }

    private void confirmRevokeAll() {
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.linked_devices_revoke_all)
                .setMessage(R.string.linked_devices_revoke_all_confirm)
                .setNegativeButton(R.string.common_cancel, null)
                .setPositiveButton(R.string.linked_devices_revoke, (d, w) -> viewModel.revokeAllOthers())
                .show();
    }
}
