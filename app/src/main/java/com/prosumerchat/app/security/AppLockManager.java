package com.prosumerchat.app.security;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.lifecycle.DefaultLifecycleObserver;
import androidx.lifecycle.LifecycleOwner;
import androidx.lifecycle.ProcessLifecycleOwner;

import com.google.firebase.auth.FirebaseAuth;
import com.prosumerchat.app.ui.auth.ForgotPasswordActivity;
import com.prosumerchat.app.ui.auth.LoginActivity;
import com.prosumerchat.app.ui.auth.RegisterActivity;
import com.prosumerchat.app.ui.call.InCallActivity;
import com.prosumerchat.app.ui.call.IncomingCallActivity;
import com.prosumerchat.app.ui.lock.AppLockActivity;

import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

/**
 * AppLockManager — Giám sát vòng đời toàn ứng dụng (ProcessLifecycleOwner) cho Thẻ 3:
 * - Khoá toàn ứng dụng khi mở mới (nếu bật) hoặc quay lại từ nền quá thời gian chờ.
 * - Giữ cache RAM unlockedSecureChatIds cho các phòng chat mật đã xác thực trong phiên,
 *   tự xoá sạch khi quá hạn nền hoặc khi đăng xuất.
 */
public final class AppLockManager implements DefaultLifecycleObserver, Application.ActivityLifecycleCallbacks {

    private static volatile AppLockManager instance;

    private final Set<String> unlockedSecureChatIds = Collections.synchronizedSet(new HashSet<>());
    private Context appContext;
    private boolean initialized = false;
    private boolean appLocked = false;
    private boolean credentialPromptInFlight = false;

    private AppLockManager() {
    }

    @NonNull
    public static AppLockManager getInstance() {
        if (instance == null) {
            synchronized (AppLockManager.class) {
                if (instance == null) {
                    instance = new AppLockManager();
                }
            }
        }
        return instance;
    }

    public synchronized void initialize(@NonNull Application application) {
        if (initialized) {
            return;
        }
        this.appContext = application.getApplicationContext();
        this.initialized = true;

        SecurePreferencesManager prefs = SecurePreferencesManager.getInstance(appContext);
        if (prefs.isBiometricEnabled() && isSignedIn() && BiometricLockHelper.canAuthenticate(appContext)) {
            appLocked = true;
        }
        ProcessLifecycleOwner.get().getLifecycle().addObserver(this);
        application.registerActivityLifecycleCallbacks(this);
    }

    public void setCredentialPromptInFlight(boolean inFlight) {
        this.credentialPromptInFlight = inFlight;
    }

    public boolean isAppLocked() {
        return appLocked;
    }

    public void onAppUnlocked() {
        appLocked = false;
        if (appContext != null) {
            SecurePreferencesManager.getInstance(appContext).setLastBackgroundTimestamp(0L);
        }
    }

    public void markSecureChatUnlocked(@Nullable String chatId) {
        if (chatId != null && !chatId.trim().isEmpty()) {
            unlockedSecureChatIds.add(chatId);
        }
    }

    public void clearSessionLocks() {
        unlockedSecureChatIds.clear();
        appLocked = false;
        if (appContext != null) {
            SecurePreferencesManager.getInstance(appContext).setLastBackgroundTimestamp(0L);
        }
    }

    public boolean shouldPromptForSecureChat(@Nullable String chatId, boolean isSecureMode) {
        boolean canAuth = appContext != null && BiometricLockHelper.canAuthenticate(appContext);
        return BiometricTimeoutPolicy.shouldRequireSecureChatAuth(
                isSecureMode,
                chatId,
                unlockedSecureChatIds,
                canAuth
        );
    }

    @Override
    public void onStop(@NonNull LifecycleOwner owner) {
        if (appContext == null || credentialPromptInFlight) {
            return;
        }
        SecurePreferencesManager prefs = SecurePreferencesManager.getInstance(appContext);
        long now = System.currentTimeMillis();
        prefs.setLastBackgroundTimestamp(now);
        if (prefs.getBiometricTimeoutSeconds() == BiometricTimeoutPolicy.TIMEOUT_IMMEDIATE) {
            unlockedSecureChatIds.clear();
            if (prefs.isBiometricEnabled() && isSignedIn() && BiometricLockHelper.canAuthenticate(appContext)) {
                appLocked = true;
            }
        }
    }

    @Override
    public void onStart(@NonNull LifecycleOwner owner) {
        if (appContext == null) {
            return;
        }
        SecurePreferencesManager prefs = SecurePreferencesManager.getInstance(appContext);
        long lastBg = prefs.getLastBackgroundTimestamp();
        long now = System.currentTimeMillis();
        int timeoutSec = prefs.getBiometricTimeoutSeconds();

        if (BiometricTimeoutPolicy.hasTimeoutExpired(lastBg, now, timeoutSec)) {
            unlockedSecureChatIds.clear();
        }

        if (isSignedIn()
                && BiometricLockHelper.canAuthenticate(appContext)
                && BiometricTimeoutPolicy.shouldLockApp(
                        prefs.isBiometricEnabled(),
                        appLocked,
                        lastBg,
                        now,
                        timeoutSec
                )) {
            appLocked = true;
        }
    }

    @Override
    public void onActivityResumed(@NonNull Activity activity) {
        if (appContext == null || !appLocked || isExemptActivity(activity)) {
            return;
        }
        if (!isSignedIn() || !BiometricLockHelper.canAuthenticate(appContext)) {
            appLocked = false;
            return;
        }
        Intent lockIntent = new Intent(activity, AppLockActivity.class);
        lockIntent.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
        activity.startActivity(lockIntent);
    }

    private boolean isExemptActivity(@NonNull Activity activity) {
        return activity instanceof AppLockActivity
                || activity instanceof LoginActivity
                || activity instanceof RegisterActivity
                || activity instanceof ForgotPasswordActivity
                || activity instanceof IncomingCallActivity
                || activity instanceof InCallActivity;
    }

    private boolean isSignedIn() {
        try {
            return FirebaseAuth.getInstance().getCurrentUser() != null;
        } catch (IllegalStateException ex) {
            return false;
        }
    }

    @Override
    public void onActivityCreated(@NonNull Activity activity, @Nullable Bundle savedInstanceState) {
    }

    @Override
    public void onActivityStarted(@NonNull Activity activity) {
    }

    @Override
    public void onActivityPaused(@NonNull Activity activity) {
    }

    @Override
    public void onActivityStopped(@NonNull Activity activity) {
    }

    @Override
    public void onActivitySaveInstanceState(@NonNull Activity activity, @NonNull Bundle outState) {
    }

    @Override
    public void onActivityDestroyed(@NonNull Activity activity) {
    }
}
