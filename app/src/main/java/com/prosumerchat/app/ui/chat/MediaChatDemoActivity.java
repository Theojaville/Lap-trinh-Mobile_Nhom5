package com.prosumerchat.app.ui.chat;

import android.Manifest;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.PickVisualMediaRequest;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.content.FileProvider;
import androidx.recyclerview.widget.LinearLayoutManager;

import com.prosumerchat.app.R;
import com.prosumerchat.app.data.local.room.AppDatabase;
import com.prosumerchat.app.data.local.room.MessageEntity;
import com.prosumerchat.app.data.remote.CloudinaryConfig;
import com.prosumerchat.app.data.repository.MediaRepository;
import com.prosumerchat.app.data.repository.MediaRepositoryImpl;
import com.prosumerchat.app.databinding.ActivityMediaChatDemoBinding;
import com.prosumerchat.app.media.cache.MediaCacheManager;
import com.prosumerchat.app.media.voice.VoicePlayerManager;
import com.prosumerchat.app.media.voice.VoiceRecorderManager;
import com.prosumerchat.app.media.voice.WaveformCodec;
import com.prosumerchat.app.outbox.OutboxSyncWorker;
import com.prosumerchat.app.outbox.UploadProgressBus;
import com.prosumerchat.app.security.SecureModeStore;
import com.prosumerchat.app.security.SecureScreenHelper;
import com.prosumerchat.app.security.TinkPreferencesManager;
import com.prosumerchat.app.ui.hub.DevDHubActivity;
import com.prosumerchat.app.ui.sharedmedia.SharedMediaActivity;

import java.io.File;
import java.util.ArrayList;
import java.util.concurrent.Executors;

/**
 * Khung chat trình diễn toàn diện các chức năng Dev D:
 * - Chọn tối đa 10 ảnh / Chụp ảnh -> Xem trước -> Nén WebP / HD -> Micro-thumbnail + Glide.
 * - Gửi tài liệu PDF/DOCX/XLSX/PPTX/ZIP (chặn APK/EXE + SHA-256 Deduplication).
 * - Ghi âm Voice Note AAC (.m4a) giữ/khóa/vuốt hủy + phát Media3 tốc độ 1.0x/1.5x/2.0x.
 * - Outbox 2 giai đoạn + Giả lập mất mạng để kiểm thử retry & chống re-upload.
 * - Bật/tắt chế độ bảo vệ FLAG_SECURE + đồng bộ sớm isSecureMode cho Dev A.
 */
public class MediaChatDemoActivity extends AppCompatActivity implements MediaChatAdapter.MessageInteractionListener {
    public static final String EXTRA_CHAT_ID = "extra_chat_id";
    private static final String STATE_DRAFT_TEXT = "state_draft_text";

    private ActivityMediaChatDemoBinding binding;
    private MediaRepository mediaRepository;
    private MediaCacheManager cacheManager;
    private VoiceRecorderManager voiceRecorder;
    private VoicePlayerManager voicePlayer;
    private final VoicePlayerManager.PlaybackListener voicePlaybackListener =
            (activeId, isPlaying, posMs, durMs, speed) ->
                    this.adapter.updateVoicePlaybackState(activeId, isPlaying, posMs, durMs, speed);
    private MediaChatAdapter adapter;

    private String chatId;
    private Uri pendingCameraUri;
    private boolean isWorkTabChat = false;

    private final ActivityResultLauncher<PickVisualMediaRequest> pickMultiImagesLauncher =
            registerForActivityResult(
                    new ActivityResultContracts.PickMultipleVisualMedia(CloudinaryConfig.MAX_IMAGES_PER_SELECTION),
                    uris -> {
                        if (uris != null && !uris.isEmpty()) {
                            openMultiImagePreview(new ArrayList<>(uris));
                        }
                    }
            );

    private final ActivityResultLauncher<Uri> takePhotoLauncher =
            registerForActivityResult(new ActivityResultContracts.TakePicture(), success -> {
                if (success && pendingCameraUri != null) {
                    ArrayList<Uri> list = new ArrayList<>();
                    list.add(pendingCameraUri);
                    openMultiImagePreview(list);
                }
            });

    private final ActivityResultLauncher<String[]> pickDocumentLauncher =
            registerForActivityResult(new ActivityResultContracts.OpenDocument(), uri -> {
                if (uri != null) {
                    mediaRepository.sendDocument(
                            chatId,
                            DevDHubActivity.DEMO_UID,
                            "Cẩm Thúy",
                            uri,
                            new MediaRepository.EnqueueCallback() {
                                @Override
                                public void onQueued(int count) {
                                    runOnUiThread(() -> Toast.makeText(
                                            MediaChatDemoActivity.this,
                                            "Đã đưa tệp vào Outbox",
                                            Toast.LENGTH_SHORT
                                    ).show());
                                }

                                @Override
                                public void onRejected(@NonNull String reason) {
                                    runOnUiThread(() -> new AlertDialog.Builder(MediaChatDemoActivity.this)
                                            .setTitle("Tệp bị từ chối")
                                            .setMessage(reason)
                                            .setPositiveButton("Đóng", null)
                                            .show());
                                }
                            }
                    );
                }
            });

