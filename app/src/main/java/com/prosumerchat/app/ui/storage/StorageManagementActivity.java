package com.prosumerchat.app.ui.storage;

import android.os.Bundle;
import android.widget.LinearLayout;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import com.prosumerchat.app.R;
import com.prosumerchat.app.databinding.ActivityStorageManagementBinding;
import com.prosumerchat.app.media.cache.MediaCacheManager;
import com.prosumerchat.app.media.cache.MediaCachePolicy;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Trang Quản lý dung lượng & Bộ nhớ đệm LRU (SRS FR-05.04):
 * - Hiển thị biểu đồ thanh phân bổ dung lượng (Ảnh, Tài liệu, Voice, Ghim Lớp 1).
 * - Cấu hình hạn mức Cache LRU: 500MB (mặc định) / 1GB / 2GB.
 * - Nút "Dọn dẹp bộ nhớ đệm" đưa Cache Lớp 2 về 0 MB (giữ nguyên dữ liệu Cloudinary & Lớp 1).
 */
public class StorageManagementActivity extends AppCompatActivity {
    private ActivityStorageManagementBinding binding;
    private MediaCacheManager cacheManager;
    private final ExecutorService ioExecutor = Executors.newSingleThreadExecutor();
    private boolean bindingQuotaSelection = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        binding = ActivityStorageManagementBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        cacheManager = new MediaCacheManager(this);
        binding.toolbar.setNavigationOnClickListener(v -> finish());

        binding.rgLruQuota.setOnCheckedChangeListener((group, checkedId) -> {
            if (bindingQuotaSelection) {
                return;
            }
            long newLimit = MediaCachePolicy.LIMIT_500_MB;
            if (checkedId == R.id.rb1Gb) {
                newLimit = MediaCachePolicy.LIMIT_1_GB;
            } else if (checkedId == R.id.rb2Gb) {
                newLimit = MediaCachePolicy.LIMIT_2_GB;
            }
            long finalLimit = newLimit;
            ioExecutor.execute(() -> {
                cacheManager.setLruLimitBytes(finalLimit);
                refreshStats();
            });
        });

        binding.btnClearLruCache.setOnClickListener(v ->
                ioExecutor.execute(() -> {
                    cacheManager.clearLruCacheToZero();
                    runOnUiThread(() -> Toast.makeText(
                            this,
                            R.string.storage_cleared_toast,
                            Toast.LENGTH_SHORT
                    ).show());
                    refreshStats();
                })
        );

        refreshStats();
    }

    private void refreshStats() {
        ioExecutor.execute(() -> {
            MediaCacheManager.StorageStats stats = cacheManager.computeStatsSync();
            runOnUiThread(() -> renderStats(stats));
        });
    }

    private void renderStats(MediaCacheManager.StorageStats stats) {
        binding.tvLruTotalValue.setText(MediaCachePolicy.formatBytesReadable(stats.lruTotalBytes));

        String breakdown = "Ảnh (Lớp 2): " + MediaCachePolicy.formatBytesReadable(stats.lruImageBytes)
                + "\nTài liệu (Lớp 2): " + MediaCachePolicy.formatBytesReadable(stats.lruFileBytes)
                + "\nÂm thanh (Lớp 2): " + MediaCachePolicy.formatBytesReadable(stats.lruVoiceBytes)
                + "\nGhim ngoại tuyến (Lớp 1 - Không tự xóa): "
                + MediaCachePolicy.formatBytesReadable(stats.pinnedTotalBytes);
        binding.tvBreakdownDetail.setText(breakdown);

        long totalAll = Math.max(1L, stats.lruTotalBytes + stats.pinnedTotalBytes);
        setBarWeight(binding.barImages, stats.lruImageBytes, totalAll);
        setBarWeight(binding.barFiles, stats.lruFileBytes, totalAll);
        setBarWeight(binding.barVoices, stats.lruVoiceBytes, totalAll);
        setBarWeight(binding.barPinned, stats.pinnedTotalBytes, totalAll);

        bindingQuotaSelection = true;
        if (stats.lruLimitBytes == MediaCachePolicy.LIMIT_1_GB) {
            binding.rb1Gb.setChecked(true);
        } else if (stats.lruLimitBytes == MediaCachePolicy.LIMIT_2_GB) {
            binding.rb2Gb.setChecked(true);
        } else {
            binding.rb500Mb.setChecked(true);
        }
        bindingQuotaSelection = false;
    }

    private static void setBarWeight(android.view.View view, long partBytes, long totalBytes) {
        LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) view.getLayoutParams();
        lp.weight = partBytes <= 0 ? 0f : Math.max(0.05f, (float) partBytes / (float) totalBytes);
        view.setLayoutParams(lp);
    }
}
