package com.prosumerchat.app.ui.chatdetail;

import android.Manifest;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.ImageView;
import android.widget.PopupWindow;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.PickVisualMediaRequest;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.widget.PopupMenu;
import androidx.core.content.ContextCompat;
import androidx.core.content.FileProvider;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;
import androidx.paging.LoadState;
import androidx.recyclerview.widget.ConcatAdapter;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.recyclerview.widget.SimpleItemAnimator;

import com.bumptech.glide.Glide;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.snackbar.Snackbar;
import com.prosumerchat.app.BuildConfig;
import com.prosumerchat.app.R;
import com.prosumerchat.app.call.CallService;
import com.prosumerchat.app.call.CallSignalingRepository;
import com.prosumerchat.app.call.model.CallSession;
import com.prosumerchat.app.call.model.CallType;
import com.prosumerchat.app.call.policy.CallStatePolicy;
import com.prosumerchat.app.data.local.room.FriendEntity;
import com.prosumerchat.app.ui.call.InCallActivity;
import com.prosumerchat.app.ui.sharedmedia.SharedMediaActivity;
import com.prosumerchat.app.data.local.room.AppDatabase;
import com.prosumerchat.app.data.local.room.ChatEntity;
import com.prosumerchat.app.data.local.room.ChatMemberEntity;
import com.prosumerchat.app.data.local.room.MessageEntity;
import com.prosumerchat.app.data.local.room.PinnedMessageEntity;
import com.prosumerchat.app.data.remote.firebase.FriendDataSource;
import com.prosumerchat.app.data.remote.firebase.GroupRbacPolicy;
import com.prosumerchat.app.data.remote.firebase.PresenceModel;
import com.prosumerchat.app.data.repository.MediaRepository;
import com.prosumerchat.app.media.voice.VoicePlayerManager;
import com.prosumerchat.app.media.voice.VoiceRecorderManager;
import com.prosumerchat.app.media.voice.WaveformCodec;
import com.prosumerchat.app.databinding.FragmentChatDetailBinding;
import com.prosumerchat.app.media.cache.MediaCacheManager;
import com.prosumerchat.app.ui.chat.ImageViewerActivity;
import com.prosumerchat.app.ui.common.OtterRimDrawable;
import com.prosumerchat.app.ui.friends.PublicProfileActivity;
import com.prosumerchat.app.ui.group.GroupInfoActivity;
import com.prosumerchat.app.ui.main.MainActivity;
import com.prosumerchat.app.util.AppExecutors;
import com.prosumerchat.app.util.PresenceUiFormatter;
import com.prosumerchat.app.viewmodel.UiMessage;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * ChatDetailFragment — Màn hình chi tiết cuộc trò chuyện (Pane phải trên SlidingPaneLayout).
 *
 * Dev C (Tuần 2-4):
 * - Hiển thị bong bóng tin nhắn phân biệt mình / người khác bằng MessageAdapter (PagingDataAdapter).
 * - Nạp MessageEntity từ Room DB bằng Paging 3 (reverseLayout = true, tin mới nhất ở dưới cùng).
 * - Tối ưu cuộn (Tuần 4): setHasFixedSize(true), setItemViewCacheSize(20), prefetch 10 item,
 *   tắt change animation để tránh nhấp nháy khi chuyển trạng thái PENDING -> SENT -> DELIVERED -> SEEN.
 * - Lắng nghe realtime Firestore SnapshotListener và đồng bộ vào Room DB.
 * - Gửi tin nhắn văn bản theo Outbox Pattern 2 giai đoạn (PENDING -> SENT -> DELIVERED -> SEEN).
 * - Đánh dấu SEEN khi hội thoại đang hiển thị (onResume + khi có tin mới đồng bộ vào).
 * - Hiển thị Typing Indicator phía trên thanh nhập liệu qua hook ChatDetailViewModel.getTypingStatus().
 */
public class ChatDetailFragment extends Fragment {

    private static final String ARG_CHAT_ID = "arg_chat_id";
    private static final String ARG_CHAT_TITLE = "arg_chat_title";
    // Đã tích hợp Agora RTC (Thẻ 9)
    private static final boolean CALL_FEATURE_AVAILABLE = true;
    private boolean canPlaceDirectCall = false;
    @Nullable
    private String pendingCallType;

    private FragmentChatDetailBinding binding;
    private ChatDetailViewModel viewModel;
    private MessageAdapter messageAdapter;
    private boolean quickRepliesAllowed = true;
    private LinearLayoutManager layoutManager;

    @Nullable
    private String chatId;
    @Nullable
    private String chatTitle;
    private boolean isSecureFlagApplied = false;
    private boolean isChatSecureLocked = false;
    private boolean securePromptAttempted = false;
    private boolean charLimitWarningShown = false;
    @Nullable
    private ChatEntity latestChat;

    private final androidx.activity.OnBackPressedCallback recordingBackCallback =
            new androidx.activity.OnBackPressedCallback(false) {
                @Override
                public void handleOnBackPressed() {
                    cancelVoiceRecording();
                }
            };

