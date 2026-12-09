package com.prosumerchat.app.ui.chatdetail;

import android.os.Bundle;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;
import androidx.paging.LoadState;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.recyclerview.widget.SimpleItemAnimator;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.snackbar.Snackbar;
import com.prosumerchat.app.R;
import com.prosumerchat.app.data.local.room.ChatEntity;
import com.prosumerchat.app.data.local.room.ChatMemberEntity;
import com.prosumerchat.app.data.local.room.PinnedMessageEntity;
import com.prosumerchat.app.data.remote.firebase.FriendDataSource;
import com.prosumerchat.app.data.remote.firebase.GroupRbacPolicy;
import com.prosumerchat.app.databinding.FragmentChatDetailBinding;
import com.prosumerchat.app.ui.group.GroupInfoActivity;

import java.util.Collections;
import java.util.List;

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

    private FragmentChatDetailBinding binding;
    private ChatDetailViewModel viewModel;
    private MessageAdapter messageAdapter;
    private LinearLayoutManager layoutManager;

    @Nullable
    private String chatId;
    @Nullable
    private String chatTitle;
    private boolean isSecureFlagApplied = false;
    @Nullable
    private ChatEntity latestChat;
    @NonNull
    private String latestUserRole = ChatMemberEntity.ROLE_MEMBER;
    @NonNull
    private List<PinnedMessageEntity> latestPins = Collections.emptyList();

    private final RecyclerView.AdapterDataObserver scrollToBottomObserver =
            new RecyclerView.AdapterDataObserver() {
                @Override
                public void onItemRangeInserted(int positionStart, int itemCount) {
                    if (binding == null || layoutManager == null) {
                        return;
                    }
                    if (positionStart == 0 && layoutManager.findFirstVisibleItemPosition() <= 2) {
                        binding.rvMessages.scrollToPosition(0);
                    }
                    if (isResumed() && viewModel != null) {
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

        viewModel = new ViewModelProvider(this).get(ChatDetailViewModel.class);

        setupToolbar();
        setupRecyclerView();
        setupInputBar();
        observeViewModel();

        viewModel.initChat(chatId);
    }

    @Override
    public void onResume() {
        super.onResume();
        if (viewModel != null && !TextUtils.isEmpty(chatId)) {
            viewModel.markChatMessagesAsSeen();
        }
    }

    @Override
    public void onPause() {
        super.onPause();
        if (viewModel != null) {
            viewModel.onLocalUserStoppedTyping();
        }
    }

    private void setupToolbar() {
        String initialTitle = !TextUtils.isEmpty(chatTitle) ? chatTitle : chatId;
        binding.toolbarChatDetail.setTitle(initialTitle);

        boolean isTwoPane = getResources().getConfiguration().screenWidthDp >= 600;
        if (isTwoPane) {
            binding.toolbarChatDetail.setNavigationIcon(null);
        } else {
            binding.toolbarChatDetail.setNavigationOnClickListener(
                    v -> requireActivity().getOnBackPressedDispatcher().onBackPressed()
            );
        }
    }

    private void setupRecyclerView() {
        messageAdapter = new MessageAdapter(
                viewModel.getCurrentUserId(),
                message -> viewModel.retryFailedMessage(message.getMessageId())
        );
        messageAdapter.registerAdapterDataObserver(scrollToBottomObserver);

        layoutManager = new LinearLayoutManager(requireContext(), LinearLayoutManager.VERTICAL, true);
        layoutManager.setItemPrefetchEnabled(true);
        layoutManager.setInitialPrefetchItemCount(10);

        binding.rvMessages.setHasFixedSize(true);
        binding.rvMessages.setItemViewCacheSize(20);
        RecyclerView.ItemAnimator animator = binding.rvMessages.getItemAnimator();
        if (animator instanceof SimpleItemAnimator) {
            ((SimpleItemAnimator) animator).setSupportsChangeAnimations(false);
        }
        binding.rvMessages.setLayoutManager(layoutManager);
        binding.rvMessages.setAdapter(messageAdapter);

        messageAdapter.addLoadStateListener(loadStates -> {
            if (binding == null) {
                return null;
            }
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
        binding.etMessageInput.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
                // Không xử lý
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                if (viewModel == null) {
                    return;
                }
                if (s != null && s.toString().trim().length() > 0) {
                    viewModel.onLocalUserTyping();
                } else {
                    viewModel.onLocalUserStoppedTyping();
                }
            }

            @Override
            public void afterTextChanged(Editable s) {
                // Không xử lý
            }
        });

        binding.btnSend.setOnClickListener(v -> {
            if (binding == null) {
                return;
            }
            String text = binding.etMessageInput.getText() != null
                    ? binding.etMessageInput.getText().toString().trim()
                    : "";
            if (!TextUtils.isEmpty(text)) {
                viewModel.sendTextMessage(text);
                binding.etMessageInput.setText("");
            }
        });
    }

    private void observeViewModel() {
        viewModel.getChatInfo().observe(getViewLifecycleOwner(), chat -> {
            if (binding == null || chat == null) {
                return;
            }
            latestChat = chat;
            if (!TextUtils.isEmpty(chat.getTitle())) {
                binding.toolbarChatDetail.setTitle(chat.getTitle());
            }
            boolean isGroup = "GROUP".equals(chat.getType());
            messageAdapter.setGroupChat(isGroup);

            if (isGroup && !TextUtils.isEmpty(chatId)) {
                binding.toolbarChatDetail.setOnClickListener(v ->
                        startActivity(GroupInfoActivity.createIntent(requireContext(), chatId))
                );
            } else {
                binding.toolbarChatDetail.setOnClickListener(null);
            }

            if (chat.isSecureMode()) {
                binding.toolbarChatDetail.setSubtitle(R.string.chat_detail_secure_badge);
                applySecureWindowFlag(true);
            } else if (isGroup && chat.isAnnouncementOnly()) {
                binding.toolbarChatDetail.setSubtitle(R.string.group_announcement_badge);
                applySecureWindowFlag(false);
            } else {
                binding.toolbarChatDetail.setSubtitle(null);
                applySecureWindowFlag(false);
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

        binding.layoutPinnedBanner.setOnClickListener(v -> showPinnedMessagesDialog());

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
    }

    private void updateAnnouncementInputState() {
        if (binding == null || latestChat == null) {
            return;
        }
        boolean isGroup = "GROUP".equals(latestChat.getType());
        boolean canSend = !isGroup || GroupRbacPolicy.canSendMessage(latestChat.isAnnouncementOnly(), latestUserRole);
        binding.etMessageInput.setEnabled(canSend);
        binding.btnSend.setEnabled(canSend);
        binding.etMessageInput.setHint(
                canSend ? R.string.chat_detail_input_hint : R.string.group_announcement_input_locked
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
                getString(R.string.group_pinned_banner_format, latestPins.size(), topPin.getContentPreview())
        );
        binding.layoutPinnedBanner.setVisibility(View.VISIBLE);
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

        MaterialAlertDialogBuilder builder = new MaterialAlertDialogBuilder(requireContext())
                .setTitle(getString(R.string.group_pinned_dialog_title, latestPins.size()))
                .setNegativeButton(R.string.common_cancel, null);

        if (canUnpin) {
            builder.setItems(items, (dialog, which) -> {
                PinnedMessageEntity selected = latestPins.get(which);
                viewModel.unpinMessage(selected.getMessageId(), new FriendDataSource.ResultCallback<Void>() {
                    @Override
                    public void onSuccess(@Nullable Void data) {
                        if (binding != null) {
                            Snackbar.make(binding.getRoot(), R.string.group_feedback_unpinned, Snackbar.LENGTH_SHORT).show();
                        }
                    }

                    @Override
                    public void onError(@NonNull Exception error) {
                        if (binding != null) {
                            Snackbar.make(binding.getRoot(), R.string.error_generic, Snackbar.LENGTH_SHORT).show();
                        }
                    }
                });
            });
        } else {
            builder.setItems(items, null);
        }
        builder.show();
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

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        if (messageAdapter != null) {
            messageAdapter.unregisterAdapterDataObserver(scrollToBottomObserver);
        }
        if (isSecureFlagApplied && isAdded()) {
            requireActivity().getWindow().clearFlags(WindowManager.LayoutParams.FLAG_SECURE);
            isSecureFlagApplied = false;
        }
        binding = null;
    }
}
