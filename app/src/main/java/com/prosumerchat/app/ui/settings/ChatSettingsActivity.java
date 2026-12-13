package com.prosumerchat.app.ui.settings;

import android.os.Bundle;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.app.AppCompatDelegate;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.snackbar.Snackbar;
import com.prosumerchat.app.R;
import com.prosumerchat.app.databinding.ActivityChatSettingsBinding;
import com.prosumerchat.app.media.cache.MediaCacheManager;
import com.prosumerchat.app.security.SecurePreferencesManager;
import com.prosumerchat.app.util.AppExecutors;

/**
 * Màn hình Cài đặt chat: cỡ chữ, giao diện sáng/tối, tự động tải media, xóa cache cục bộ.
 */
public class ChatSettingsActivity extends AppCompatActivity {

    private static final String[] FONT_KEYS = {
            SecurePreferencesManager.FONT_SIZE_SMALL,
            SecurePreferencesManager.FONT_SIZE_MEDIUM,
            SecurePreferencesManager.FONT_SIZE_LARGE
    };

    private static final String[] THEME_KEYS = {
            SecurePreferencesManager.THEME_SYSTEM,
            SecurePreferencesManager.THEME_LIGHT,
            SecurePreferencesManager.THEME_DARK
    };

    private ActivityChatSettingsBinding binding;
    private SecurePreferencesManager securePrefs;
    private MediaCacheManager cacheManager;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        binding = ActivityChatSettingsBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        ViewCompat.setOnApplyWindowInsetsListener(binding.rootChatSettings, (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom);
            return insets;
        });

        securePrefs = SecurePreferencesManager.getInstance(this);
        cacheManager = new MediaCacheManager(this);

        binding.toolbar.setNavigationOnClickListener(v -> finish());

        updateFontSummary();
        updateThemeSummary();

        binding.cardFontSize.setOnClickListener(v -> showFontSizeDialog());
        binding.cardTheme.setOnClickListener(v -> showThemeDialog());

        binding.switchAutoDownload.setChecked(securePrefs.isAutoDownloadMedia());
        binding.switchAutoDownload.setOnCheckedChangeListener((btn, isChecked) ->
                securePrefs.setAutoDownloadMedia(isChecked)
        );
        binding.cardAutoDownload.setOnClickListener(v -> binding.switchAutoDownload.toggle());

        binding.cardClearCache.setOnClickListener(v -> confirmClearCache());
    }

    private void updateFontSummary() {
        String current = securePrefs.getChatFontSize();
        int resId = R.string.chat_settings_font_medium;
        if (SecurePreferencesManager.FONT_SIZE_SMALL.equals(current)) {
            resId = R.string.chat_settings_font_small;
        } else if (SecurePreferencesManager.FONT_SIZE_LARGE.equals(current)) {
            resId = R.string.chat_settings_font_large;
        }
        binding.tvFontSizeValue.setText(resId);
    }

    private void showFontSizeDialog() {
        String[] labels = new String[]{
                getString(R.string.chat_settings_font_small),
                getString(R.string.chat_settings_font_medium),
                getString(R.string.chat_settings_font_large)
        };
        String current = securePrefs.getChatFontSize();
        int checked = 1;
        if (SecurePreferencesManager.FONT_SIZE_SMALL.equals(current)) {
            checked = 0;
        } else if (SecurePreferencesManager.FONT_SIZE_LARGE.equals(current)) {
            checked = 2;
        }

        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.chat_settings_font_size)
                .setSingleChoiceItems(labels, checked, (dialog, which) -> {
                    securePrefs.setChatFontSize(FONT_KEYS[which]);
                    updateFontSummary();
                    dialog.dismiss();
                })
                .setNegativeButton(R.string.common_cancel, null)
                .show();
    }

    private void updateThemeSummary() {
        String current = securePrefs.getThemeMode();
        int resId = R.string.chat_settings_theme_system;
        if (SecurePreferencesManager.THEME_LIGHT.equals(current)) {
            resId = R.string.chat_settings_theme_light;
        } else if (SecurePreferencesManager.THEME_DARK.equals(current)) {
            resId = R.string.chat_settings_theme_dark;
        }
        binding.tvThemeValue.setText(resId);
    }

    private void showThemeDialog() {
        String[] labels = new String[]{
                getString(R.string.chat_settings_theme_system),
                getString(R.string.chat_settings_theme_light),
                getString(R.string.chat_settings_theme_dark)
        };
        String current = securePrefs.getThemeMode();
        int checked = 0;
        if (SecurePreferencesManager.THEME_LIGHT.equals(current)) {
            checked = 1;
        } else if (SecurePreferencesManager.THEME_DARK.equals(current)) {
            checked = 2;
        }

        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.chat_settings_theme)
                .setSingleChoiceItems(labels, checked, (dialog, which) -> {
                    String chosen = THEME_KEYS[which];
                    securePrefs.setThemeMode(chosen);
                    updateThemeSummary();
                    int nightMode;
                    if (SecurePreferencesManager.THEME_LIGHT.equals(chosen)) {
                        nightMode = AppCompatDelegate.MODE_NIGHT_NO;
                    } else if (SecurePreferencesManager.THEME_DARK.equals(chosen)) {
                        nightMode = AppCompatDelegate.MODE_NIGHT_YES;
                    } else {
                        nightMode = AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM;
                    }
                    AppCompatDelegate.setDefaultNightMode(nightMode);
                    dialog.dismiss();
                })
                .setNegativeButton(R.string.common_cancel, null)
                .show();
    }

    private void confirmClearCache() {
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.chat_settings_clear_cache)
                .setMessage(R.string.chat_settings_clear_cache_confirm)
                .setNegativeButton(R.string.common_cancel, null)
                .setPositiveButton(R.string.chat_settings_clear_cache, (dialog, which) ->
                        AppExecutors.getInstance().diskIO().execute(() -> {
                            cacheManager.clearLruCacheToZero();
                            runOnUiThread(() -> {
                                if (binding != null) {
                                    Snackbar.make(binding.getRoot(), R.string.chat_settings_cache_cleared, Snackbar.LENGTH_SHORT).show();
                                }
                            });
                        })
                )
                .show();
    }
}
