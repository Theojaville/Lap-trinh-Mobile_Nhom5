package com.prosumerchat.app.ui.common;

import android.app.Activity;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.view.View;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.ColorInt;
import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.core.widget.ImageViewCompat;

import com.prosumerchat.app.R;
import com.prosumerchat.app.ui.friends.FriendsActivity;
import com.prosumerchat.app.ui.main.MainActivity;
import com.prosumerchat.app.ui.profile.ProfileActivity;

/**
 * Helper binding the shared OTTER 3-tab bottom navigation bar across Chats, Contacts, and Settings.
 */
public final class OtterBottomNavHelper {

    public static final int TAB_CHATS = 0;
    public static final int TAB_CONTACTS = 1;
    public static final int TAB_SETTINGS = 2;

    private OtterBottomNavHelper() {
    }

    public static void bind(@NonNull Activity activity, @NonNull View navRoot, int activeTab) {
        View tabChats = navRoot.findViewById(R.id.nav_tab_chats);
        View tabContacts = navRoot.findViewById(R.id.nav_tab_contacts);
        View tabSettings = navRoot.findViewById(R.id.nav_tab_settings);

        ImageView ivChats = navRoot.findViewById(R.id.iv_nav_chats);
        ImageView ivContacts = navRoot.findViewById(R.id.iv_nav_contacts);
        ImageView ivSettings = navRoot.findViewById(R.id.iv_nav_settings);

        TextView tvChats = navRoot.findViewById(R.id.tv_nav_chats);
        TextView tvContacts = navRoot.findViewById(R.id.tv_nav_contacts);
        TextView tvSettings = navRoot.findViewById(R.id.tv_nav_settings);

        @ColorInt int activeColor = ContextCompat.getColor(activity, R.color.otter_nav_active);
        @ColorInt int inactiveColor = ContextCompat.getColor(activity, R.color.otter_nav_inactive);

        applyTabState(ivChats, tvChats, activeTab == TAB_CHATS, activeColor, inactiveColor);
        applyTabState(ivContacts, tvContacts, activeTab == TAB_CONTACTS, activeColor, inactiveColor);
        applyTabState(ivSettings, tvSettings, activeTab == TAB_SETTINGS, activeColor, inactiveColor);

        ivChats.setImageResource(activeTab == TAB_CHATS ? R.drawable.ic_chat_bubble : R.drawable.ic_chat_bubble_outline);
        ivContacts.setImageResource(activeTab == TAB_CONTACTS ? R.drawable.ic_people : R.drawable.ic_people_outline);

        tabChats.setOnClickListener(v -> {
            if (activeTab == TAB_CHATS) {
                return;
            }
            Intent intent = new Intent(activity, MainActivity.class);
            intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            activity.startActivity(intent);
            activity.overridePendingTransition(0, 0);
            if (!(activity instanceof MainActivity)) {
                activity.finish();
            }
        });

        tabContacts.setOnClickListener(v -> {
            if (activeTab == TAB_CONTACTS) {
                return;
            }
            Intent intent = new Intent(activity, FriendsActivity.class);
            intent.addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
            activity.startActivity(intent);
            activity.overridePendingTransition(0, 0);
            if (!(activity instanceof MainActivity)) {
                activity.finish();
            }
        });

        tabSettings.setOnClickListener(v -> {
            if (activeTab == TAB_SETTINGS) {
                return;
            }
            Intent intent = new Intent(activity, ProfileActivity.class);
            intent.addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
            activity.startActivity(intent);
            activity.overridePendingTransition(0, 0);
            if (!(activity instanceof MainActivity)) {
                activity.finish();
            }
        });
    }

    private static void applyTabState(@NonNull ImageView icon,
                                      @NonNull TextView label,
                                      boolean active,
                                      @ColorInt int activeColor,
                                      @ColorInt int inactiveColor) {
        @ColorInt int color = active ? activeColor : inactiveColor;
        ImageViewCompat.setImageTintList(icon, ColorStateList.valueOf(color));
        label.setTextColor(color);
    }
}
