package com.prosumerchat.app.ui.chat;

import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.GridLayoutManager;

import com.prosumerchat.app.R;
import com.prosumerchat.app.data.remote.CloudinaryConfig;
import com.prosumerchat.app.data.repository.MediaRepository;
import com.prosumerchat.app.data.repository.MediaRepositoryImpl;
import com.prosumerchat.app.databinding.ActivityMultiImagePreviewBinding;
import com.prosumerchat.app.ui.hub.DevDHubActivity;

import java.util.ArrayList;

/**
 * Màn hình xem trước tối đa 10 ảnh trước khi gửi (FR-05.01):
 * - Xem lưới ảnh, xóa bớt ảnh không muốn gửi.
 * - Công tắc gạt HD (Ảnh gốc) vs Tiêu chuẩn (WebP cạnh dài <= 1600px, chất lượng 80%).
 */
public class MultiImagePreviewActivity extends AppCompatActivity {
    public static final String EXTRA_CHAT_ID = "extra_chat_id";
    public static final String EXTRA_IMAGE_URIS = "extra_image_uris";

    private ActivityMultiImagePreviewBinding binding;
    private ArrayList<Uri> selectedUris = new ArrayList<>();
    private PreviewImageAdapter adapter;
    private String chatId;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        binding = ActivityMultiImagePreviewBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        chatId = getIntent().getStringExtra(EXTRA_CHAT_ID);
        if (chatId == null) {
            chatId = DevDHubActivity.DEMO_CHAT_ID;
        }

        ArrayList<Uri> incoming;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            incoming = getIntent().getParcelableArrayListExtra(EXTRA_IMAGE_URIS, Uri.class);
        } else {
            //noinspection deprecation
            incoming = getIntent().getParcelableArrayListExtra(EXTRA_IMAGE_URIS);
        }
        if (incoming != null) {
            int limit = Math.min(incoming.size(), CloudinaryConfig.MAX_IMAGES_PER_SELECTION);
            selectedUris = new ArrayList<>(incoming.subList(0, limit));
        }

        binding.toolbar.setNavigationOnClickListener(v -> finish());
        binding.rvPreviewImages.setLayoutManager(new GridLayoutManager(this, 3));
        adapter = new PreviewImageAdapter(selectedUris, position -> {
            selectedUris.remove(position);
            adapter.notifyItemRemoved(position);
            updateCounts();
            if (selectedUris.isEmpty()) {
                finish();
            }
        });
        binding.rvPreviewImages.setAdapter(adapter);

        updateCounts();

        binding.btnSendBatchImages.setOnClickListener(v -> {
            if (selectedUris.isEmpty()) {
                return;
            }
            binding.btnSendBatchImages.setEnabled(false);
            boolean isHd = binding.switchHdMode.isChecked();

            MediaRepositoryImpl.getInstance(this).sendImages(
                    chatId,
                    DevDHubActivity.DEMO_UID,
                    "Cẩm Thúy",
                    selectedUris,
                    isHd,
                    new MediaRepository.EnqueueCallback() {
                        @Override
                        public void onQueued(int count) {
                            runOnUiThread(() -> {
                                Toast.makeText(
                                        MultiImagePreviewActivity.this,
                                        "Đã nén & đưa " + count + " ảnh vào Outbox",
                                        Toast.LENGTH_SHORT
                                ).show();
                                finish();
                            });
                        }

                        @Override
                        public void onRejected(@NonNull String reason) {
                            runOnUiThread(() -> {
                                binding.btnSendBatchImages.setEnabled(true);
                                Toast.makeText(MultiImagePreviewActivity.this, reason, Toast.LENGTH_LONG).show();
                            });
                        }
                    }
            );
        });
    }

    private void updateCounts() {
        int count = selectedUris.size();
        binding.toolbar.setTitle(getString(R.string.preview_title, count));
        binding.btnSendBatchImages.setText(getString(R.string.preview_send_all, count));
    }
}
