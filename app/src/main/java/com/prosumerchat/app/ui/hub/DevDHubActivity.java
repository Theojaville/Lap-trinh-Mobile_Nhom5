package com.prosumerchat.app.ui.hub;

import android.content.Intent;
import android.os.Bundle;

import androidx.appcompat.app.AppCompatActivity;

import com.prosumerchat.app.R;
import com.prosumerchat.app.data.remote.CloudinaryConfig;
import com.prosumerchat.app.databinding.ActivityDevDHubBinding;
import com.prosumerchat.app.ui.avatar.AvatarCropActivity;
import com.prosumerchat.app.ui.chat.MediaChatDemoActivity;
import com.prosumerchat.app.ui.settings.SettingsActivity;
import com.prosumerchat.app.ui.sharedmedia.SharedMediaActivity;
import com.prosumerchat.app.ui.storage.StorageManagementActivity;

/**
 * Màn hình trung tâm kiểm thử & trình diễn độc lập toàn bộ phần việc Dev D (Cẩm Thúy - Nhóm 5).
 */
public class DevDHubActivity extends AppCompatActivity {
    public static final String DEMO_CHAT_ID = "demo_dev_d_chat_01";
    public static final String DEMO_UID = "dev_d_camthuy";

    private ActivityDevDHubBinding binding;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        binding = ActivityDevDHubBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        if (CloudinaryConfig.isConfigured()) {
            binding.tvCloudinaryStatus.setText(
                    getString(R.string.hub_cloudinary_status_ok, CloudinaryConfig.getCloudName())
            );
        } else {
            binding.tvCloudinaryStatus.setText(R.string.hub_cloudinary_status_missing);
        }

        binding.cardOpenMediaChat.setOnClickListener(v -> {
            Intent intent = new Intent(this, MediaChatDemoActivity.class);
            intent.putExtra(MediaChatDemoActivity.EXTRA_CHAT_ID, DEMO_CHAT_ID);
            startActivity(intent);
        });

        binding.cardOpenAvatarCrop.setOnClickListener(v -> {
            Intent intent = new Intent(this, AvatarCropActivity.class);
            intent.putExtra(AvatarCropActivity.EXTRA_UID, DEMO_UID);
            startActivity(intent);
        });

        binding.cardOpenSharedMedia.setOnClickListener(v -> {
            Intent intent = new Intent(this, SharedMediaActivity.class);
            intent.putExtra(SharedMediaActivity.EXTRA_CHAT_ID, DEMO_CHAT_ID);
            startActivity(intent);
        });

        binding.cardOpenStorage.setOnClickListener(v ->
                startActivity(new Intent(this, StorageManagementActivity.class))
        );

        binding.cardOpenSettings.setOnClickListener(v ->
                startActivity(new Intent(this, SettingsActivity.class))
        );
    }
}
