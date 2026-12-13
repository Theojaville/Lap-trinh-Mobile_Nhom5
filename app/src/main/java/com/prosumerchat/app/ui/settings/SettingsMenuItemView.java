package com.prosumerchat.app.ui.settings;

import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.TypedArray;
import android.text.TextUtils;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.ColorInt;
import androidx.annotation.DrawableRes;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import androidx.core.widget.ImageViewCompat;

import com.google.android.material.color.MaterialColors;
import com.prosumerchat.app.R;

/**
 * Component tái sử dụng cho từng dòng trong màn hình Cài đặt theo phong cách tối giản:
 * [Icon outline đơn sắc 24dp không nền] [Tiêu đề in đậm] / [Mô tả phụ mờ ~75%].
 *
 * Mặc định mọi icon dùng chung màu ?attr/colorOnSurfaceVariant theo theme (tự đổi Light/Dark).
 * Mục hành động cảnh báo (settingsDestructive=true, vd. Đăng xuất) dùng ?attr/colorError cho cả icon và chữ.
 * Cho phép ghi đè màu icon qua app:settingsIconTint hoặc setIconTint(...) chỉ khi thật sự cần.
 */
public class SettingsMenuItemView extends LinearLayout {

    private ImageView ivItemIcon;
    private TextView tvItemTitle;
    private TextView tvItemSubtitle;
    @Nullable
    private ColorStateList iconTintOverride;

    public SettingsMenuItemView(@NonNull Context context) {
        this(context, null);
    }

    public SettingsMenuItemView(@NonNull Context context, @Nullable AttributeSet attrs) {
        this(context, attrs, 0);
    }

    public SettingsMenuItemView(@NonNull Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init(context, attrs);
    }

    private void init(@NonNull Context context, @Nullable AttributeSet attrs) {
        setOrientation(HORIZONTAL);
        setGravity(Gravity.CENTER_VERTICAL);
        setClickable(true);
        setFocusable(true);

        int padH = getResources().getDimensionPixelSize(R.dimen.settings_item_padding_horizontal);
        int padV = getResources().getDimensionPixelSize(R.dimen.settings_item_padding_vertical);
        setPaddingRelative(padH, padV, padH, padV);

        TypedValue ripple = new TypedValue();
        if (context.getTheme().resolveAttribute(android.R.attr.selectableItemBackground, ripple, true)) {
            setBackgroundResource(ripple.resourceId);
        }

        LayoutInflater.from(context).inflate(R.layout.view_settings_menu_item, this, true);
        ivItemIcon = findViewById(R.id.ivItemIcon);
        tvItemTitle = findViewById(R.id.tvItemTitle);
        tvItemSubtitle = findViewById(R.id.tvItemSubtitle);

        boolean destructive = false;
        if (attrs != null) {
            TypedArray a = context.obtainStyledAttributes(attrs, R.styleable.SettingsMenuItemView);
            try {
                int iconRes = a.getResourceId(R.styleable.SettingsMenuItemView_settingsIcon, 0);
                if (iconRes != 0) {
                    ivItemIcon.setImageResource(iconRes);
                }
                if (a.hasValue(R.styleable.SettingsMenuItemView_settingsIconTint)) {
                    iconTintOverride = a.getColorStateList(R.styleable.SettingsMenuItemView_settingsIconTint);
                }
                CharSequence title = a.getText(R.styleable.SettingsMenuItemView_settingsTitle);
                if (title != null) {
                    tvItemTitle.setText(title);
                }
                CharSequence subtitle = a.getText(R.styleable.SettingsMenuItemView_settingsSubtitle);
                setSubtitle(subtitle);

                destructive = a.getBoolean(R.styleable.SettingsMenuItemView_settingsDestructive, false);
            } finally {
                a.recycle();
            }
        }
        applyVisualStyle(destructive);
    }

    public void configure(@DrawableRes int iconRes,
                          @StringRes int titleRes,
                          @Nullable CharSequence subtitle,
                          boolean destructive,
                          @Nullable OnClickListener listener) {
        ivItemIcon.setImageResource(iconRes);
        tvItemTitle.setText(titleRes);
        setSubtitle(subtitle);
        iconTintOverride = null;
        applyVisualStyle(destructive);
        setOnClickListener(listener);
    }

    public void setIconTint(@ColorInt int color) {
        iconTintOverride = ColorStateList.valueOf(color);
        ImageViewCompat.setImageTintList(ivItemIcon, iconTintOverride);
    }

    public void setTitle(@NonNull CharSequence title) {
        tvItemTitle.setText(title);
    }

    public void setSubtitle(@Nullable CharSequence subtitle) {
        if (TextUtils.isEmpty(subtitle)) {
            tvItemSubtitle.setVisibility(GONE);
        } else {
            tvItemSubtitle.setVisibility(VISIBLE);
            tvItemSubtitle.setText(subtitle);
        }
    }

    private void applyVisualStyle(boolean destructive) {
        @ColorInt int titleColor = MaterialColors.getColor(
                this,
                destructive ? androidx.appcompat.R.attr.colorError : com.google.android.material.R.attr.colorOnSurface
        );
        tvItemTitle.setTextColor(titleColor);

        if (iconTintOverride != null) {
            ImageViewCompat.setImageTintList(ivItemIcon, iconTintOverride);
        } else {
            @ColorInt int iconColor = MaterialColors.getColor(
                    this,
                    destructive
                            ? androidx.appcompat.R.attr.colorError
                            : com.google.android.material.R.attr.colorOnSurfaceVariant
            );
            ImageViewCompat.setImageTintList(ivItemIcon, ColorStateList.valueOf(iconColor));
        }
    }
}
