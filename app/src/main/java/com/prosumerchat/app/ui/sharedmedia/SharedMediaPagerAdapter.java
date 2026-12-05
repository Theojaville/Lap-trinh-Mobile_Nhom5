package com.prosumerchat.app.ui.sharedmedia;

import androidx.annotation.NonNull;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentActivity;
import androidx.viewpager2.adapter.FragmentStateAdapter;

public class SharedMediaPagerAdapter extends FragmentStateAdapter {
    private final String chatId;

    public SharedMediaPagerAdapter(@NonNull FragmentActivity fragmentActivity, @NonNull String chatId) {
        super(fragmentActivity);
        this.chatId = chatId;
    }

    @NonNull
    @Override
    public Fragment createFragment(int position) {
        return SharedMediaListFragment.newInstance(chatId, position);
    }

    @Override
    public int getItemCount() {
        return 4;
    }
}
