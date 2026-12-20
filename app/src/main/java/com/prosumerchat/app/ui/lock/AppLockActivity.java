package com.prosumerchat.app.ui.lock;

import android.os.Bundle;

import androidx.activity.OnBackPressedCallback;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.prosumerchat.app.R;
import com.prosumerchat.app.databinding.ActivityAppLockBinding;
import com.prosumerchat.app.security.AppLockManager;
import com.prosumerchat.app.security.BiometricLockHelper;
import com.prosumerchat.app.security.SecureScreenHelper;

/**
 * AppLockActivity — Màn hình khoá toàn ứng dụng bằng sinh trắc học / mã PIN thiết bị (Thẻ 3).
 * Luôn bật FLAG_SECURE để không lộ ảnh thu nhỏ ở Recent Apps, và chặn nút Back bằng moveTaskToBack.
 */
public class AppLockActivity extends AppCompatActivity {

    private ActivityAppLockBinding binding;
    private boolean promptTriggeredOnStart = false;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        SecureScreenHelper.applySecureMode(this, true);

        binding = ActivityAppLockBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        ViewCompat.setOnApplyWindowInsetsListener(binding.rootAppLock, (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(
                    v.getPaddingLeft() + systemBars.left,
                    systemBars.top,
                    v.getPaddingRight() + systemBars.right,
                    systemBars.bottom
            );
            return insets;
        });

        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                moveTaskToBack(true);
            }
        });

        binding.btnUnlockApp.setOnClickListener(v -> triggerUnlockPrompt());
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (!AppLockManager.getInstance().isAppLocked()) {
            finish();
            return;
        }
        if (!promptTriggeredOnStart) {
            promptTriggeredOnStart = true;
            binding.rootAppLock.post(this::triggerUnlockPrompt);
        }
    }

    private void triggerUnlockPrompt() {
        if (isFinishing() || isDestroyed()) {
            return;
        }
        BiometricLockHelper.authenticate(
                this,
                getString(R.string.app_lock_prompt_title),
                getString(R.string.app_lock_prompt_subtitle),
                new BiometricLockHelper.AuthCallback() {
                    @Override
                    public void onSucceeded() {
                        AppLockManager.getInstance().onAppUnlocked();
                        finish();
                    }

                    @Override
                    public void onCancelledOrFailed() {
                        // Giữ nguyên AppLockActivity để người dùng nhấn Mở khoá thử lại
                    }
                }
        );
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        binding = null;
    }
}
