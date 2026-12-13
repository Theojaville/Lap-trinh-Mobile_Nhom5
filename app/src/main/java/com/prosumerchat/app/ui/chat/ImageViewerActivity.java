package com.prosumerchat.app.ui.chat;

import android.os.Bundle;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import com.bumptech.glide.Glide;
import com.prosumerchat.app.R;
import com.prosumerchat.app.data.local.room.AppDatabase;
import com.prosumerchat.app.data.local.room.entity.MediaCacheEntity;
import com.prosumerchat.app.databinding.ActivityImageViewerBinding;
import com.prosumerchat.app.media.cache.MediaCacheManager;
import com.prosumerchat.app.security.SecureModeStore;
import com.prosumerchat.app.security.SecureScreenHelper;

import java.io.File;
import java.util.concurrent.Executors;

/**
 * Xem ảnh toàn màn hình, hỗ trợ tải lại từ Cloudinary nếu Cache Lớp 2 đã bị xóa (Zero File Loss)
 * và nút Ghim ngoại tuyến Lớp 1 (FR-05.04).
 */
public class ImageViewerActivity extends AppCompatActivity {
    public static final String EXTRA_MESSAGE_ID = "extra_message_id";
    public static final String EXTRA_CHAT_ID = "extra_chat_id";
    public static final String EXTRA_MEDIA_ID = "extra_media_id";
    public static final String EXTRA_LOCAL_PATH = "extra_local_path";
    public static final String EXTRA_MEDIA_URL = "extra_media_url";

    private ActivityImageViewerBinding binding;
    private MediaCacheManager cacheManager;
    private String messageId;
    private String chatId;
    private String mediaId;
    private String localPath;
    private String mediaUrl;
    private boolean isPinned = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        binding = ActivityImageViewerBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        cacheManager = new MediaCacheManager(this);
        messageId = getIntent().getStringExtra(EXTRA_MESSAGE_ID);
        chatId = getIntent().getStringExtra(EXTRA_CHAT_ID);
        mediaId = getIntent().getStringExtra(EXTRA_MEDIA_ID);
        localPath = getIntent().getStringExtra(EXTRA_LOCAL_PATH);
        mediaUrl = getIntent().getStringExtra(EXTRA_MEDIA_URL);

        binding.btnCloseViewer.setOnClickListener(v -> finish());

        if (chatId != null && SecureModeStore.getInstance(this).isSecureMode(chatId)) {
            SecureScreenHelper.applySecureMode(this, true);
        }

        loadImageWithZeroLossFallback();
        refreshPinButton();

        binding.btnPinOffline.setOnClickListener(v -> togglePinOffline());
    }

    private void loadImageWithZeroLossFallback() {
        if (localPath != null && new File(localPath).exists()) {
            Glide.with(this).load(new File(localPath)).into(binding.ivFullImage);
            return;
        }
        if (mediaUrl != null && !mediaUrl.isEmpty()) {
            Glide.with(this).load(mediaUrl).into(binding.ivFullImage);
            // Tải lại vào cache nếu trước đó đã dọn LRU về 0 MB
            if (messageId != null && chatId != null) {
                Executors.newSingleThreadExecutor().execute(() -> {
                    try {
                        File restored = cacheManager.getOrDownloadBlocking(
                                messageId, mediaId, chatId, "IMAGE", "restored.webp", null, mediaUrl, false
                        );
                        AppDatabase.getInstance(this).messageDao().updateLocalCachePath(messageId, restored.getAbsolutePath());
                    } catch (Exception ignored) {
                    }
                });
            }
        }
    }

    private void refreshPinButton() {
        if (messageId == null) return;
        Executors.newSingleThreadExecutor().execute(() -> {
            MediaCacheEntity entry = AppDatabase.getInstance(this).mediaCacheDao().getByKeySync(messageId);
            isPinned = entry != null && entry.isPinnedOffline;
            runOnUiThread(() -> binding.btnPinOffline.setText(
                    isPinned ? R.string.action_unpin_offline : R.string.action_pin_offline
            ));
        });
    }

    private void togglePinOffline() {
        if (messageId == null) return;
        Executors.newSingleThreadExecutor().execute(() -> {
            try {
                boolean next = !isPinned;
                boolean ok = cacheManager.setPinnedOffline(messageId, next);
                if (ok) {
                    isPinned = next;
                    runOnUiThread(() -> {
                        binding.btnPinOffline.setText(
                                isPinned ? R.string.action_unpin_offline : R.string.action_pin_offline
                        );
                        Toast.makeText(
                                this,
                                isPinned ? "Đã lưu ngoại tuyến (Lớp 1)" : "Đã chuyển về Cache LRU (Lớp 2)",
                                Toast.LENGTH_SHORT
                        ).show();
                    });
                }
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(this, "Lỗi: " + e.getMessage(), Toast.LENGTH_SHORT).show());
            }
        });
    }
}
