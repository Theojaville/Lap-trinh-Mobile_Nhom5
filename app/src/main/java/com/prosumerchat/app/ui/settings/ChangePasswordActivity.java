package com.prosumerchat.app.ui.settings;

import android.os.Bundle;
import android.view.View;
import android.view.inputmethod.EditorInfo;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.lifecycle.ViewModelProvider;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.textfield.TextInputEditText;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.prosumerchat.app.R;
import com.prosumerchat.app.databinding.ActivityChangePasswordBinding;
import com.prosumerchat.app.security.ChangePasswordPolicy;
import com.prosumerchat.app.security.SecureScreenHelper;
import com.prosumerchat.app.viewmodel.AuthViewModel;

/**
 * ChangePasswordActivity — Đổi mật khẩu khi đang đăng nhập (Cài đặt → Quyền riêng tư & bảo mật).
 * Xác thực lại bằng mật khẩu hiện tại, đặt mật khẩu mới, rồi đăng xuất các thiết bị khác.
 */
public class ChangePasswordActivity extends AppCompatActivity {

    private ActivityChangePasswordBinding binding;
    private AuthViewModel viewModel;
    private boolean resetEmailSent = false;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        // Màn nhập mật khẩu: luôn chặn chụp / quay màn hình
        SecureScreenHelper.applySecureMode(this, true);
        binding = ActivityChangePasswordBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        ViewCompat.setOnApplyWindowInsetsListener(binding.rootChangePassword, (v, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.ime());
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return insets;
        });

        viewModel = new ViewModelProvider(this).get(AuthViewModel.class);

        binding.toolbar.setNavigationOnClickListener(v -> finish());
        binding.btnChangePassword.setOnClickListener(v -> attemptChange());
        binding.etConfirmPassword.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                attemptChange();
                return true;
            }
            return false;
        });
        binding.btnForgotCurrentPassword.setOnClickListener(v -> confirmSendResetEmail());

        observeViewModel();
    }

    private void attemptChange() {
        String current = textOf(binding.etCurrentPassword);
        String fresh = textOf(binding.etNewPassword);
        String confirm = textOf(binding.etConfirmPassword);

        clearErrors();
        ChangePasswordPolicy.InputError error = ChangePasswordPolicy.validate(current, fresh, confirm);
        switch (error) {
            case CURRENT_EMPTY:
                binding.tilCurrentPassword.setError(getString(R.string.error_current_password_required));
                binding.etCurrentPassword.requestFocus();
                return;
            case NEW_INVALID:
                binding.tilNewPassword.setError(getString(R.string.error_invalid_password));
                binding.etNewPassword.requestFocus();
                return;
            case SAME_AS_CURRENT:
                binding.tilNewPassword.setError(getString(R.string.error_new_password_same_as_current));
                binding.etNewPassword.requestFocus();
                return;
            case CONFIRM_MISMATCH:
                binding.tilConfirmPassword.setError(getString(R.string.error_password_mismatch));
                binding.etConfirmPassword.requestFocus();
                return;
            case NONE:
            default:
                break;
        }
        viewModel.changePassword(current, fresh);
    }

    private void observeViewModel() {
        viewModel.getChangePassResult().observe(this, resource -> {
            if (resource == null) {
                return;
            }
            setLoading(resource.isLoading());
            if (resource.isSuccess()) {
                boolean othersSignedOut = Boolean.TRUE.equals(resource.data);
                new MaterialAlertDialogBuilder(this)
                        .setTitle(R.string.change_password_success_title)
                        .setMessage(othersSignedOut
                                ? R.string.change_password_success
                                : R.string.change_password_success_revoke_failed)
                        .setCancelable(false)
                        .setPositiveButton(android.R.string.ok, (d, w) -> finish())
                        .show();
            } else if (resource.isError()) {
                ChangePasswordPolicy.FailureReason reason =
                        ChangePasswordPolicy.parseReason(resource.errorCode);
                if (reason == ChangePasswordPolicy.FailureReason.WRONG_CURRENT_PASSWORD) {
                    binding.tilCurrentPassword.setError(getString(R.string.error_current_password_wrong));
                    binding.etCurrentPassword.requestFocus();
                } else if (reason == ChangePasswordPolicy.FailureReason.WEAK_PASSWORD) {
                    binding.tilNewPassword.setError(getString(R.string.error_weak_password));
                    binding.etNewPassword.requestFocus();
                } else {
                    showGeneralError(messageFor(reason));
                }
            }
        });

        viewModel.getForgotResult().observe(this, resource -> {
            if (resource == null || resource.isLoading()) {
                return;
            }
            if (resource.isSuccess()) {
                resetEmailSent = true;
                binding.btnForgotCurrentPassword.setEnabled(false);
                showInfo(R.string.change_password_forgot_sent);
            } else {
                showGeneralError(R.string.error_network);
            }
        });
    }

    private void confirmSendResetEmail() {
        if (resetEmailSent) {
            return;
        }
        FirebaseUser user = FirebaseAuth.getInstance().getCurrentUser();
        String email = user != null ? user.getEmail() : null;
        if (email == null || email.trim().isEmpty()) {
            showGeneralError(R.string.error_no_password_account);
            return;
        }
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.change_password_forgot)
                .setMessage(getString(R.string.change_password_forgot_confirm, email))
                .setNegativeButton(R.string.common_cancel, null)
                .setPositiveButton(R.string.change_password_forgot_send,
                        (d, w) -> viewModel.sendPasswordReset(email))
                .show();
    }

    @StringRes
    private static int messageFor(@NonNull ChangePasswordPolicy.FailureReason reason) {
        switch (reason) {
            case TOO_MANY_REQUESTS:
                return R.string.error_too_many_attempts;
            case NETWORK:
                return R.string.error_network;
            case REQUIRES_RECENT_LOGIN:
                return R.string.error_requires_recent_login;
            case NO_PASSWORD_ACCOUNT:
                return R.string.error_no_password_account;
            case WRONG_CURRENT_PASSWORD:
                return R.string.error_current_password_wrong;
            case WEAK_PASSWORD:
                return R.string.error_weak_password;
            case UNKNOWN:
            default:
                return R.string.error_change_password_failed;
        }
    }

    private void setLoading(boolean loading) {
        binding.progressChangePassword.setVisibility(loading ? View.VISIBLE : View.GONE);
        binding.btnChangePassword.setEnabled(!loading);
        binding.etCurrentPassword.setEnabled(!loading);
        binding.etNewPassword.setEnabled(!loading);
        binding.etConfirmPassword.setEnabled(!loading);
    }

    private void clearErrors() {
        binding.tilCurrentPassword.setError(null);
        binding.tilNewPassword.setError(null);
        binding.tilConfirmPassword.setError(null);
        binding.tvChangePasswordError.setVisibility(View.GONE);
    }

    private void showGeneralError(@StringRes int messageRes) {
        binding.tvChangePasswordError.setTextColor(
                com.google.android.material.color.MaterialColors.getColor(
                        binding.tvChangePasswordError, androidx.appcompat.R.attr.colorError));
        binding.tvChangePasswordError.setText(messageRes);
        binding.tvChangePasswordError.setVisibility(View.VISIBLE);
    }

    private void showInfo(@StringRes int messageRes) {
        binding.tvChangePasswordError.setTextColor(
                com.google.android.material.color.MaterialColors.getColor(
                        binding.tvChangePasswordError, androidx.appcompat.R.attr.colorPrimary));
        binding.tvChangePasswordError.setText(messageRes);
        binding.tvChangePasswordError.setVisibility(View.VISIBLE);
    }

    @NonNull
    private static String textOf(@NonNull TextInputEditText field) {
        return field.getText() != null ? field.getText().toString() : "";
    }
}
