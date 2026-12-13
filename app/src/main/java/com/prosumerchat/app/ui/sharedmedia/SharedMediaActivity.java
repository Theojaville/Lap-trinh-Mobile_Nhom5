package com.prosumerchat.app.ui.sharedmedia;

import android.os.Bundle;

import androidx.appcompat.app.AppCompatActivity;

import com.google.android.material.tabs.TabLayoutMediator;
import com.prosumerchat.app.R;
import com.prosumerchat.app.databinding.ActivitySharedMediaBinding;
import com.prosumerchat.app.security.SecureModeStore;
import com.prosumerchat.app.security.SecureScreenHelper;
import com.prosumerchat.app.ui.hub.DevDHubActivity;

/**
 * Kho lưu trữ chung (Shared Media) gồm 4 Tab theo SRS FR-05.04:
 * 0: Ảnh | 1: Tài liệu | 2: Âm thanh | 3: Liên kết (Links).
 */
public class SharedMediaActivity extends AppCompatActivity {
    public static final String EXTRA_CHAT_ID = "extra_chat_id";

    private ActivitySharedMediaBinding binding;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        binding = ActivitySharedMediaBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        String chatId = getIntent().getStringExtra(EXTRA_CHAT_ID);
        if (chatId == null || chatId.isEmpty()) {
            chatId = DevDHubActivity.DEMO_CHAT_ID;
        }

        if (SecureModeStore.getInstance(this).isSecureMode(chatId)) {
            SecureScreenHelper.applySecureMode(this, true);
        }

        binding.toolbar.setNavigationOnClickListener(v -> finish());

        SharedMediaPagerAdapter pagerAdapter = new SharedMediaPagerAdapter(this, chatId);
        binding.viewPager.setAdapter(pagerAdapter);

        int[] tabTitles = new int[]{
                R.string.tab_images,
                R.string.tab_files,
                R.string.tab_audio,
                R.string.tab_links
        };

        new TabLayoutMediator(binding.tabLayout, binding.viewPager,
                (tab, position) -> tab.setText(tabTitles[position])
        ).attach();
    }
}
