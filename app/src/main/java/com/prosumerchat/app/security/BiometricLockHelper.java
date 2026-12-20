package com.prosumerchat.app.security;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.biometric.BiometricManager;
import androidx.biometric.BiometricPrompt;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.FragmentActivity;

import java.util.concurrent.Executor;

/**
 * BiometricLockHelper — Wrapper cho AndroidX BiometricPrompt hỗ trợ:
 * BIOMETRIC_STRONG | BIOMETRIC_WEAK | DEVICE_CREDENTIAL (fallback PIN / Pattern / Password).
 *
 * Lưu ý AndroidX: khi có DEVICE_CREDENTIAL, tuyệt đối không gọi setNegativeButtonText().
 */
public final class BiometricLockHelper {

    public static final int ALLOWED_AUTHENTICATORS =
            BiometricManager.Authenticators.BIOMETRIC_STRONG
                    | BiometricManager.Authenticators.BIOMETRIC_WEAK
                    | BiometricManager.Authenticators.DEVICE_CREDENTIAL;

    public interface AuthCallback {
        void onSucceeded();
        void onCancelledOrFailed();
    }

    private BiometricLockHelper() {
    }

    public static boolean canAuthenticate(@NonNull Context context) {
        BiometricManager manager = BiometricManager.from(context.getApplicationContext());
        return manager.canAuthenticate(ALLOWED_AUTHENTICATORS) == BiometricManager.BIOMETRIC_SUCCESS;
    }

    public static void authenticate(
            @NonNull FragmentActivity activity,
            @NonNull String title,
            @Nullable String subtitle,
            @NonNull AuthCallback callback
    ) {
        if (activity.isFinishing() || activity.isDestroyed()) {
            callback.onCancelledOrFailed();
            return;
        }
        Executor mainExecutor = ContextCompat.getMainExecutor(activity);
        AppLockManager.getInstance().setCredentialPromptInFlight(true);

        BiometricPrompt prompt = new BiometricPrompt(
                activity,
                mainExecutor,
                new BiometricPrompt.AuthenticationCallback() {
                    @Override
                    public void onAuthenticationSucceeded(@NonNull BiometricPrompt.AuthenticationResult result) {
                        super.onAuthenticationSucceeded(result);
                        AppLockManager.getInstance().setCredentialPromptInFlight(false);
                        callback.onSucceeded();
                    }

                    @Override
                    public void onAuthenticationError(int errorCode, @NonNull CharSequence errString) {
                        super.onAuthenticationError(errorCode, errString);
                        AppLockManager.getInstance().setCredentialPromptInFlight(false);
                        callback.onCancelledOrFailed();
                    }

                    @Override
                    public void onAuthenticationFailed() {
                        super.onAuthenticationFailed();
                        // Hệ thống tự cho phép thử lại ngay trên hộp thoại; không đóng callback sớm
                    }
                }
        );

        BiometricPrompt.PromptInfo.Builder builder = new BiometricPrompt.PromptInfo.Builder()
                .setTitle(title)
                .setAllowedAuthenticators(ALLOWED_AUTHENTICATORS);
        if (subtitle != null && !subtitle.trim().isEmpty()) {
            builder.setSubtitle(subtitle);
        }

        try {
            prompt.authenticate(builder.build());
        } catch (Exception ex) {
            AppLockManager.getInstance().setCredentialPromptInFlight(false);
            callback.onCancelledOrFailed();
        }
    }
}
