package com.prosumerchat.app.util;

import android.content.Context;
import android.content.res.Configuration;

import androidx.annotation.NonNull;
import androidx.annotation.StringRes;

import com.prosumerchat.app.security.SecurePreferencesManager;

import java.util.Locale;

/**
 * AppLocale — Nguồn duy nhất lấy ngôn ngữ đã chọn trong ứng dụng ("vi" / "en")
 * để dùng cho thông báo, cuộc gọi, kho dữ liệu và định dạng ngày (không phụ thuộc ngôn ngữ máy).
 */
public final class AppLocale {

    private AppLocale() {
    }

    @NonNull
    public static String getLanguageTag(@NonNull Context context) {
        try {
            String tag = SecurePreferencesManager.getInstance(context.getApplicationContext())
                    .getPreferredLanguage();
            if ("en".equalsIgnoreCase(tag)) {
                return "en";
            }
        } catch (Exception ignored) {
        }
        return "vi";
    }

    public static boolean isVietnamese(@NonNull Context context) {
        return !"en".equalsIgnoreCase(getLanguageTag(context));
    }

    @NonNull
    public static Locale getLocale(@NonNull Context context) {
        return isVietnamese(context) ? new Locale("vi", "VN") : Locale.ENGLISH;
    }

    @NonNull
    public static Context getLocalizedContext(@NonNull Context context) {
        Locale target = getLocale(context);
        Configuration config = new Configuration(context.getResources().getConfiguration());
        config.setLocale(target);
        return context.createConfigurationContext(config);
    }

    @NonNull
    public static String getString(@NonNull Context context, @StringRes int resId, Object... args) {
        Context localized = getLocalizedContext(context);
        return args == null || args.length == 0
                ? localized.getString(resId)
                : localized.getString(resId, args);
    }
}
