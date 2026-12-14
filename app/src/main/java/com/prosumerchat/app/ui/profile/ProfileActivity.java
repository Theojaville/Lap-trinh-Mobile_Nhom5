package com.prosumerchat.app.ui.profile;

import android.content.Intent;
import android.os.Bundle;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;

import com.prosumerchat.app.ui.settings.SettingsActivity;

/**
 * ProfileActivity — Theo thiết kế OTTER Flat (interface/otter_profile*), Thẻ Hồ sơ cá nhân đã
 * được hợp nhất trực tiếp vào tab Cài đặt (SettingsActivity). Mọi Intent cũ mở ProfileActivity
 * sẽ được chuyển tiếp liền mạch sang SettingsActivity.
 */
public class ProfileActivity extends AppCompatActivity {

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Intent intent = new Intent(this, SettingsActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
        startActivity(intent);
        overridePendingTransition(0, 0);
        finish();
    }
}