    private final ActivityResultLauncher<String> requestAudioPermLauncher =
            registerForActivityResult(new ActivityResultContracts.RequestPermission(), granted -> {
                if (!granted) {
                    Toast.makeText(this, "Cần quyền Micro để ghi âm Voice Note", Toast.LENGTH_SHORT).show();
                }
            });

    private final ActivityResultLauncher<String> requestCameraPermLauncher =
            registerForActivityResult(new ActivityResultContracts.RequestPermission(), granted -> {
                if (granted) {
                    launchCameraCapture();
                } else {
                    Toast.makeText(this, "Cần quyền Camera để chụp ảnh", Toast.LENGTH_SHORT).show();
                }
            });

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        binding = ActivityMediaChatDemoBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        chatId = getIntent().getStringExtra(EXTRA_CHAT_ID);
        if (chatId == null || chatId.isEmpty()) {
            chatId = DevDHubActivity.DEMO_CHAT_ID;
        }

        if (savedInstanceState != null) {
            String draft = savedInstanceState.getString(STATE_DRAFT_TEXT);
            if (draft != null) {
                binding.etMessageInput.setText(draft);
            }
        }

        mediaRepository = MediaRepositoryImpl.getInstance(this);
        cacheManager = new MediaCacheManager(this);
        voiceRecorder = new VoiceRecorderManager(this);
        voicePlayer = VoicePlayerManager.getInstance(this);

        binding.toolbar.setNavigationOnClickListener(v -> finish());

        adapter = new MediaChatAdapter(this, this);
        LinearLayoutManager lm = new LinearLayoutManager(this);
        lm.setStackFromEnd(true);
        binding.rvMessages.setLayoutManager(lm);
        binding.rvMessages.setAdapter(adapter);

        setupControls();
        observeData();
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        if (binding != null && binding.etMessageInput.getText() != null) {
            outState.putString(STATE_DRAFT_TEXT, binding.etMessageInput.getText().toString());
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        boolean isSecure = SecureModeStore.getInstance(this).isSecureMode(chatId);
        SecureScreenHelper.applySecureMode(this, isSecure);
        binding.tvSecureBanner.setVisibility(isSecure ? View.VISIBLE : View.GONE);

        voicePlayer.addListener(voicePlaybackListener);
    }

    @Override
    protected void onPause() {
        super.onPause();
        // Gỡ FLAG_SECURE khi rời màn hình hội thoại (SRS FR-07.03)
        SecureScreenHelper.applySecureMode(this, false);
        voicePlayer.removeListener(voicePlaybackListener);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (voiceRecorder != null && voiceRecorder.isRecording()) {
            voiceRecorder.cancelRecording();
        }
    }