    private final android.content.BroadcastReceiver timeChangeReceiver = new android.content.BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            refreshTimeSensitiveUi();
        }
    };
    @Nullable
    private PresenceModel latestPeerPresence;
    private boolean canShowPeerPresence = false;
    @Nullable
    private String latestDirectRelationshipStatus;
    @NonNull
    private String latestUserRole = ChatMemberEntity.ROLE_MEMBER;
    /** Thẻ 7: giao việc trong chat. */
    @Nullable
    private com.prosumerchat.app.ui.task.TaskViewModel taskViewModel;
    @NonNull
    private List<PinnedMessageEntity> latestPins = Collections.emptyList();
    @Nullable
    private String pendingScrollMessageId;
    @Nullable
    private Boolean lastCanSendState;
    @Nullable
    private Uri pendingCameraUri;
    @Nullable
    private MediaCacheManager cacheManager;
    @Nullable
    private PopupWindow attachPopupWindow;
    @Nullable
    private PopupWindow headerPopupWindow;
    @Nullable
    private PopupWindow messageActionsPopupWindow;
    @Nullable
    private VoiceRecorderManager voiceRecorder;
    /** Đăng ký nghe trình phát của riêng màn này (màn trống không đăng ký). */
    @Nullable
    private VoicePlayerManager.PlaybackListener voicePlaybackListener;
    @NonNull
    private List<MessageEntity> searchMatches = Collections.emptyList();
    private int currentSearchIndex = -1;

    private final ActivityResultLauncher<Uri> takePhotoLauncher =
            registerForActivityResult(new ActivityResultContracts.TakePicture(), success -> {
                if (Boolean.TRUE.equals(success) && pendingCameraUri != null && viewModel != null) {
                    viewModel.sendImages(Collections.singletonList(pendingCameraUri), createMediaEnqueueCallback());
                }
            });

    private final ActivityResultLauncher<PickVisualMediaRequest> pickVisualMediaLauncher =
            registerForActivityResult(new ActivityResultContracts.PickMultipleVisualMedia(10), uris -> {
                if (uris == null || uris.isEmpty() || viewModel == null || !isAdded()) {
                    return;
                }
                List<Uri> imageUris = new ArrayList<>();
                for (Uri uri : uris) {
                    String mime = requireContext().getContentResolver().getType(uri);
                    if (mime != null && mime.startsWith("video/")) {
                        viewModel.sendVideo(uri, createMediaEnqueueCallback());
                    } else {
                        imageUris.add(uri);
                    }
                }
                if (!imageUris.isEmpty()) {
                    viewModel.sendImages(imageUris, createMediaEnqueueCallback());
                }
            });

    private final ActivityResultLauncher<String[]> openDocumentLauncher =
            registerForActivityResult(new ActivityResultContracts.OpenDocument(), uri -> {
                if (uri != null && viewModel != null) {
                    viewModel.sendDocument(uri, createMediaEnqueueCallback());
                }
            });

    private final ActivityResultLauncher<String> requestCameraPermissionLauncher =
            registerForActivityResult(new ActivityResultContracts.RequestPermission(), granted -> {
                if (Boolean.TRUE.equals(granted)) {
                    launchCameraCapture();
                } else if (binding != null) {
                    Snackbar.make(binding.getRoot(), R.string.chat_attach_permission_camera_denied, Snackbar.LENGTH_SHORT).show();
                }
            });

    private final ActivityResultLauncher<String> requestAudioPermissionLauncher =
            registerForActivityResult(new ActivityResultContracts.RequestPermission(), granted -> {
                if (Boolean.TRUE.equals(granted)) {
                    startVoiceRecording();
                } else if (binding != null) {
                    Snackbar.make(binding.getRoot(), R.string.chat_voice_permission_denied, Snackbar.LENGTH_SHORT).show();
                }
            });

    private final ActivityResultLauncher<String[]> requestMediaPermissionsLauncher =
            registerForActivityResult(new ActivityResultContracts.RequestMultiplePermissions(), result -> {
                boolean anyGranted = false;
                for (Boolean granted : result.values()) {
                    if (Boolean.TRUE.equals(granted)) {
                        anyGranted = true;
                        break;
                    }
                }
                if (anyGranted) {
                    launchVisualMediaPicker();
                } else if (binding != null) {
                    Snackbar.make(binding.getRoot(), R.string.chat_attach_permission_media_denied, Snackbar.LENGTH_SHORT).show();
                }
            });

    private final ActivityResultLauncher<String[]> requestCallPermissionsLauncher =
            registerForActivityResult(new ActivityResultContracts.RequestMultiplePermissions(), result -> {
                if (!isAdded() || pendingCallType == null) {
                    return;
                }
                String requested = pendingCallType;
                pendingCallType = null;
                boolean audioGranted = ContextCompat.checkSelfPermission(
                        requireContext(), Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;
                if (!audioGranted) {
                    if (binding != null) {
                        Snackbar.make(binding.getRoot(), R.string.call_permission_audio_denied, Snackbar.LENGTH_SHORT).show();
                    }
                    return;
                }
                if (CallType.VIDEO.equals(requested) && ContextCompat.checkSelfPermission(
                        requireContext(), Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
                    if (binding != null) {
                        Snackbar.make(binding.getRoot(), R.string.call_permission_camera_fallback_voice, Snackbar.LENGTH_SHORT).show();
                    }
                    requested = CallType.VOICE;
                }
                launchOutgoingCall(requested);
            });

    private final RecyclerView.AdapterDataObserver scrollToBottomObserver =
            new RecyclerView.AdapterDataObserver() {
                @Override
                public void onItemRangeInserted(int positionStart, int itemCount) {
                    if (binding == null || layoutManager == null) {
                        return;
                    }
                    if (pendingScrollMessageId != null && messageAdapter != null) {
                        int foundPos = messageAdapter.findPositionByMessageId(pendingScrollMessageId);
                        if (foundPos >= 0) {
                            pendingScrollMessageId = null;
                            binding.rvMessages.smoothScrollToPosition(foundPos);
                            return;
                        }
                    }
                    if (positionStart == 0 && layoutManager.findFirstVisibleItemPosition() <= 2) {
                        binding.rvMessages.scrollToPosition(0);
                    }
                    if (isResumed() && viewModel != null && !isChatSecureLocked) {
                        viewModel.markChatMessagesAsSeen();
                    }
                }
            };

    public static ChatDetailFragment newInstance(@Nullable String chatId, @Nullable String chatTitle) {
        ChatDetailFragment fragment = new ChatDetailFragment();
        Bundle args = new Bundle();
        if (chatId != null) {
            args.putString(ARG_CHAT_ID, chatId);
        }
        if (chatTitle != null) {
            args.putString(ARG_CHAT_TITLE, chatTitle);
        }
        fragment.setArguments(args);
        return fragment;
    }

    @Override
    public void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (getArguments() != null) {
            chatId = getArguments().getString(ARG_CHAT_ID);
            chatTitle = getArguments().getString(ARG_CHAT_TITLE);
        }
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater,
                             @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        binding = FragmentChatDetailBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        if (TextUtils.isEmpty(chatId)) {
            binding.layoutEmptyChat.setVisibility(View.VISIBLE);
            binding.layoutChatContent.setVisibility(View.GONE);
            return;
        }

        binding.layoutEmptyChat.setVisibility(View.GONE);
        binding.layoutChatContent.setVisibility(View.VISIBLE);
        boolean isLandscape = getResources().getConfiguration().orientation
                == android.content.res.Configuration.ORIENTATION_LANDSCAPE;
        binding.btnChatBack.setVisibility(isLandscape ? View.GONE : View.VISIBLE);
        requireActivity().getOnBackPressedDispatcher().addCallback(getViewLifecycleOwner(), recordingBackCallback);

        viewModel = new ViewModelProvider(this).get(ChatDetailViewModel.class);
        cacheManager = new MediaCacheManager(requireContext());
        lastCanSendState = null;

        setupToolbar();
        setupSearchBar();
        setupRecyclerView();
        setupInputBar();
        observeViewModel();

        binding.btnUnlockSecureChat.setOnClickListener(v -> promptUnlockSecureChat());
        binding.btnBackFromSecureChat.setOnClickListener(v -> {
            if (getActivity() instanceof MainActivity) {
                ((MainActivity) getActivity()).closeChatDetail();
            }
        });
        viewModel.initChat(chatId);
    }

    @Override
    public void onStart() {
        super.onStart();
        android.content.IntentFilter filter = new android.content.IntentFilter();
        filter.addAction(Intent.ACTION_TIMEZONE_CHANGED);
        filter.addAction(Intent.ACTION_TIME_CHANGED);
        requireContext().registerReceiver(timeChangeReceiver, filter);
        if (taskViewModel != null && !TextUtils.isEmpty(chatId)) {
            taskViewModel.startListening(chatId);
        }
    }

    @Override
    public void onStop() {
        super.onStop();
        if (taskViewModel != null) {
            taskViewModel.stopListening();
        }
        try {
            requireContext().unregisterReceiver(timeChangeReceiver);
        } catch (IllegalArgumentException ignored) {
        }
    }

    @Override
    public void onResume() {
        super.onResume();
        com.prosumerchat.app.notification.ActiveChatTracker.onChatVisible(requireContext(), chatId);
        refreshTimeSensitiveUi();
        if (latestChat != null && com.prosumerchat.app.security.AppLockManager.getInstance()
                .shouldPromptForSecureChat(chatId, latestChat.isSecureMode())) {
            securePromptAttempted = false;
        }
        updateSecureChatGate();
        if (viewModel != null && !TextUtils.isEmpty(chatId) && !isChatSecureLocked) {
            viewModel.markChatMessagesAsSeen();
        }
    }

    @Override
    public void onPause() {
        super.onPause();
        com.prosumerchat.app.notification.ActiveChatTracker.onChatHidden(chatId);
        if (viewModel != null) {
            viewModel.onLocalUserStoppedTyping();
        }
    }

    private void setupToolbar() {
        String initialTitle = !TextUtils.isEmpty(chatTitle) ? chatTitle : chatId;
        bindHeaderIdentity(initialTitle, null);

        Context ctx = requireContext();
        binding.btnChatBack.setBackground(
                OtterRimDrawable.createWithRipple(ctx, OtterRimDrawable.Mode.CIRCLE_RIM));
        binding.btnChatCall.setBackground(
                OtterRimDrawable.createWithRipple(ctx, OtterRimDrawable.Mode.CIRCLE_RIM));
        binding.btnChatVideo.setBackground(
                OtterRimDrawable.createWithRipple(ctx, OtterRimDrawable.Mode.CIRCLE_RIM));
        binding.btnChatMore.setBackground(
                OtterRimDrawable.createWithRipple(ctx, OtterRimDrawable.Mode.CIRCLE_RIM));
        binding.btnScrollToBottom.setBackground(
                OtterRimDrawable.createWithRipple(ctx, OtterRimDrawable.Mode.CIRCLE_RIM));

        boolean isTwoPane = getResources().getConfiguration().screenWidthDp >= 600;
        if (isTwoPane) {
            binding.btnChatBack.setVisibility(View.GONE);
        } else {
            binding.btnChatBack.setVisibility(View.VISIBLE);
            binding.btnChatBack.setOnClickListener(v -> {
                if (binding != null && binding.layoutChatSearchBar.getVisibility() == View.VISIBLE) {
                    closeChatSearchBar();
                    return;
                }
                if (getActivity() instanceof MainActivity) {
                    ((MainActivity) getActivity()).closeChatDetail();
                } else if (isAdded()) {
                    requireActivity().getOnBackPressedDispatcher().onBackPressed();
                }
            });
        }

        binding.layoutChatHeaderInfo.setOnClickListener(v -> openChatInfo());
        binding.btnEmptyViewProfile.setOnClickListener(v -> openChatInfo());
        binding.btnChatCall.setOnClickListener(v -> initiateCall(CallType.VOICE));
        binding.btnChatVideo.setOnClickListener(v -> initiateCall(CallType.VIDEO));
        binding.btnChatMore.setOnClickListener(this::showHeaderMenu);
    }

    private void bindHeaderIdentity(@Nullable String title, @Nullable String avatarUrl) {
        if (binding == null) {
            return;
        }
        String safeTitle = !TextUtils.isEmpty(title) ? title.trim() : "";
        binding.tvChatHeaderTitle.setText(safeTitle);
        if (!TextUtils.isEmpty(avatarUrl)) {
            binding.tvChatHeaderInitials.setVisibility(View.GONE);
            binding.ivChatHeaderAvatar.setVisibility(View.VISIBLE);
            Glide.with(binding.ivChatHeaderAvatar)
                    .load(avatarUrl)
                    .circleCrop()
                    .into(binding.ivChatHeaderAvatar);
        } else {
            binding.ivChatHeaderAvatar.setVisibility(View.GONE);
            binding.tvChatHeaderInitials.setVisibility(View.VISIBLE);
            String initials = "?";
            if (!safeTitle.isEmpty()) {
                String[] parts = safeTitle.split("\\s+");
                if (parts.length == 1) {
                    initials = parts[0].substring(0, Math.min(2, parts[0].length())).toUpperCase();
                } else {
                    initials = (parts[0].substring(0, 1) + parts[parts.length - 1].substring(0, 1)).toUpperCase();
                }
            }
            binding.tvChatHeaderInitials.setText(initials);
        }
    }

    private void setupSearchBar() {
        binding.etChatSearch.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
                // Không xử lý
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                runInChatSearch(s != null ? s.toString().trim() : "");
            }

            @Override
            public void afterTextChanged(Editable s) {
                // Không xử lý
            }
        });
        binding.etChatSearch.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                navigateSearchResult(1);
                return true;
            }
            return false;
        });
        binding.btnSearchPrev.setOnClickListener(v -> navigateSearchResult(1));
        binding.btnSearchNext.setOnClickListener(v -> navigateSearchResult(-1));
        binding.btnSearchClose.setOnClickListener(v -> closeChatSearchBar());
    }

    private void openChatSearchBar() {
        if (binding == null) {
            return;
        }
        binding.layoutChatSearchBar.setVisibility(View.VISIBLE);
        binding.tvSearchCount.setText(R.string.chat_search_no_results);
        binding.etChatSearch.requestFocus();
        InputMethodManager imm = (InputMethodManager) requireContext().getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null) {
            imm.showSoftInput(binding.etChatSearch, InputMethodManager.SHOW_IMPLICIT);
        }
    }

    private void closeChatSearchBar() {
        if (binding == null) {
            return;
        }
        binding.etChatSearch.setText("");
        searchMatches = Collections.emptyList();
        currentSearchIndex = -1;
        binding.tvSearchCount.setText("");
        binding.layoutChatSearchBar.setVisibility(View.GONE);
        InputMethodManager imm = (InputMethodManager) requireContext().getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null) {
            imm.hideSoftInputFromWindow(binding.etChatSearch.getWindowToken(), 0);
        }
    }

    private void runInChatSearch(@NonNull String query) {
        if (binding == null || TextUtils.isEmpty(chatId)) {
            return;
        }
        if (query.isEmpty()) {
            searchMatches = Collections.emptyList();
            currentSearchIndex = -1;
            binding.tvSearchCount.setText(R.string.chat_search_no_results);
            return;
        }
        final String targetChatId = chatId;
        AppExecutors.getInstance().diskIO().execute(() -> {
            List<MessageEntity> results = AppDatabase.getInstance(requireContext().getApplicationContext())
                    .messageDao()
                    .searchMessagesInChatSync(targetChatId, com.prosumerchat.app.util.SqlSanitizer.sanitizeLikeQuery(query));
            if (getActivity() == null) {
                return;
            }
            getActivity().runOnUiThread(() -> {
                if (binding == null) {
                    return;
                }
                searchMatches = results != null ? new ArrayList<>(results) : Collections.emptyList();
                if (searchMatches.isEmpty()) {
                    currentSearchIndex = -1;
                    binding.tvSearchCount.setText(R.string.chat_search_no_results);
                } else {
                    currentSearchIndex = 0;
                    binding.tvSearchCount.setText(
                            getString(R.string.chat_search_counter_format, 1, searchMatches.size())
                    );
                    scrollToMessage(searchMatches.get(0).getMessageId());
                }
            });
        });
    }

    private void navigateSearchResult(int delta) {
        if (binding == null || searchMatches.isEmpty()) {
            return;
        }
        int total = searchMatches.size();
        currentSearchIndex = (currentSearchIndex + delta + total) % total;
        binding.tvSearchCount.setText(
                getString(R.string.chat_search_counter_format, currentSearchIndex + 1, total)
        );
        scrollToMessage(searchMatches.get(currentSearchIndex).getMessageId());
    }

    /** Khi có trang tin nhắn mới/cũ chèn vào, tính lại nhãn ngày của các tin lân cận. */
    private final RecyclerView.AdapterDataObserver dateSeparatorObserver = new RecyclerView.AdapterDataObserver() {
        @Override
        public void onItemRangeInserted(int positionStart, int itemCount) {
            invalidateDateSeparators();
        }

        @Override
        public void onItemRangeRemoved(int positionStart, int itemCount) {
            invalidateDateSeparators();
        }
    };

    private void invalidateDateSeparators() {
        if (binding != null) {
            binding.rvMessages.post(() -> {
                if (binding != null) {
                    binding.rvMessages.invalidateItemDecorations();
                }
            });
        }
    }

    private void sendComposedText(@NonNull String text) {
        if (binding == null || viewModel == null || TextUtils.isEmpty(text)) {
            return;
        }
        viewModel.sendTextMessage(text);
        if (messageAdapter != null && messageAdapter.getItemCount() > 0) {
            binding.rvMessages.scrollToPosition(0);
        }
    }

    /** Chip trả lời nhanh chỉ hiện khi ô nhập trống và người dùng có quyền gửi. */
    private void updateQuickRepliesVisibility() {
        if (binding == null) {
            return;
        }
        Editable editable = binding.includeInputBar.etMessageInput.getText();
        boolean inputEmpty = editable == null || editable.toString().trim().isEmpty();
        boolean replying = viewModel != null && viewModel.getReplyingToMessage().getValue() != null;
        binding.includeInputBar.scrollQuickReplies.setVisibility(
                quickRepliesAllowed && inputEmpty && !replying ? View.VISIBLE : View.GONE);
    }

    private void setupRecyclerView() {
        messageAdapter = new MessageAdapter(
                viewModel.getCurrentUserId(),
                message -> viewModel.retryFailedMessage(message.getMessageId())
        );
        messageAdapter.setOnMessageLongClickListener(this::showMessageActionsPopup);
        messageAdapter.setOnMessageMediaClickListener(this::handleMessageMediaClick);
        messageAdapter.setOnReplyQuoteClickListener(this::scrollToMessage);
        // Thẻ 7: bong bóng thẻ việc
        taskViewModel = new ViewModelProvider(this).get(com.prosumerchat.app.ui.task.TaskViewModel.class);
        messageAdapter.setTaskListener(new com.prosumerchat.app.ui.task.TaskBubbleBinder.Listener() {
            @Override
            public void onTaskAction(@NonNull com.prosumerchat.app.data.local.room.TaskEntity task,
                                     @NonNull com.prosumerchat.app.task.TaskStatusPolicy.Action action) {
                if (isAdded() && taskViewModel != null) {
                    com.prosumerchat.app.ui.task.TaskActionHandler.perform(requireContext(), taskViewModel, task, action);
                }
            }

            @Override
            public void onTaskOpen(@NonNull MessageEntity message) {
                openTaskDetail(message);
            }
        });
        taskViewModel.observeTasksForChat(chatId).observe(getViewLifecycleOwner(), messageAdapter::setTasks);
        taskViewModel.getEvents().observe(getViewLifecycleOwner(), event -> {
            if (event != null && binding != null) {
                com.prosumerchat.app.ui.task.TaskActionHandler.showEvent(binding.getRoot(), event.consume());
            }
        });
        messageAdapter.setOnVoiceSeekListener((message, fraction) -> {
            if (isAdded()) {
                VoicePlayerManager.getInstance(requireContext()).seekOrPlayFrom(message.getMessageId(), fraction);
            }
        });
        messageAdapter.registerAdapterDataObserver(scrollToBottomObserver);
        VoicePlayerManager voicePlayer = VoicePlayerManager.getInstance(requireContext());
        messageAdapter.setOnVoiceBoundListener(voicePlayer::prefetch);
        // Mở chat khác thì dừng tin thoại của chat trước
        voicePlayer.stopAndRelease();
        voicePlaybackListener = new VoicePlayerManager.PlaybackListener() {
            @Override
            public void onPlaybackStateChanged(@Nullable String messageId,
                                               boolean isPlaying,
                                               long positionMs,
                                               long durationMs,
                                               float speed) {
                if (messageAdapter != null) {
                    messageAdapter.updateVoicePlaybackState(
                            messageId, isPlaying, voicePlayer.isLoading(), positionMs, durationMs);
                }
            }

            @Override
            public void onPlayerError(@NonNull String errorMessage) {
                if (binding != null && isAdded()) {
                    Snackbar.make(binding.getRoot(), R.string.voice_playback_error, Snackbar.LENGTH_SHORT).show();
                }
            }
        };
        voicePlayer.addListener(voicePlaybackListener);

        layoutManager = new LinearLayoutManager(requireContext(), LinearLayoutManager.VERTICAL, true);
        layoutManager.setItemPrefetchEnabled(true);
        layoutManager.setInitialPrefetchItemCount(10);

        binding.rvMessages.setHasFixedSize(false);
        binding.rvMessages.setItemViewCacheSize(20);
        RecyclerView.ItemAnimator animator = binding.rvMessages.getItemAnimator();
        if (animator instanceof SimpleItemAnimator) {
            ((SimpleItemAnimator) animator).setSupportsChangeAnimations(false);
        }
        binding.rvMessages.setLayoutManager(layoutManager);
        binding.rvMessages.setAdapter(messageAdapter);
        // Nhãn ngày (Hôm nay / Hôm qua / dd/MM) giữa các nhóm tin nhắn
        binding.rvMessages.addItemDecoration(new ChatDateSeparatorDecoration(requireContext(), messageAdapter));
        messageAdapter.registerAdapterDataObserver(dateSeparatorObserver);
        binding.btnScrollToBottom.setOnClickListener(v -> {
            if (binding != null && messageAdapter != null && messageAdapter.getItemCount() > 0) {
                binding.rvMessages.smoothScrollToPosition(0);
            }
        });
        binding.rvMessages.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrolled(@NonNull RecyclerView recyclerView, int dx, int dy) {
                if (binding == null || layoutManager == null) {
                    return;
                }
                int firstVisible = layoutManager.findFirstVisibleItemPosition();
                binding.btnScrollToBottom.setVisibility(firstVisible > 2 ? View.VISIBLE : View.GONE);
            }
        });
        binding.rvMessages.addOnLayoutChangeListener((v, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> {
            if (bottom < oldBottom && layoutManager != null && layoutManager.findFirstVisibleItemPosition() <= 2) {
                binding.rvMessages.post(() -> {
                    if (binding != null && messageAdapter != null && messageAdapter.getItemCount() > 0) {
                        binding.rvMessages.scrollToPosition(0);
                    }
                });
            }
        });

        messageAdapter.addLoadStateListener(loadStates -> {
            if (binding == null) {
                return null;
            }
            messageAdapter.recomputeOutgoingStatusPositions();
            boolean isListEmpty = loadStates.getRefresh() instanceof LoadState.NotLoading
                    && messageAdapter.getItemCount() == 0;
            binding.tvEmptyMessages.setVisibility(isListEmpty ? View.VISIBLE : View.GONE);

            if (loadStates.getAppend() instanceof LoadState.NotLoading
                    && loadStates.getAppend().getEndOfPaginationReached()
                    && messageAdapter.getItemCount() > 0) {
                viewModel.loadOlderMessages();
            }
            return null;
        });
    }

    private void setupInputBar() {
        Context ctx = requireContext();
        binding.includeInputBar.btnAttach.setBackground(
                OtterRimDrawable.createWithRipple(ctx, OtterRimDrawable.Mode.CIRCLE_RIM));
        binding.includeInputBar.layoutMessageInputRim.setBackground(
                new OtterRimDrawable(ctx, OtterRimDrawable.Mode.PILL_INPUT_RIM));

        binding.includeInputBar.etMessageInput.setFilters(new android.text.InputFilter[]{
                new android.text.InputFilter.LengthFilter(com.prosumerchat.app.domain.InputSanitizer.MAX_MESSAGE_LENGTH)
        });
        binding.includeInputBar.etMessageInput.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                if (binding == null) {
                    return;
                }
                int len = s != null ? s.length() : 0;
                int maxLen = com.prosumerchat.app.domain.InputSanitizer.MAX_MESSAGE_LENGTH;
                if (len >= (int) (maxLen * 0.9)) {
                    binding.includeInputBar.tvCharCounter.setVisibility(View.VISIBLE);
                    binding.includeInputBar.tvCharCounter.setText(len + "/" + maxLen);
                    binding.includeInputBar.tvCharCounter.setTextColor(ContextCompat.getColor(
                            requireContext(),
                            len >= maxLen ? R.color.otter_error_red : R.color.otter_text_secondary
                    ));
                } else {
                    binding.includeInputBar.tvCharCounter.setVisibility(View.GONE);
                }
                if (len >= maxLen && !charLimitWarningShown) {
                    charLimitWarningShown = true;
                    Snackbar.make(binding.getRoot(), R.string.msg_char_limit_reached, Snackbar.LENGTH_SHORT).show();
                } else if (len < maxLen) {
                    charLimitWarningShown = false;
                }

                boolean hasText = s != null && s.toString().trim().length() > 0;
                binding.includeInputBar.btnMic.setVisibility(hasText ? View.GONE : View.VISIBLE);
                updateQuickRepliesVisibility();

                if (viewModel == null) {
                    return;
                }
                if (hasText) {
                    viewModel.onLocalUserTyping();
                } else {
                    viewModel.onLocalUserStoppedTyping();
                }
            }

            @Override
            public void afterTextChanged(Editable s) {
            }
        });

        View.OnClickListener quickReplyClick = v -> {
            if (binding == null || !(v instanceof TextView)) {
                return;
            }
            CharSequence reply = ((TextView) v).getText();
            if (!TextUtils.isEmpty(reply)) {
                binding.includeInputBar.etMessageInput.setText(reply);
                binding.includeInputBar.etMessageInput.setSelection(reply.length());
            }
        };
        binding.includeInputBar.chipQuickReply1.setOnClickListener(quickReplyClick);
        binding.includeInputBar.chipQuickReply2.setOnClickListener(quickReplyClick);
        binding.includeInputBar.chipQuickReply3.setOnClickListener(quickReplyClick);

        binding.includeInputBar.btnAttach.setOnClickListener(this::showAttachMenu);

        // Chạm mic: bắt đầu ghi âm; thanh ghi âm riêng có nút Huỷ và nút Gửi
        binding.includeInputBar.btnMic.setOnClickListener(v -> {
            if (voiceRecorder != null && voiceRecorder.isRecording()) {
                stopAndSendVoiceRecording();
            } else if (ContextCompat.checkSelfPermission(requireContext(), Manifest.permission.RECORD_AUDIO)
                    == PackageManager.PERMISSION_GRANTED) {
                startVoiceRecording();
            } else {
                requestAudioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO);
            }
        });
        binding.includeInputBar.btnCancelRecording.setOnClickListener(v -> cancelVoiceRecording());
        binding.includeInputBar.btnSendVoice.setOnClickListener(v -> stopAndSendVoiceRecording());

        binding.includeInputBar.btnCancelReply.setOnClickListener(v -> {
            if (viewModel != null) {
                viewModel.clearReplyingToMessage();
            }
        });

        binding.includeInputBar.btnSend.setOnClickListener(v -> {
            if (binding == null) {
                return;
            }
            Editable editable = binding.includeInputBar.etMessageInput.getText();
            String text = editable != null ? editable.toString().trim() : "";
            if (!TextUtils.isEmpty(text)) {
                viewModel.sendMessageOrReply(text);
                binding.includeInputBar.etMessageInput.clearComposingText();
                if (editable != null) {
                    editable.clear();
                }
                if (messageAdapter != null && messageAdapter.getItemCount() > 0) {
                    binding.rvMessages.scrollToPosition(0);
                }
            }
        });
    }

    private void showAttachMenu(@NonNull View anchor) {
        if (!isAdded() || binding == null) {
            return;
        }
        dismissActivePopups();

        View popupView = LayoutInflater.from(requireContext()).inflate(R.layout.popup_attach_menu, null);
        int popupWidthPx = getResources().getDimensionPixelSize(R.dimen.chat_attach_popup_width);
        PopupWindow popupWindow = new PopupWindow(
                popupView,
                popupWidthPx,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                true
        );
        popupWindow.setOutsideTouchable(true);
        popupWindow.setElevation(16f);
        popupWindow.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));

        bindAttachOption(
                popupView.findViewById(R.id.optFile),
                R.drawable.ic_file,
                getString(R.string.chat_attach_file),
                () -> {
                    popupWindow.dismiss();
                    openDocumentLauncher.launch(new String[]{"*/*"});
                }
        );
        bindAttachOption(
                popupView.findViewById(R.id.optCamera),
                R.drawable.ic_camera,
                getString(R.string.chat_attach_opt_camera),
                () -> {
                    popupWindow.dismiss();
                    requestCameraOrCapture();
                }
        );
        bindAttachOption(
                popupView.findViewById(R.id.optGallery),
                R.drawable.ic_gallery,
                getString(R.string.chat_attach_opt_gallery),
                () -> {
                    popupWindow.dismiss();
                    requestGalleryPermissionsAndPick();
                }
        );
        View optTask = popupView.findViewById(R.id.optTask);
        if (canAssignTaskHere()) {
            bindAttachOption(optTask, R.drawable.ic_checklist, getString(R.string.task_attach_option), () -> {
                popupWindow.dismiss();
                openCreateTask(null, null);
            });
        } else {
            optTask.setVisibility(View.GONE);
        }

        popupView.measure(
                View.MeasureSpec.makeMeasureSpec(popupWidthPx, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        );
        int popupHeightPx = popupView.getMeasuredHeight();
        int gapPx = getResources().getDimensionPixelSize(R.dimen.popup_menu_vertical_offset);

        int[] anchorLocation = new int[2];
        anchor.getLocationOnScreen(anchorLocation);
        int x = anchorLocation[0];
        int y = Math.max(gapPx, anchorLocation[1] - popupHeightPx - gapPx);

        popupWindow.showAtLocation(anchor, Gravity.NO_GRAVITY, x, y);
        attachPopupWindow = popupWindow;
    }

    private void bindAttachOption(@NonNull View row, int iconRes, @NonNull String label, @NonNull Runnable onClick) {
        ((ImageView) row.findViewById(R.id.ivOptionIcon)).setImageResource(iconRes);
        ((TextView) row.findViewById(R.id.tvOptionLabel)).setText(label);
        row.setOnClickListener(v -> onClick.run());
    }

    private void showHeaderMenu(@NonNull View anchor) {
        if (!isAdded() || binding == null) {
            return;
        }
        dismissActivePopups();

        View popupView = LayoutInflater.from(requireContext()).inflate(R.layout.popup_chat_header_menu, null);
        int popupWidthPx = getResources().getDimensionPixelSize(R.dimen.chat_header_popup_width);
        PopupWindow popupWindow = new PopupWindow(
                popupView,
                popupWidthPx,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                true
        );
        popupWindow.setOutsideTouchable(true);
        popupWindow.setElevation(16f);
        popupWindow.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));

        boolean canCallInPopup = CALL_FEATURE_AVAILABLE && canPlaceDirectCall;
        bindHeaderOption(
                popupView.findViewById(R.id.optVideo),
                R.drawable.ic_videocam_outline,
                getString(R.string.chat_header_video),
                canCallInPopup,
                () -> {
                    popupWindow.dismiss();
                    initiateCall(CallType.VIDEO);
                }
        );
        bindHeaderOption(
                popupView.findViewById(R.id.optCall),
                R.drawable.ic_phone_outline_24,
                getString(R.string.chat_header_call),
                canCallInPopup,
                () -> {
                    popupWindow.dismiss();
                    initiateCall(CallType.VOICE);
                }
        );
        bindHeaderOption(
                popupView.findViewById(R.id.optChatInfo),
                R.drawable.ic_info_outline,
                getString(R.string.chat_header_info),
                true,
                () -> {
                    popupWindow.dismiss();
                    openChatInfo();
                }
        );
        bindHeaderOption(
                popupView.findViewById(R.id.optSearchChat),
                R.drawable.ic_search,
                getString(R.string.chat_header_search),
                true,
                () -> {
                    popupWindow.dismiss();
                    openChatSearchBar();
                }
        );
        bindHeaderOption(
                popupView.findViewById(R.id.optSharedMedia),
                R.drawable.ic_photo_library,
                getString(R.string.shared_media_title),
                !TextUtils.isEmpty(chatId),
                () -> {
                    popupWindow.dismiss();
                    startActivity(new Intent(requireContext(), SharedMediaActivity.class)
                            .putExtra(SharedMediaActivity.EXTRA_CHAT_ID, chatId));
                }
        );

        int yOff = getResources().getDimensionPixelSize(R.dimen.popup_menu_vertical_offset);
        int endMargin = getResources().getDimensionPixelSize(R.dimen.popup_menu_end_margin);
        int xOff = anchor.getWidth() - popupWidthPx - endMargin;
        popupWindow.showAsDropDown(anchor, xOff, yOff);
        headerPopupWindow = popupWindow;
    }

    private void bindHeaderOption(@NonNull View row,
                                  int iconRes,
                                  @NonNull String label,
                                  boolean enabled,
                                  @NonNull Runnable onClick) {
        ((ImageView) row.findViewById(R.id.ivHeaderOptionIcon)).setImageResource(iconRes);
        ((TextView) row.findViewById(R.id.tvHeaderOptionLabel)).setText(label);
        row.setEnabled(enabled);
        row.setClickable(enabled);
        row.setAlpha(enabled ? 1.0f : 0.4f);
        if (enabled) {
            row.setOnClickListener(v -> onClick.run());
        } else {
            row.setOnClickListener(null);
        }
    }

    private void openChatInfo() {
        if (!isAdded() || TextUtils.isEmpty(chatId)) {
            return;
        }
        boolean isGroup = latestChat != null && "GROUP".equals(latestChat.getType());
        if (isGroup) {
            startActivity(GroupInfoActivity.createIntent(requireContext(), chatId));
            return;
        }
        String peerUid = viewModel != null ? viewModel.getDirectPeerUid() : null;
        if (!TextUtils.isEmpty(peerUid)) {
            String title = latestChat != null ? latestChat.getTitle() : chatTitle;
            String avatar = latestChat != null ? latestChat.getAvatarUrl() : null;
            startActivity(PublicProfileActivity.createIntent(
                    requireContext(),
                    peerUid,
                    title,
                    avatar,
                    null,
                    chatId
            ));
        }
    }

    private void dismissActivePopups() {
        if (attachPopupWindow != null && attachPopupWindow.isShowing()) {
            attachPopupWindow.dismiss();
        }
        attachPopupWindow = null;
        if (headerPopupWindow != null && headerPopupWindow.isShowing()) {
            headerPopupWindow.dismiss();
        }
        headerPopupWindow = null;
        if (messageActionsPopupWindow != null && messageActionsPopupWindow.isShowing()) {
            messageActionsPopupWindow.dismiss();
        }
        messageActionsPopupWindow = null;
    }

    private void requestCameraOrCapture() {
        if (!isAdded()) {
            return;
        }
        if (ContextCompat.checkSelfPermission(requireContext(), Manifest.permission.CAMERA)
                == PackageManager.PERMISSION_GRANTED) {
            launchCameraCapture();
        } else {
            requestCameraPermissionLauncher.launch(Manifest.permission.CAMERA);
        }
    }

    private void launchCameraCapture() {
        if (!isAdded()) {
            return;
        }
        File dir = new File(requireContext().getCacheDir(), "camera");
        if (!dir.exists()) {
            //noinspection ResultOfMethodCallIgnored
            dir.mkdirs();
        }
        File photoFile = new File(dir, "cam_" + System.currentTimeMillis() + ".jpg");
        pendingCameraUri = FileProvider.getUriForFile(
                requireContext(),
                requireContext().getPackageName() + ".fileprovider",
                photoFile
        );
        takePhotoLauncher.launch(pendingCameraUri);
    }

    private void requestGalleryPermissionsAndPick() {
        if (!isAdded()) {
            return;
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            boolean hasImg = ContextCompat.checkSelfPermission(
                    requireContext(), Manifest.permission.READ_MEDIA_IMAGES) == PackageManager.PERMISSION_GRANTED;
            boolean hasVid = ContextCompat.checkSelfPermission(
                    requireContext(), Manifest.permission.READ_MEDIA_VIDEO) == PackageManager.PERMISSION_GRANTED;
            if (hasImg || hasVid) {
                launchVisualMediaPicker();
            } else {
                requestMediaPermissionsLauncher.launch(new String[]{
                        Manifest.permission.READ_MEDIA_IMAGES,
                        Manifest.permission.READ_MEDIA_VIDEO
                });
            }
        } else {
            if (ContextCompat.checkSelfPermission(
                    requireContext(), Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED) {
                launchVisualMediaPicker();
            } else {
                requestMediaPermissionsLauncher.launch(new String[]{Manifest.permission.READ_EXTERNAL_STORAGE});
            }
        }
    }

    private void launchVisualMediaPicker() {
        pickVisualMediaLauncher.launch(new PickVisualMediaRequest.Builder()
                .setMediaType(ActivityResultContracts.PickVisualMedia.ImageAndVideo.INSTANCE)
                .build());
    }

    @NonNull
    private MediaRepository.EnqueueCallback createMediaEnqueueCallback() {
        return new MediaRepository.EnqueueCallback() {
            @Override
            public void onQueued(int count) {
                onQueued(count, 0);
            }

            @Override
            public void onQueued(int count, int skippedCount) {
                if (getActivity() != null) {
                    getActivity().runOnUiThread(() -> {
                        if (binding != null && messageAdapter != null && messageAdapter.getItemCount() > 0) {
                            binding.rvMessages.scrollToPosition(0);
                        }
                        if (binding != null && skippedCount > 0 && isAdded()) {
                            Snackbar.make(
                                    binding.getRoot(),
                                    getString(R.string.media_images_partial_skipped, count, skippedCount),
                                    Snackbar.LENGTH_LONG
                            ).show();
                        }
                    });
                }
            }

            @Override
            public void onRejected(@NonNull String reason) {
                if (getActivity() != null) {
                    getActivity().runOnUiThread(() -> {
                        if (binding != null) {
                            Snackbar.make(binding.getRoot(), reason, Snackbar.LENGTH_LONG).show();
                        }
                    });
                }
            }
        };
    }

    private void handleMessageMediaClick(@NonNull MessageEntity message) {
        if (!isAdded()) {
            return;
        }
        String type = message.getType();
        if ("CALL".equals(type)) {
            com.prosumerchat.app.call.model.CallMessageCodec.DecodedCall decoded =
                    com.prosumerchat.app.call.model.CallMessageCodec.decode(message.getContent());
            initiateCall(decoded.callType);
            return;
        }
        if ("IMAGE".equals(type)) {
            Intent intent = new Intent(requireContext(), ImageViewerActivity.class);
            intent.putExtra(ImageViewerActivity.EXTRA_MESSAGE_ID, message.getMessageId());
            intent.putExtra(ImageViewerActivity.EXTRA_CHAT_ID, message.getChatId());
            intent.putExtra(ImageViewerActivity.EXTRA_MEDIA_ID, message.getMediaId());
            intent.putExtra(ImageViewerActivity.EXTRA_LOCAL_PATH, message.getLocalCachePath());
            intent.putExtra(ImageViewerActivity.EXTRA_MEDIA_URL, message.getMediaUrl());
            startActivity(intent);
            return;
        }
        if ("VOICE".equals(type)) {
            if (!TextUtils.isEmpty(message.getLocalCachePath()) || !TextUtils.isEmpty(message.getMediaUrl())) {
                VoicePlayerManager.getInstance(requireContext()).playOrPause(message.getMessageId());
            }
            return;
        }
        if ("FILE".equals(type) || "VIDEO".equals(type)) {
            if (cacheManager == null) {
                return;
            }
            boolean isWorkTab = latestChat != null && latestChat.isWorkTab();
            AppExecutors.getInstance().networkIO().execute(() -> {
                try {
                    File localFile = cacheManager.getOrDownloadBlocking(
                            message.getMessageId(),
                            message.getMediaId(),
                            message.getChatId(),
                            type,
                            !TextUtils.isEmpty(message.getFileName()) ? message.getFileName() : "attachment",
                            message.getLocalCachePath(),
                            message.getMediaUrl(),
                            isWorkTab
                    );
                    AppDatabase.getInstance(requireContext().getApplicationContext())
                            .messageDao()
                            .updateLocalCachePath(message.getMessageId(), localFile.getAbsolutePath());
                    if (getActivity() != null) {
                        getActivity().runOnUiThread(() -> openLocalAttachment(localFile, message.getMimeType()));
                    }
                } catch (Exception e) {
                    if (getActivity() != null) {
                        getActivity().runOnUiThread(() -> {
                            if (binding != null) {
                                Snackbar.make(binding.getRoot(), e.getMessage() != null ? e.getMessage() : getString(R.string.error_generic), Snackbar.LENGTH_SHORT).show();
                            }
                        });
                    }
                }
            });
        }
    }

    private void openLocalAttachment(@NonNull File file, @Nullable String mimeType) {
        if (!isAdded()) {
            return;
        }
        try {
            Uri uri = FileProvider.getUriForFile(
                    requireContext(),
                    requireContext().getPackageName() + ".fileprovider",
                    file
            );
            Intent intent = new Intent(Intent.ACTION_VIEW);
            intent.setDataAndType(uri, !TextUtils.isEmpty(mimeType) ? mimeType : "*/*");
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(Intent.createChooser(intent, getString(R.string.action_open_file)));
        } catch (Exception e) {
            Toast.makeText(requireContext(), R.string.error_generic, Toast.LENGTH_SHORT).show();
        }
    }

    private void observeViewModel() {
        viewModel.getChatInfo().observe(getViewLifecycleOwner(), chat -> {
            if (binding == null || chat == null) {
                return;
            }
            latestChat = chat;
            String resolvedTitle = com.prosumerchat.app.util.ChatPreviewLocalizer.savedChatTitle(
                    chat.getType(), chat.getTitle(), getString(R.string.label_saved_messages));
            if (TextUtils.isEmpty(resolvedTitle)) {
                resolvedTitle = chatTitle;
            }
            bindHeaderIdentity(resolvedTitle, chat.getAvatarUrl());
            boolean isGroup = "GROUP".equals(chat.getType());
            messageAdapter.setGroupChat(isGroup);
            // Nút Gọi chỉ dành cho chat 1-1 đã kết bạn (ẩn ở nhóm, SAVED, hoặc khi bị chặn)
            boolean isDirect = "DIRECT".equals(chat.getType());
            if (!isDirect) {
                canPlaceDirectCall = false;
                binding.btnChatCall.setVisibility(View.GONE);
                binding.btnChatVideo.setVisibility(View.GONE);
            } else {
                refreshDirectCallEligibility(chat);
            }

            applySecureWindowFlag(chat.isSecureMode());
            updateSecureChatGate();
            updateToolbarSubtitle();
            updateAnnouncementInputState();
        });

        viewModel.getPeerPresence().observe(getViewLifecycleOwner(), presence -> {
            latestPeerPresence = presence;
            updateToolbarSubtitle();
        });

        viewModel.getCanShowPeerPresence().observe(getViewLifecycleOwner(), allowed -> {
            canShowPeerPresence = Boolean.TRUE.equals(allowed);
            updateToolbarSubtitle();
        });

        viewModel.getDirectPeerRelationshipStatus().observe(getViewLifecycleOwner(), status -> {
            latestDirectRelationshipStatus = status;
            if (latestChat != null && "DIRECT".equals(latestChat.getType())) {
                refreshDirectCallEligibility(latestChat);
            }
            updateAnnouncementInputState();
        });

        viewModel.getCurrentUserRole().observe(getViewLifecycleOwner(), role -> {
            latestUserRole = GroupRbacPolicy.normalizeRole(role);
            updateAnnouncementInputState();
        });

        viewModel.getPinnedMessages().observe(getViewLifecycleOwner(), pins -> {
            latestPins = pins != null ? pins : Collections.emptyList();
            renderPinnedBanner();
        });

        // FR-04.02: Bấm Sticky Banner cuộn trực tiếp tới tin gốc; nút mở rộng xem danh sách tối đa 5 tin ghim
        binding.layoutPinnedBanner.setOnClickListener(v -> {
            if (latestPins.size() == 1) {
                scrollToMessage(latestPins.get(0).getMessageId());
            } else if (latestPins.size() > 1) {
                showPinnedMessagesDialog();
            }
        });
        binding.btnPinnedMore.setOnClickListener(v -> showPinnedMessagesDialog());

        viewModel.getPagedMessages().observe(getViewLifecycleOwner(), pagingData -> {
            if (messageAdapter != null && pagingData != null) {
                messageAdapter.submitData(getViewLifecycleOwner().getLifecycle(), pagingData);
            }
        });

        viewModel.getTypingStatus().observe(getViewLifecycleOwner(), isTyping -> {
            if (binding != null) {
                binding.tvTypingIndicator.setVisibility(
                        Boolean.TRUE.equals(isTyping) ? View.VISIBLE : View.GONE
                );
            }
        });

        viewModel.getReplyingToMessage().observe(getViewLifecycleOwner(), replyMsg -> {
            if (binding == null) {
                return;
            }
            if (replyMsg == null) {
                binding.includeInputBar.layoutReplyBanner.setVisibility(View.GONE);
            } else {
                String sender = !TextUtils.isEmpty(replyMsg.getSenderName())
                        ? replyMsg.getSenderName()
                        : getString(R.string.app_name);
                boolean isVi = com.prosumerchat.app.util.AppLocale.isVietnamese(requireContext());
                String preview = MessageActionPolicy.buildReplyPreview(
                        replyMsg.getType(),
                        replyMsg.getContent(),
                        replyMsg.getFileName(),
                        isVi
                );
                binding.includeInputBar.tvReplyBannerTitle.setText(
                        getString(R.string.msg_replying_to_format, sender));
                binding.includeInputBar.tvReplyBannerPreview.setText(preview);
                binding.includeInputBar.layoutReplyBanner.setVisibility(View.VISIBLE);
            }
            updateQuickRepliesVisibility();
        });
    }

    private void updateToolbarSubtitle() {
        if (binding == null) {
            return;
        }
        boolean isGroup = latestChat != null && "GROUP".equals(latestChat.getType());
        boolean peerOnline = !isGroup && canShowPeerPresence
                && latestPeerPresence != null && latestPeerPresence.isOnline();

        if (!isGroup && latestChat != null && latestChat.isSecureMode()) {
            binding.layoutChatHeaderSubtitle.setVisibility(View.VISIBLE);
            boolean isOnline = canShowPeerPresence && latestPeerPresence != null && latestPeerPresence.isOnline();
            binding.dotChatHeaderStatus.setVisibility(isOnline ? View.VISIBLE : View.GONE);
            binding.viewChatHeaderOnlineDot.setVisibility(isOnline ? View.VISIBLE : View.GONE);
            if (isOnline) {
                binding.tvChatHeaderSubtitle.setText(R.string.chat_detail_secure_online_badge);
            } else if (canShowPeerPresence && latestPeerPresence != null && isAdded()) {
                String pText = PresenceUiFormatter.formatPresenceText(requireContext(), latestPeerPresence);
                if (!TextUtils.isEmpty(pText)) {
                    binding.tvChatHeaderSubtitle.setText(
                            getString(R.string.chat_detail_secure_badge) + " · " + pText);
                } else {
                    binding.tvChatHeaderSubtitle.setText(R.string.chat_detail_secure_badge);
                }
            } else {
                binding.tvChatHeaderSubtitle.setText(R.string.chat_detail_secure_badge);
            }
            return;
        }
        if (isGroup) {
            binding.viewChatHeaderOnlineDot.setVisibility(View.GONE);
            binding.dotChatHeaderStatus.setVisibility(View.GONE);
            boolean secureGroup = latestChat.isSecureMode();
            boolean announcementOnly = latestChat.isAnnouncementOnly();
            if (secureGroup && announcementOnly) {
                binding.layoutChatHeaderSubtitle.setVisibility(View.VISIBLE);
                binding.tvChatHeaderSubtitle.setText(R.string.group_secure_announcement_badge);
            } else if (secureGroup) {
                binding.layoutChatHeaderSubtitle.setVisibility(View.VISIBLE);
                binding.tvChatHeaderSubtitle.setText(R.string.chat_detail_secure_badge);
            } else if (announcementOnly) {
                binding.layoutChatHeaderSubtitle.setVisibility(View.VISIBLE);
                binding.tvChatHeaderSubtitle.setText(R.string.group_announcement_badge);
            } else {
                binding.layoutChatHeaderSubtitle.setVisibility(View.GONE);
            }
            return;
        }
        // Hội thoại 1-1: hiển thị Online / Last seen theo quyền riêng tư FR-07.04
        if (canShowPeerPresence && latestPeerPresence != null && isAdded()) {
            String presenceText = PresenceUiFormatter.formatPresenceText(requireContext(), latestPeerPresence);
            boolean isOnline = latestPeerPresence.isOnline();
            binding.viewChatHeaderOnlineDot.setVisibility(isOnline ? View.VISIBLE : View.GONE);
            binding.dotChatHeaderStatus.setVisibility(isOnline ? View.VISIBLE : View.GONE);
            binding.layoutChatHeaderSubtitle.setVisibility(!TextUtils.isEmpty(presenceText) ? View.VISIBLE : View.GONE);
            binding.tvChatHeaderSubtitle.setText(presenceText);
        } else {
            binding.viewChatHeaderOnlineDot.setVisibility(View.GONE);
            binding.dotChatHeaderStatus.setVisibility(View.GONE);
            binding.layoutChatHeaderSubtitle.setVisibility(View.GONE);
        }
    }

    private void updateAnnouncementInputState() {
        if (binding == null || latestChat == null) {
            return;
        }
        boolean isGroup = "GROUP".equals(latestChat.getType());
        boolean isDirect = "DIRECT".equals(latestChat.getType());
        boolean isBlockedDirect = isDirect
                && com.prosumerchat.app.data.remote.firebase.BlockPolicy.isBlockedStatus(latestDirectRelationshipStatus);
        boolean canSend = !isBlockedDirect
                && (!isGroup || GroupRbacPolicy.canSendMessage(latestChat.isAnnouncementOnly(), latestUserRole));

        if (isDirect) {
            com.prosumerchat.app.data.remote.firebase.BlockPolicy.ChatBlockUiState uiState =
                    com.prosumerchat.app.data.remote.firebase.BlockPolicy
                            .resolveDirectChatUiState(latestDirectRelationshipStatus);
            if (uiState == com.prosumerchat.app.data.remote.firebase.BlockPolicy.ChatBlockUiState.NORMAL) {
                binding.layoutRelationshipBanner.setVisibility(View.GONE);
            } else if (uiState == com.prosumerchat.app.data.remote.firebase.BlockPolicy.ChatBlockUiState.BLOCKED_BY_ME) {
                binding.layoutRelationshipBanner.setVisibility(View.VISIBLE);
                binding.tvRelationshipBanner.setText(R.string.chat_blocked_by_me_banner);
                binding.btnRelationshipAction.setVisibility(View.VISIBLE);
                binding.btnRelationshipAction.setText(R.string.chat_action_unblock);
                binding.btnRelationshipAction.setOnClickListener(v -> {
                    if (viewModel != null) {
                        viewModel.unblockDirectPeer(new com.prosumerchat.app.data.remote.firebase.FriendDataSource.ResultCallback<Void>() {
                            @Override
                            public void onSuccess(@Nullable Void data) {
                                // LiveData quan hệ tự cập nhật
                            }

                            @Override
                            public void onError(@NonNull Exception error) {
                                if (binding != null && isAdded()) {
                                    Snackbar.make(binding.getRoot(), R.string.error_generic, Snackbar.LENGTH_SHORT).show();
                                }
                            }
                        });
                    }
                });
            } else if (uiState == com.prosumerchat.app.data.remote.firebase.BlockPolicy.ChatBlockUiState.BLOCKED_BY_OTHER) {
                binding.layoutRelationshipBanner.setVisibility(View.VISIBLE);
                binding.tvRelationshipBanner.setText(R.string.chat_blocked_by_other_banner);
                binding.btnRelationshipAction.setVisibility(View.GONE);
            } else {
                binding.layoutRelationshipBanner.setVisibility(View.VISIBLE);
                binding.tvRelationshipBanner.setText(R.string.chat_not_friends_banner);
                binding.btnRelationshipAction.setVisibility(View.VISIBLE);
                binding.btnRelationshipAction.setText(R.string.chat_action_add_friend);
                binding.btnRelationshipAction.setOnClickListener(v -> {
                    String peerUid = viewModel != null ? viewModel.getDirectPeerUid() : null;
                    if (!TextUtils.isEmpty(peerUid) && isAdded()) {
                        startActivity(com.prosumerchat.app.ui.friends.PublicProfileActivity.createIntent(
                                requireContext(),
                                peerUid,
                                latestChat != null ? latestChat.getTitle() : null,
                                latestChat != null ? latestChat.getAvatarUrl() : null,
                                null,
                                chatId
                        ));
                    }
                });
            }
        } else {
            binding.layoutRelationshipBanner.setVisibility(View.GONE);
        }

        if (lastCanSendState != null && lastCanSendState == canSend) {
            return;
        }
        lastCanSendState = canSend;
        quickRepliesAllowed = canSend;
        updateQuickRepliesVisibility();
        binding.includeInputBar.etMessageInput.setEnabled(canSend);
        binding.includeInputBar.btnAttach.setEnabled(canSend);
        binding.includeInputBar.btnMic.setEnabled(canSend);
        binding.includeInputBar.btnSend.setEnabled(canSend);
        binding.includeInputBar.etMessageInput.setHint(
                canSend ? R.string.chat_input_hint_short : R.string.group_announcement_input_locked
        );
    }

    private void renderPinnedBanner() {
        if (binding == null) {
            return;
        }
        if (latestPins.isEmpty()) {
            binding.layoutPinnedBanner.setVisibility(View.GONE);
            return;
        }
        PinnedMessageEntity topPin = latestPins.get(0);
        binding.tvPinnedBannerText.setText(
                getString(R.string.group_pinned_banner_format, latestPins.size(),
                        com.prosumerchat.app.util.ChatPreviewLocalizer.localize(topPin.getContentPreview(),
                                com.prosumerchat.app.util.AppLocale.isVietnamese(requireContext())))
        );
        binding.layoutPinnedBanner.setVisibility(View.VISIBLE);
    }

    private void showMessageActionsPopup(@NonNull MessageEntity message, @NonNull View anchorView) {
        if (!isAdded() || binding == null || viewModel == null) {
            return;
        }
        boolean isGroup = latestChat != null && "GROUP".equals(latestChat.getType());
        boolean canSendHere = !isGroup
                || GroupRbacPolicy.canSendMessage(latestChat.isAnnouncementOnly(), latestUserRole);
        boolean allowCopyAndForward = !isGroup
                || latestChat == null
                || GroupRbacPolicy.canCopyOrForward(latestChat.isNoForward(), latestUserRole);

        boolean canReply = MessageActionPolicy.canReply(
                message.getType(), message.getStatus(), message.isRecalled(), canSendHere);
        boolean canCopy = MessageActionPolicy.canCopy(
                message.getType(), message.getContent(), message.isRecalled(), allowCopyAndForward);
        boolean canForward = MessageActionPolicy.canForward(
                message.getType(), message.getStatus(), message.getContent(),
                message.getMediaUrl(), message.getFileSize(), message.isRecalled(), allowCopyAndForward);
        boolean canRecall = viewModel != null && MessageActionPolicy.canRecall(
                message.getSenderId(), viewModel.getCurrentUserId(),
                message.getType(), message.getStatus(), message.isRecalled(),
                message.getTimestamp(), System.currentTimeMillis());
        boolean canHideForMe = MessageActionPolicy.canHideForMe(message.getStatus());
        boolean canPin = isGroup && GroupRbacPolicy.canPinMessages(latestUserRole);
        boolean canDelete = isGroup && GroupRbacPolicy.canDeleteViolatingMessage(latestUserRole);
        boolean isBlockedDirect = latestChat != null && "DIRECT".equals(latestChat.getType())
                && com.prosumerchat.app.data.remote.firebase.BlockPolicy.isBlockedStatus(latestDirectRelationshipStatus);
        boolean canReact = !isBlockedDirect && MessageReactionPolicy.canReact(
                message.getType(), message.getStatus(), message.isRecalled());
        boolean canEdit = !isBlockedDirect && canSendHere && MessageActionPolicy.canEdit(
                message.getSenderId(), viewModel.getCurrentUserId(),
                message.getType(), message.getStatus(), message.isRecalled(),
                message.getTimestamp(), System.currentTimeMillis());

        boolean canAssignTaskFromMessage = !isBlockedDirect && canAssignTaskHere()
                && !message.isRecalled() && "TEXT".equals(message.getType())
                && message.getContent() != null && !message.getContent().trim().isEmpty();

        if (!canReact && !canEdit && !canReply && !canCopy && !canForward && !canRecall && !canHideForMe && !canPin && !canDelete
                && !canAssignTaskFromMessage) {
            return;
        }

        dismissActivePopups();
        View popupView = LayoutInflater.from(requireContext()).inflate(R.layout.popup_message_actions, null);
        PopupWindow popup = new PopupWindow(
                popupView,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                true
        );
        popup.setOutsideTouchable(true);
        popup.setElevation(16f);
        popup.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));

        bindActionRow(popupView.findViewById(R.id.rowReply), R.drawable.ic_reply_24,
                getString(R.string.msg_action_reply), false, canReply, () -> {
                    popup.dismiss();
                    startReplyingTo(message);
                });
        bindActionRow(popupView.findViewById(R.id.rowCopy), R.drawable.ic_copy_24,
                getString(R.string.msg_action_copy), false, canCopy, () -> {
                    popup.dismiss();
                    copyMessageToClipboard(message);
                });
        bindActionRow(popupView.findViewById(R.id.rowForward), R.drawable.ic_forward_24,
                getString(R.string.msg_action_forward), false, canForward, () -> {
                    popup.dismiss();
                    openForwardBottomSheet(message);
                });
        bindActionRow(popupView.findViewById(R.id.rowEdit), R.drawable.ic_edit,
                getString(R.string.msg_action_edit), false, canEdit, () -> {
                    popup.dismiss();
                    showEditMessageDialog(message);
                });
        bindActionRow(popupView.findViewById(R.id.rowAssignTask), R.drawable.ic_checklist,
                getString(R.string.task_from_message), false, canAssignTaskFromMessage, () -> {
                    popup.dismiss();
                    openCreateTask(message.getContent(), message.getMessageId());
                });
        bindReactionBar(popupView, popup, message, canReact,
                canEdit || canReply || canCopy || canForward || canRecall || canHideForMe || canPin || canDelete
                        || canAssignTaskFromMessage);
        bindActionRow(popupView.findViewById(R.id.rowRecall), R.drawable.ic_delete_outline,
                getString(R.string.msg_action_recall), true, canRecall, () -> {
                    popup.dismiss();
                    confirmRecallMessage(message);
                });
        bindActionRow(popupView.findViewById(R.id.rowHideForMe), R.drawable.ic_delete_outline,
                getString(R.string.msg_action_hide_for_me), false, canHideForMe, () -> {
                    popup.dismiss();
                    hideMessageForMeWithUndo(message);
                });

        boolean hasModeration = canPin || canDelete;
        popupView.findViewById(R.id.dividerModeration).setVisibility(
                hasModeration && (canEdit || canReply || canCopy || canForward || canRecall || canHideForMe)
                        ? View.VISIBLE : View.GONE);

        boolean alreadyPinned = isMessagePinned(message.getMessageId());
        bindActionRow(popupView.findViewById(R.id.rowPin), R.drawable.ic_pin,
                getString(alreadyPinned ? R.string.group_action_unpin_message : R.string.group_action_pin_message),
                false, canPin, () -> {
                    popup.dismiss();
                    if (alreadyPinned) {
                        performUnpin(message.getMessageId());
                    } else {
                        performPin(message);
                    }
                });
        bindActionRow(popupView.findViewById(R.id.rowDelete), R.drawable.ic_delete_outline,
                getString(R.string.group_action_delete_violating_message),
                true, canDelete, () -> {
                    popup.dismiss();
                    confirmDeleteViolatingMessage(message);
                });

        popupView.measure(
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        );
        int popupHeight = popupView.getMeasuredHeight();
        int[] loc = new int[2];
        anchorView.getLocationInWindow(loc);
        int screenHeight = getResources().getDisplayMetrics().heightPixels;
        int yOff = (loc[1] + anchorView.getHeight() + popupHeight > screenHeight - 120)
                ? -(anchorView.getHeight() + popupHeight + 8)
                : 8;
        popup.showAsDropDown(anchorView, 0, yOff);
        messageActionsPopupWindow = popup;
    }

    // ── Thẻ 7: Giao việc trong chat ──────────────────────────

    /** 1-1: hai bên giao cho nhau; nhóm: theo GroupRbacPolicy.canAssignTask; kho cá nhân: không. */
    private boolean canAssignTaskHere() {
        if (latestChat == null || isChatSecureLocked) {
            return false;
        }
        String type = latestChat.getType();
        if ("DIRECT".equals(type)) {
            return !com.prosumerchat.app.data.remote.firebase.BlockPolicy.isBlockedStatus(latestDirectRelationshipStatus);
        }
        return "GROUP".equals(type) && GroupRbacPolicy.canAssignTask(
                latestUserRole, latestChat.isAnnouncementOnly(), latestChat.isAdminOnlyTasks());
    }

    private void openCreateTask(@Nullable String prefillDescription, @Nullable String sourceMessageId) {
        if (!isAdded() || TextUtils.isEmpty(chatId) || latestChat == null) {
            return;
        }
        if (getChildFragmentManager().findFragmentByTag("create_task") != null) {
            return;
        }
        com.prosumerchat.app.ui.task.CreateTaskBottomSheet
                .newInstance(chatId, prefillDescription, sourceMessageId, latestChat.isSecureMode())
                .show(getChildFragmentManager(), "create_task");
    }

    private void openTaskDetail(@NonNull MessageEntity message) {
        if (!isAdded() || TextUtils.isEmpty(message.getTaskId())) {
            return;
        }
        if (getChildFragmentManager().findFragmentByTag("task_detail") != null) {
            return;
        }
        com.prosumerchat.app.ui.task.TaskDetailBottomSheet
                .newInstance(message.getTaskId(), "TASK".equals(message.getType()) ? message.getTaskBatchId() : null)
                .show(getChildFragmentManager(), "task_detail");
    }

    private void bindActionRow(@NonNull View row,
                               int iconRes,
                               @NonNull String title,
                               boolean danger,
                               boolean visible,
                               @NonNull Runnable onClick) {
        row.setVisibility(visible ? View.VISIBLE : View.GONE);
        if (!visible) {
            return;
        }
        ImageView iv = row.findViewById(R.id.ivMenuIcon);
        TextView tv = row.findViewById(R.id.tvMenuTitle);
        iv.setImageResource(iconRes);
        tv.setText(title);
        int color = ContextCompat.getColor(
                requireContext(), danger ? R.color.otter_error_red : R.color.popup_menu_text);
        iv.setColorFilter(color);
        tv.setTextColor(color);
        row.setOnClickListener(v -> onClick.run());
    }

    private void startReplyingTo(@NonNull MessageEntity message) {
        if (viewModel == null || binding == null) {
            return;
        }
        viewModel.setReplyingToMessage(message);
        binding.includeInputBar.etMessageInput.requestFocus();
        InputMethodManager imm = (InputMethodManager) requireContext().getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null) {
            imm.showSoftInput(binding.includeInputBar.etMessageInput, InputMethodManager.SHOW_IMPLICIT);
        }
    }

    private void copyMessageToClipboard(@NonNull MessageEntity message) {
        if (!isAdded() || binding == null || TextUtils.isEmpty(message.getContent())) {
            return;
        }
        android.content.ClipboardManager cm =
                (android.content.ClipboardManager) requireContext().getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm == null) {
            return;
        }
        android.content.ClipData clip =
                android.content.ClipData.newPlainText("message", message.getContent());
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                && latestChat != null && latestChat.isSecureMode()) {
            android.os.PersistableBundle extras = new android.os.PersistableBundle();
            extras.putBoolean(android.content.ClipDescription.EXTRA_IS_SENSITIVE, true);
            clip.getDescription().setExtras(extras);
        }
        cm.setPrimaryClip(clip);
        Snackbar.make(binding.getRoot(), R.string.msg_copied_toast, Snackbar.LENGTH_SHORT).show();
    }

    private void openForwardBottomSheet(@NonNull MessageEntity message) {
        if (!isAdded()) {
            return;
        }
        if ("TEXT".equals(message.getType())
                && message.getContent() != null
                && message.getContent().length() > com.prosumerchat.app.domain.InputSanitizer.MAX_MESSAGE_LENGTH) {
            if (binding != null) {
                Snackbar.make(binding.getRoot(), R.string.msg_forward_too_long, Snackbar.LENGTH_SHORT).show();
            }
            return;
        }
        boolean isVi = Locale.getDefault().getLanguage().startsWith("vi");
        String preview = MessageActionPolicy.buildReplyPreview(
                message.getType(), message.getContent(), message.getFileName(), isVi);
        ForwardMessageBottomSheet.newInstance(message.getMessageId(), preview)
                .show(getChildFragmentManager(), "forward_message_sheet");
    }

    private boolean isMessagePinned(@NonNull String messageId) {
        for (PinnedMessageEntity pin : latestPins) {
            if (messageId.equals(pin.getMessageId())) {
                return true;
            }
        }
        return false;
    }

    private void performPin(@NonNull MessageEntity message) {
        viewModel.pinMessage(message, new FriendDataSource.ResultCallback<Void>() {
            @Override
            public void onSuccess(@Nullable Void data) {
                if (binding != null) {
                    Snackbar.make(binding.getRoot(), R.string.group_feedback_pinned, Snackbar.LENGTH_SHORT).show();
                }
            }

            @Override
            public void onError(@NonNull Exception error) {
                if (binding != null && isAdded()) {
                    String msg = UiMessage.fromError(error, R.string.error_generic).resolve(requireContext());
                    Snackbar.make(binding.getRoot(), msg, Snackbar.LENGTH_SHORT).show();
                }
            }
        });
    }

    private void performUnpin(@NonNull String messageId) {
        viewModel.unpinMessage(messageId, new FriendDataSource.ResultCallback<Void>() {
            @Override
            public void onSuccess(@Nullable Void data) {
                if (binding != null) {
                    Snackbar.make(binding.getRoot(), R.string.group_feedback_unpinned, Snackbar.LENGTH_SHORT).show();
                }
            }

            @Override
            public void onError(@NonNull Exception error) {
                if (binding != null && isAdded()) {
                    String msg = UiMessage.fromError(error, R.string.error_generic).resolve(requireContext());
                    Snackbar.make(binding.getRoot(), msg, Snackbar.LENGTH_SHORT).show();
                }
            }
        });
    }

    private void hideMessageForMeWithUndo(@NonNull MessageEntity message) {
        if (!isAdded() || viewModel == null || binding == null) {
            return;
        }
        VoicePlayerManager voicePlayer = VoicePlayerManager.getInstance(requireContext());
        if (message.getMessageId().equals(voicePlayer.getActiveMessageId())) {
            voicePlayer.stopAndRelease();
        }
        viewModel.hideMessageForMe(message.getMessageId());
        Snackbar.make(binding.getRoot(), R.string.msg_hidden_for_me, 5000)
                .setAction(R.string.msg_action_undo, v -> {
                    if (viewModel != null) {
                        viewModel.unhideMessageForMe(message.getMessageId());
                    }
                })
                .show();
    }

    /** FR-03.04: thanh chọn nhanh 6 cảm xúc ở đầu menu nhấn giữ; cảm xúc đang chọn được tô nền. */
    private void bindReactionBar(@NonNull View popupView,
                                 @NonNull PopupWindow popup,
                                 @NonNull MessageEntity message,
                                 boolean canReact,
                                 boolean hasActionRows) {
        android.widget.LinearLayout bar = popupView.findViewById(R.id.layoutReactionBar);
        View divider = popupView.findViewById(R.id.dividerReactions);
        bar.removeAllViews();
        bar.setVisibility(canReact ? View.VISIBLE : View.GONE);
        divider.setVisibility(canReact && hasActionRows ? View.VISIBLE : View.GONE);
        if (!canReact || viewModel == null) {
            return;
        }
        String mine = MessageReactionPolicy.myReaction(
                MessageReactionPolicy.decode(message.getReactionsJson()), viewModel.getCurrentUserId());
        float density = getResources().getDisplayMetrics().density;
        int size = Math.round(32 * density);
        for (String emoji : MessageReactionPolicy.EMOJIS) {
            TextView choice = new TextView(requireContext());
            android.widget.LinearLayout.LayoutParams lp = new android.widget.LinearLayout.LayoutParams(size, size);
            choice.setLayoutParams(lp);
            choice.setGravity(android.view.Gravity.CENTER);
            choice.setText(emoji);
            choice.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 19);
            choice.setContentDescription(getString(
                    emoji.equals(mine) ? R.string.cd_reaction_remove : R.string.cd_reaction_add, emoji));
            if (emoji.equals(mine)) {
                choice.setBackgroundResource(R.drawable.bg_reaction_choice_selected);
            }
            choice.setOnClickListener(v -> {
                popup.dismiss();
                viewModel.toggleReaction(message.getMessageId(), emoji,
                        new com.prosumerchat.app.data.repository.ChatRepository.MessageActionCallback() {
                            @Override
                            public void onSuccess() {
                            }

                            @Override
                            public void onError(@NonNull Exception error) {
                                if (binding != null && isAdded()) {
                                    Snackbar.make(binding.getRoot(), R.string.msg_reaction_failed,
                                            Snackbar.LENGTH_SHORT).show();
                                }
                            }
                        });
            });
            bar.addView(choice);
        }
    }

    /** FR-03.04: sửa tin văn bản của mình trong 24 giờ. */
    private void showEditMessageDialog(@NonNull MessageEntity message) {
        if (!isAdded() || viewModel == null) {
            return;
        }
        com.google.android.material.textfield.TextInputLayout inputLayout =
                new com.google.android.material.textfield.TextInputLayout(requireContext());
        com.google.android.material.textfield.TextInputEditText input =
                new com.google.android.material.textfield.TextInputEditText(inputLayout.getContext());
        input.setText(message.getContent());
        input.setSelection(input.getText() != null ? input.getText().length() : 0);
        input.setMaxLines(6);
        input.setInputType(android.text.InputType.TYPE_CLASS_TEXT
                | android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE
                | android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        inputLayout.setCounterEnabled(true);
        inputLayout.setCounterMaxLength(MessageActionPolicy.MAX_CONTENT_LENGTH);
        inputLayout.addView(input);
        int pad = Math.round(20 * getResources().getDisplayMetrics().density);
        android.widget.FrameLayout container = new android.widget.FrameLayout(requireContext());
        container.setPadding(pad, pad / 2, pad, 0);
        container.addView(inputLayout);

        androidx.appcompat.app.AlertDialog dialog = new MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.msg_edit_title)
                .setView(container)
                .setNegativeButton(R.string.common_cancel, null)
                .setPositiveButton(R.string.msg_edit_save, null)
                .create();
        dialog.setOnShowListener(d -> dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE)
                .setOnClickListener(v -> {
                    String newText = input.getText() != null ? input.getText().toString() : "";
                    if (!MessageActionPolicy.canEdit(message.getSenderId(), viewModel.getCurrentUserId(),
                            message.getType(), message.getStatus(), message.isRecalled(),
                            message.getTimestamp(), System.currentTimeMillis())) {
                        inputLayout.setError(getString(R.string.msg_edit_expired));
                        return;
                    }
                    switch (MessageActionPolicy.validateEdit(message.getContent(), newText)) {
                        case EMPTY:
                            inputLayout.setError(getString(R.string.msg_edit_empty));
                            return;
                        case TOO_LONG:
                            inputLayout.setError(getString(R.string.msg_edit_too_long));
                            return;
                        case UNCHANGED:
                            dialog.dismiss();
                            return;
                        case OK:
                        default:
                            break;
                    }
                    dialog.dismiss();
                    viewModel.editMessage(message.getMessageId(), newText,
                            new com.prosumerchat.app.data.repository.ChatRepository.MessageActionCallback() {
                                @Override
                                public void onSuccess() {
                                }

                                @Override
                                public void onError(@NonNull Exception error) {
                                    if (binding != null && isAdded()) {
                                        Snackbar.make(binding.getRoot(), R.string.msg_edit_failed,
                                                Snackbar.LENGTH_SHORT).show();
                                    }
                                }
                            });
                }));
        dialog.show();
    }

    private void confirmRecallMessage(@NonNull MessageEntity message) {
        if (!isAdded() || viewModel == null) {
            return;
        }
        new MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.msg_recall_confirm_title)
                .setMessage(R.string.msg_recall_confirm_message)
                .setNegativeButton(R.string.common_cancel, null)
                .setPositiveButton(R.string.msg_action_recall, (d, w) -> {
                    if (isAdded()) {
                        VoicePlayerManager voicePlayer = VoicePlayerManager.getInstance(requireContext());
                        if (message.getMessageId().equals(voicePlayer.getActiveMessageId())) {
                            voicePlayer.stopAndRelease();
                        }
                    }
                    viewModel.recallMessage(message.getMessageId(), new com.prosumerchat.app.data.repository.ChatRepository.RecallCallback() {
                        @Override
                        public void onSynced() {
                            if (binding != null && isAdded()) {
                                Snackbar.make(binding.getRoot(), R.string.msg_recalled, Snackbar.LENGTH_SHORT).show();
                            }
                        }

                        @Override
                        public void onNoNetwork() {
                            if (binding != null && isAdded()) {
                                Snackbar.make(binding.getRoot(), R.string.msg_recall_need_network, Snackbar.LENGTH_SHORT).show();
                            }
                        }

                        @Override
                        public void onPendingOffline() {
                            if (binding != null && isAdded()) {
                                Snackbar.make(binding.getRoot(), R.string.msg_recall_pending_offline, Snackbar.LENGTH_SHORT).show();
                            }
                        }

                        @Override
                        public void onError(@NonNull Exception error) {
                            if (binding != null && isAdded()) {
                                Snackbar.make(binding.getRoot(), R.string.msg_recall_failed, Snackbar.LENGTH_SHORT).show();
                            }
                        }
                    });
                })
                .show();
    }

    private void confirmDeleteViolatingMessage(@NonNull MessageEntity message) {
        if (!isAdded()) {
            return;
        }
        String placeholder = getString(R.string.group_message_deleted_by_admin);
        new MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.group_action_delete_violating_message)
                .setMessage(R.string.group_confirm_delete_violating_message)
                .setNegativeButton(R.string.common_cancel, null)
                .setPositiveButton(R.string.group_action_delete_violating_message, (d, w) ->
                        viewModel.deleteViolatingMessage(message, placeholder, new FriendDataSource.ResultCallback<Void>() {
                            @Override
                            public void onSuccess(@Nullable Void data) {
                                if (binding != null) {
                                    Snackbar.make(binding.getRoot(), R.string.group_feedback_message_deleted, Snackbar.LENGTH_SHORT).show();
                                }
                            }

                            @Override
                            public void onError(@NonNull Exception error) {
                                if (binding != null && isAdded()) {
                                    String msg = UiMessage.fromError(error, R.string.error_generic).resolve(requireContext());
                                    Snackbar.make(binding.getRoot(), msg, Snackbar.LENGTH_SHORT).show();
                                }
                            }
                        }))
                .show();
    }

    private void scrollToMessage(@NonNull String targetMessageId) {
        if (binding == null || messageAdapter == null) {
            return;
        }
        int position = messageAdapter.findPositionByMessageId(targetMessageId);
        if (position >= 0) {
            pendingScrollMessageId = null;
            binding.rvMessages.smoothScrollToPosition(position);
            return;
        }
        pendingScrollMessageId = targetMessageId;
        viewModel.loadOlderMessages();
        Snackbar.make(binding.getRoot(), R.string.group_pinned_message_loading, Snackbar.LENGTH_SHORT).show();
    }

    private void showPinnedMessagesDialog() {
        if (latestPins.isEmpty() || !isAdded()) {
            return;
        }
        String[] items = new String[latestPins.size()];
        for (int i = 0; i < latestPins.size(); i++) {
            items[i] = latestPins.get(i).getContentPreview();
        }
        boolean canUnpin = GroupRbacPolicy.canPinMessages(latestUserRole);

        new MaterialAlertDialogBuilder(requireContext())
                .setTitle(getString(R.string.group_pinned_dialog_title, latestPins.size()))
                .setItems(items, (dialog, which) -> {
                    PinnedMessageEntity selected = latestPins.get(which);
                    if (!canUnpin) {
                        scrollToMessage(selected.getMessageId());
                        return;
                    }
                    String[] actions = new String[]{
                            getString(R.string.group_action_jump_to_message),
                            getString(R.string.group_action_unpin_message)
                    };
                    new MaterialAlertDialogBuilder(requireContext())
                            .setTitle(selected.getContentPreview())
                            .setItems(actions, (d2, actionIndex) -> {
                                if (actionIndex == 0) {
                                    scrollToMessage(selected.getMessageId());
                                } else {
                                    performUnpin(selected.getMessageId());
                                }
                            })
                            .setNegativeButton(R.string.common_cancel, null)
                            .show();
                })
                .setNegativeButton(R.string.common_cancel, null)
                .show();
    }

    private void updateSecureChatGate() {
        if (binding == null) {
            return;
        }
        boolean shouldLock = latestChat != null
                && com.prosumerchat.app.security.AppLockManager.getInstance()
                        .shouldPromptForSecureChat(chatId, latestChat.isSecureMode());
        boolean wasLocked = isChatSecureLocked;
        isChatSecureLocked = shouldLock;
        binding.layoutSecureLockedOverlay.setVisibility(shouldLock ? View.VISIBLE : View.GONE);
        if (shouldLock) {
            if (!securePromptAttempted && isResumed()) {
                securePromptAttempted = true;
                binding.layoutSecureLockedOverlay.post(this::promptUnlockSecureChat);
            }
        } else if (wasLocked && isResumed() && viewModel != null && !TextUtils.isEmpty(chatId)) {
            viewModel.markChatMessagesAsSeen();
        }
    }

    private void promptUnlockSecureChat() {
        if (!isAdded() || binding == null || TextUtils.isEmpty(chatId)) {
            return;
        }
        if (com.prosumerchat.app.security.AppLockManager.getInstance().isAppLocked()) {
            return;
        }
        com.prosumerchat.app.security.BiometricLockHelper.authenticate(
                requireActivity(),
                getString(R.string.secure_chat_prompt_title),
                getString(R.string.secure_chat_prompt_subtitle),
                new com.prosumerchat.app.security.BiometricLockHelper.AuthCallback() {
                    @Override
                    public void onSucceeded() {
                        com.prosumerchat.app.security.AppLockManager.getInstance()
                                .markSecureChatUnlocked(chatId);
                        updateSecureChatGate();
                    }

                    @Override
                    public void onCancelledOrFailed() {
                        // Giữ nguyên layout_secure_locked_overlay che nội dung
                    }
                }
        );
    }

    private void applySecureWindowFlag(boolean secure) {
        if (!isAdded()) {
            return;
        }
        if (secure && !isSecureFlagApplied) {
            requireActivity().getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
            isSecureFlagApplied = true;
        } else if (!secure && isSecureFlagApplied) {
            requireActivity().getWindow().clearFlags(WindowManager.LayoutParams.FLAG_SECURE);
            isSecureFlagApplied = false;
        }
    }

    private void startVoiceRecording() {
        if (binding == null) {
            return;
        }
        if (voiceRecorder == null) {
            voiceRecorder = new VoiceRecorderManager(requireContext());
        }
        boolean started = voiceRecorder.startRecording(new VoiceRecorderManager.Listener() {
            @Override
            public void onAmplitude(int normalizedPercent, long elapsedMs) {
                if (binding != null) {
                    binding.includeInputBar.tvRecordingStatus.setText(
                            getString(R.string.chat_voice_recording, WaveformCodec.formatDuration(elapsedMs)));
                }
            }

            @Override
            public void onError(@NonNull String errorMessage) {
                resetVoiceRecordingUi();
                if (binding != null) {
                    Snackbar.make(binding.getRoot(), errorMessage, Snackbar.LENGTH_SHORT).show();
                }
            }
        });
        if (started) {
            binding.includeInputBar.layoutComposerRow.setVisibility(View.GONE);
            binding.includeInputBar.scrollQuickReplies.setVisibility(View.GONE);
            binding.includeInputBar.layoutRecordingBar.setVisibility(View.VISIBLE);
            binding.includeInputBar.tvRecordingStatus.setText(getString(R.string.chat_voice_recording, "0:00"));
            recordingBackCallback.setEnabled(true);
        }
    }

    private void cancelVoiceRecording() {
        if (voiceRecorder != null) {
            voiceRecorder.cancelRecording();
        }
        resetVoiceRecordingUi();
    }

    private void stopAndSendVoiceRecording() {
        VoiceRecorderManager.RecordingResult result = voiceRecorder != null ? voiceRecorder.stopAndSave() : null;
        resetVoiceRecordingUi();
        if (result == null) {
            if (binding != null) {
                Snackbar.make(binding.getRoot(), R.string.chat_voice_too_short, Snackbar.LENGTH_SHORT).show();
            }
            return;
        }
        if (viewModel != null) {
            viewModel.sendVoiceNote(result, createMediaEnqueueCallback());
        }
    }

    private void resetVoiceRecordingUi() {
        recordingBackCallback.setEnabled(false);
        if (binding == null) {
            return;
        }
        binding.includeInputBar.layoutRecordingBar.setVisibility(View.GONE);
        binding.includeInputBar.layoutComposerRow.setVisibility(View.VISIBLE);
        binding.includeInputBar.btnMic.setImageResource(R.drawable.ic_mic);
        binding.includeInputBar.etMessageInput.setEnabled(true);
        binding.includeInputBar.etMessageInput.setHint(R.string.chat_input_hint_short);
        updateQuickRepliesVisibility();
    }

    private void refreshDirectCallEligibility(@NonNull ChatEntity chat) {
        String myUid = viewModel != null ? viewModel.getCurrentUserId() : "";
        String peerUid = viewModel != null ? viewModel.getDirectPeerUid() : null;
        if (TextUtils.isEmpty(myUid) || TextUtils.isEmpty(peerUid)) {
            canPlaceDirectCall = false;
            if (binding != null) {
                binding.btnChatCall.setVisibility(View.GONE);
                binding.btnChatVideo.setVisibility(View.GONE);
            }
            return;
        }
        Context appCtx = requireContext().getApplicationContext();
        AppExecutors.getInstance().diskIO().execute(() -> {
            FriendEntity friend = AppDatabase.getInstance(appCtx)
                    .friendDao()
                    .getFriendshipWithUserSync(myUid, peerUid);
            String status = friend != null ? friend.getStatus() : null;
            boolean eligible = CallStatePolicy.canInitiateCall(chat.getType(), status, myUid, peerUid);
            if (getActivity() != null) {
                getActivity().runOnUiThread(() -> {
                    canPlaceDirectCall = eligible;
                    if (binding != null) {
                        int vis = eligible ? View.VISIBLE : View.GONE;
                        binding.btnChatCall.setVisibility(vis);
                        binding.btnChatVideo.setVisibility(vis);
                    }
                });
            }
        });
    }

    private void initiateCall(@NonNull String callType) {
        if (!isAdded() || binding == null || latestChat == null) {
            return;
        }
        if (BuildConfig.AGORA_APP_ID == null || BuildConfig.AGORA_APP_ID.trim().isEmpty()) {
            Snackbar.make(binding.getRoot(), R.string.call_not_configured, Snackbar.LENGTH_LONG).show();
            return;
        }
        if (!canPlaceDirectCall || !"DIRECT".equals(latestChat.getType())) {
            Snackbar.make(binding.getRoot(), R.string.call_not_friends_or_blocked, Snackbar.LENGTH_SHORT).show();
            return;
        }
        List<String> needed = new ArrayList<>();
        if (ContextCompat.checkSelfPermission(requireContext(), Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
            needed.add(Manifest.permission.RECORD_AUDIO);
        }
        if (CallType.VIDEO.equals(callType)
                && ContextCompat.checkSelfPermission(requireContext(), Manifest.permission.CAMERA)
                != PackageManager.PERMISSION_GRANTED) {
            needed.add(Manifest.permission.CAMERA);
        }
        if (!needed.isEmpty()) {
            pendingCallType = callType;
            requestCallPermissionsLauncher.launch(needed.toArray(new String[0]));
            return;
        }
        launchOutgoingCall(callType);
    }

    private void launchOutgoingCall(@NonNull String callType) {
        if (!isAdded() || latestChat == null || viewModel == null || TextUtils.isEmpty(chatId)) {
            return;
        }
        if (!isNetworkConnected(requireContext())) {
            if (binding != null) {
                Snackbar.make(binding.getRoot(), R.string.call_error_no_network, Snackbar.LENGTH_SHORT).show();
            }
            return;
        }
        String myUid = viewModel.getCurrentUserId();
        String peerUid = viewModel.getDirectPeerUid();
        if (TextUtils.isEmpty(myUid) || TextUtils.isEmpty(peerUid)) {
            return;
        }
        com.google.firebase.auth.FirebaseUser fbUser =
                com.google.firebase.auth.FirebaseAuth.getInstance().getCurrentUser();
        String myName = com.prosumerchat.app.util.CurrentUserName.get(getString(R.string.app_name));
        String myAvatar = fbUser != null && fbUser.getPhotoUrl() != null
                ? fbUser.getPhotoUrl().toString()
                : null;
        String peerName = !TextUtils.isEmpty(latestChat.getTitle())
                ? latestChat.getTitle()
                : (!TextUtils.isEmpty(chatTitle) ? chatTitle : peerUid);
        String peerAvatar = latestChat.getAvatarUrl();

        CallSession activeCall = CallService.getCurrentSession();
        if (activeCall != null) {
            if (peerUid.equals(activeCall.getPeerUid(myUid))) {
                startActivity(InCallActivity.createResumeIntent(requireContext()));
            } else if (binding != null) {
                Snackbar.make(binding.getRoot(), R.string.call_error_busy_other_call, Snackbar.LENGTH_SHORT).show();
            }
            return;
        }

        CallSession session = CallSignalingRepository.getInstance().createOutgoingSession(
                chatId,
                myUid,
                myName,
                myAvatar,
                peerUid,
                peerName,
                peerAvatar,
                callType
        );
        boolean isSecure = latestChat.isSecureMode();
        if (!CallService.startOutgoing(requireContext(), session, isSecure)) {
            if (binding != null) {
                Snackbar.make(binding.getRoot(), R.string.call_error_busy_other_call, Snackbar.LENGTH_SHORT).show();
            }
            return;
        }
        startActivity(InCallActivity.createOutgoingIntent(requireContext(), session, isSecure));
    }

    private void refreshTimeSensitiveUi() {
        if (binding == null || messageAdapter == null) {
            return;
        }
        int count = messageAdapter.getItemCount();
        if (count > 0) {
            messageAdapter.notifyItemRangeChanged(0, count);
        }
        binding.rvMessages.invalidateItemDecorations();
    }

    private static boolean isNetworkConnected(@NonNull Context context) {
        android.net.ConnectivityManager cm =
                (android.net.ConnectivityManager) context.getSystemService(Context.CONNECTIVITY_SERVICE);
        if (cm == null) {
            return false;
        }
        android.net.Network network = cm.getActiveNetwork();
        if (network == null) {
            return false;
        }
        android.net.NetworkCapabilities caps = cm.getNetworkCapabilities(network);
        return caps != null && caps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET);
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        recordingBackCallback.setEnabled(false);
        if (voiceRecorder != null) {
            voiceRecorder.cancelRecording(); // rời màn khi đang ghi → xoá file tạm
        }
        // Màn chat mới đã đăng ký trước khi màn này bị huỷ: chỉ gỡ đăng ký của chính mình
        if (voicePlaybackListener != null) {
            VoicePlayerManager.getInstance(requireContext()).removeListener(voicePlaybackListener);
            voicePlaybackListener = null;
        }
        dismissActivePopups();
        if (messageAdapter != null) {
            messageAdapter.unregisterAdapterDataObserver(scrollToBottomObserver);
            messageAdapter.unregisterAdapterDataObserver(dateSeparatorObserver);
        }
        if (isSecureFlagApplied && isAdded()) {
            requireActivity().getWindow().clearFlags(WindowManager.LayoutParams.FLAG_SECURE);
            isSecureFlagApplied = false;
        }
        binding = null;
    }
}