    private void setupControls() {
        SecureModeStore secureStore = SecureModeStore.getInstance(this);
        boolean initialSecure = secureStore.isSecureMode(chatId);
        binding.switchSecureMode.setChecked(initialSecure);
        binding.switchSecureMode.setOnCheckedChangeListener((btn, isChecked) -> {
            secureStore.setSecureMode(chatId, isChecked);
            SecureScreenHelper.applySecureMode(this, isChecked);
            binding.tvSecureBanner.setVisibility(isChecked ? View.VISIBLE : View.GONE);
        });

        TinkPreferencesManager tinkPrefs = TinkPreferencesManager.getInstance(this);
        boolean simOffline = tinkPrefs.getBooleanPlain(OutboxSyncWorker.PREF_SIMULATE_OFFLINE, false);
        binding.switchSimulateOffline.setChecked(simOffline);
        binding.switchSimulateOffline.setOnCheckedChangeListener((btn, isChecked) -> {
            tinkPrefs.putBooleanPlain(OutboxSyncWorker.PREF_SIMULATE_OFFLINE, isChecked);
            if (!isChecked) {
                OutboxSyncWorker.enqueue(this);
            }
        });

        binding.switchWorkTab.setOnCheckedChangeListener((btn, isChecked) -> {
            isWorkTabChat = isChecked;
            Executors.newSingleThreadExecutor().execute(() ->
                    AppDatabase.getInstance(this).chatDao()
                            .updateWorkTabStatus(chatId, isChecked)
            );
        });

        binding.btnOpenSharedMedia.setOnClickListener(v -> {
            Intent intent = new Intent(this, SharedMediaActivity.class);
            intent.putExtra(SharedMediaActivity.EXTRA_CHAT_ID, chatId);
            startActivity(intent);
        });

        binding.btnSendText.setOnClickListener(v -> {
            String text = binding.etMessageInput.getText() != null
                    ? binding.etMessageInput.getText().toString().trim()
                    : "";
            if (!text.isEmpty()) {
                mediaRepository.sendTextMessage(chatId, DevDHubActivity.DEMO_UID, "Cẩm Thúy", text);
                binding.etMessageInput.setText("");
            }
        });

        binding.btnPickImages.setOnClickListener(v ->
                pickMultiImagesLauncher.launch(new PickVisualMediaRequest.Builder()
                        .setMediaType(ActivityResultContracts.PickVisualMedia.ImageOnly.INSTANCE)
                        .build())
        );

        binding.btnTakePhoto.setOnClickListener(v -> {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA)
                    == PackageManager.PERMISSION_GRANTED) {
                launchCameraCapture();
            } else {
                requestCameraPermLauncher.launch(Manifest.permission.CAMERA);
            }
        });

        binding.btnPickDocument.setOnClickListener(v ->
                pickDocumentLauncher.launch(new String[]{"*/*"})
        );

        binding.btnRecordVoice.setGestureListener(new VoiceRecordControlView.GestureListener() {
            @Override
            public void onStartRecordRequested() {
                if (ContextCompat.checkSelfPermission(MediaChatDemoActivity.this, Manifest.permission.RECORD_AUDIO)
                        != PackageManager.PERMISSION_GRANTED) {
                    requestAudioPermLauncher.launch(Manifest.permission.RECORD_AUDIO);
                    return;
                }
                binding.layoutVoiceRecordingBar.setVisibility(View.VISIBLE);
                binding.btnCancelLockedVoice.setVisibility(View.GONE);
                binding.btnSendLockedVoice.setVisibility(View.GONE);
                binding.tvRecordingHint.setText(R.string.voice_slide_cancel);
                voiceRecorder.startRecording(new VoiceRecorderManager.Listener() {
                    @Override
                    public void onAmplitude(int normalizedPercent, long elapsedMs) {
                        binding.tvRecordingDuration.setText(WaveformCodec.formatDuration(elapsedMs));
                    }

                    @Override
                    public void onError(@NonNull String errorMessage) {
                        binding.layoutVoiceRecordingBar.setVisibility(View.GONE);
                        Toast.makeText(MediaChatDemoActivity.this, errorMessage, Toast.LENGTH_SHORT).show();
                    }
                });
            }

            @Override
            public void onLockRecordRequested() {
                binding.tvRecordingHint.setText(R.string.voice_recording_locked);
                binding.btnCancelLockedVoice.setVisibility(View.VISIBLE);
                binding.btnSendLockedVoice.setVisibility(View.VISIBLE);
            }

            @Override
            public void onCancelRecordRequested() {
                voiceRecorder.cancelRecording();
                binding.layoutVoiceRecordingBar.setVisibility(View.GONE);
                Toast.makeText(MediaChatDemoActivity.this, "Đã hủy ghi âm", Toast.LENGTH_SHORT).show();
            }

            @Override
            public void onStopAndSendRequested() {
                finishAndSendVoiceRecording();
            }
        });

        binding.btnCancelLockedVoice.setOnClickListener(v -> {
            voiceRecorder.cancelRecording();
            binding.layoutVoiceRecordingBar.setVisibility(View.GONE);
        });

        binding.btnSendLockedVoice.setOnClickListener(v -> finishAndSendVoiceRecording());
    }

    private void finishAndSendVoiceRecording() {
        binding.layoutVoiceRecordingBar.setVisibility(View.GONE);
        VoiceRecorderManager.RecordingResult res = voiceRecorder.stopAndSave();
        if (res == null) {
            Toast.makeText(this, "Tin nhắn thoại quá ngắn (< 1 giây)", Toast.LENGTH_SHORT).show();
            return;
        }
        mediaRepository.sendVoiceNote(
                chatId,
                DevDHubActivity.DEMO_UID,
                "Cẩm Thúy",
                res,
                new MediaRepository.EnqueueCallback() {
                    @Override
                    public void onQueued(int count) {
                    }

                    @Override
                    public void onRejected(@NonNull String reason) {
                        runOnUiThread(() -> Toast.makeText(MediaChatDemoActivity.this, reason, Toast.LENGTH_SHORT).show());
                    }
                }
        );
    }

    private void observeData() {
        mediaRepository.observeMessages(chatId).observe(this, messages -> {
            adapter.submitList(messages, () -> {
                if (messages != null && !messages.isEmpty()) {
                    binding.rvMessages.scrollToPosition(messages.size() - 1);
                }
            });
        });

        UploadProgressBus.getInstance().observeAllProgress().observe(this, progressMap -> {
            if (progressMap != null) {
                adapter.updateUploadProgress(progressMap);
            }
        });

        AppDatabase.getInstance(this).chatDao().getChatById(chatId).observe(this, chat -> {
            if (chat != null) {
                isWorkTabChat = chat.isWorkTab();
                if (binding.switchWorkTab.isChecked() != chat.isWorkTab()) {
                    binding.switchWorkTab.setChecked(chat.isWorkTab());
                }
            }
        });
    }

    private void openMultiImagePreview(@NonNull ArrayList<Uri> uris) {
        Intent intent = new Intent(this, MultiImagePreviewActivity.class);
        intent.putExtra(MultiImagePreviewActivity.EXTRA_CHAT_ID, chatId);
        intent.putParcelableArrayListExtra(MultiImagePreviewActivity.EXTRA_IMAGE_URIS, uris);
        startActivity(intent);
    }

    private void launchCameraCapture() {
        File dir = new File(getCacheDir(), "camera");
        if (!dir.exists()) {
            //noinspection ResultOfMethodCallIgnored
            dir.mkdirs();
        }
        File photoFile = new File(dir, "cam_" + System.currentTimeMillis() + ".jpg");
        pendingCameraUri = FileProvider.getUriForFile(
                this,
                getPackageName() + ".fileprovider",
                photoFile
        );
        takePhotoLauncher.launch(pendingCameraUri);
    }

    @Override
    public void onImageClicked(@NonNull MessageEntity message) {
        Intent intent = new Intent(this, ImageViewerActivity.class);
        intent.putExtra(ImageViewerActivity.EXTRA_MESSAGE_ID, message.getMessageId());
        intent.putExtra(ImageViewerActivity.EXTRA_CHAT_ID, message.getChatId());
        intent.putExtra(ImageViewerActivity.EXTRA_MEDIA_ID, message.getMediaId());
        intent.putExtra(ImageViewerActivity.EXTRA_LOCAL_PATH, message.getLocalCachePath());
        intent.putExtra(ImageViewerActivity.EXTRA_MEDIA_URL, message.getMediaUrl());
        startActivity(intent);
    }

    @Override
    public void onFileClicked(@NonNull MessageEntity message) {
        Toast.makeText(this, "Đang mở tệp từ Cache / Cloudinary...", Toast.LENGTH_SHORT).show();
        Executors.newSingleThreadExecutor().execute(() -> {
            try {
                File file = cacheManager.getOrDownloadBlocking(
                        message.getMessageId(),
                        message.getMediaId(),
                        message.getChatId(),
                        "FILE",
                        message.getFileName() != null ? message.getFileName() : "document.pdf",
                        message.getLocalCachePath(),
                        message.getMediaUrl(),
                        isWorkTabChat
                );
                AppDatabase.getInstance(this).messageDao().updateLocalCachePath(message.getMessageId(), file.getAbsolutePath());
                runOnUiThread(() -> openLocalFileWithSystemViewer(file, message.getMimeType()));
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(this, "Không thể mở tệp: " + e.getMessage(), Toast.LENGTH_SHORT).show());
            }
        });
    }

    private void openLocalFileWithSystemViewer(@NonNull File file, String mimeType) {
        try {
            Uri uri = FileProvider.getUriForFile(this, getPackageName() + ".fileprovider", file);
            Intent intent = new Intent(Intent.ACTION_VIEW);
            intent.setDataAndType(uri, mimeType != null ? mimeType : "*/*");
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(Intent.createChooser(intent, getString(R.string.action_open_file)));
        } catch (Exception e) {
            Toast.makeText(this, "Không có ứng dụng mở định dạng tệp này", Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    public void onRetryClicked(@NonNull MessageEntity message) {
        mediaRepository.retryMessage(message.getMessageId());
        Toast.makeText(this, "Đang thử gửi lại qua Outbox...", Toast.LENGTH_SHORT).show();
    }

    @Override
    public void onMessageLongClicked(@NonNull MessageEntity message) {
        if (message.isRecalled()) {
            return;
        }
        String[] options = new String[]{
                getString(R.string.action_pin_offline),
                getString(R.string.action_recall)
        };
        new AlertDialog.Builder(this)
                .setItems(options, (dialog, which) -> {
                    if (which == 0) {
                        Executors.newSingleThreadExecutor().execute(() -> {
                            try {
                                boolean ok = cacheManager.setPinnedOffline(message.getMessageId(), true);
                                runOnUiThread(() -> Toast.makeText(
                                        this,
                                        ok ? "Đã ghim xem ngoại tuyến (Lớp 1)" : "Tin này chưa có cache cục bộ",
                                        Toast.LENGTH_SHORT
                                ).show());
                            } catch (Exception ignored) {
                            }
                        });
                    } else if (which == 1) {
                        mediaRepository.recallMediaMessage(message.getMessageId());
                    }
                })
                .show();
    }
}
