package com.prosumerchat.app.ui.chatlist;

import android.content.Context;
import android.content.DialogInterface;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.PopupWindow;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.annotation.ColorInt;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.ColorUtils;
import androidx.core.view.MenuItemCompat;
import androidx.core.widget.ImageViewCompat;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;
import androidx.recyclerview.widget.LinearLayoutManager;

import com.bumptech.glide.Glide;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.chip.Chip;
import com.google.android.material.chip.ChipGroup;
import com.google.android.material.color.MaterialColors;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.prosumerchat.app.R;
import com.prosumerchat.app.data.local.room.ChatEntity;
import com.prosumerchat.app.data.local.room.ChatTagEntity;
import com.prosumerchat.app.data.repository.ChatTagRepository;
import com.prosumerchat.app.databinding.FragmentChatListBinding;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;

/**
 * ChatListFragment — Danh sách cuộc trò chuyện:
 * - Mỗi dòng chat có nút "..." mở 1 custom dropdown card (PopupWindow) gom đủ 6 tác vụ:
 *   1. Gắn tag (dialog chip chọn nhiều + "+ Tạo tag mới")
 *   2. Ghim / Bỏ ghim
 *   3. Tắt thông báo (1 giờ / 8 giờ / Cho đến khi tôi bật lại) / Bật lại thông báo
 *   4. Đánh dấu đã đọc / chưa đọc
 *   5. Ẩn / Bỏ ẩn cuộc trò chuyện
 *   6. Xóa cuộc trò chuyện (xác nhận, chữ đỏ cảnh báo)
 * - Chế độ chọn nhiều (Multi-Select) kích hoạt từ icon checklist trên AppBar: hỗ trợ chọn tất cả
 *   và áp dụng cả 6 tác vụ hàng loạt.
 * - Mục "Cuộc trò chuyện đã ẩn (n)" ở cuối danh sách chính để mở xem và khôi phục chat đã ẩn.
 */
public class ChatListFragment extends Fragment implements ChatListAdapter.OnChatActionListener {

    public interface OnChatSelectedListener {
        void onChatSelected(@NonNull ChatEntity chat);
    }

    private FragmentChatListBinding binding;
    private ChatListViewModel viewModel;
    private ChatListAdapter adapter;
    @Nullable
    private OnChatSelectedListener chatSelectedListener;
    @Nullable
    private PopupWindow activeRowMenuPopup;

    @NonNull
    private List<ChatEntity> latestVisibleChats = Collections.emptyList();
    @NonNull
    private List<ChatTagEntity> latestTags = Collections.emptyList();
    @NonNull
    private Map<String, List<ChatTagEntity>> latestChatTagsMap = Collections.emptyMap();
    @NonNull
    private Set<String> latestFilterTagIds = Collections.emptySet();
    private boolean isShowingHidden = false;
    private int latestHiddenCount = 0;

    private boolean isMultiSelectMode = false;
    @NonNull
    private final Set<String> selectedChatIds = new HashSet<>();

    // ── Header Inbox OTTER: tìm kiếm + pill lọc + dải Online ─────────────────
    private static final int INBOX_FILTER_ALL = 0;
    private static final int INBOX_FILTER_UNREAD = 1;
    private static final int INBOX_FILTER_GROUPS = 2;
    private static final int MAX_ONLINE_STRIP_ITEMS = 12;

    /** Danh sách hội thoại gốc từ ViewModel (trước khi lọc theo ô tìm kiếm / pill). */
    @NonNull
    private List<ChatEntity> latestSourceChats = Collections.emptyList();
    @NonNull
    private Map<String, Boolean> latestOnlineMap = Collections.emptyMap();
    @NonNull
    private String inboxQuery = "";
    private int inboxFilter = INBOX_FILTER_ALL;

    @Override
    public void onAttach(@NonNull Context context) {
        super.onAttach(context);
        if (context instanceof OnChatSelectedListener) {
            chatSelectedListener = (OnChatSelectedListener) context;
        }
    }

    @Override
    public void onDetach() {
        super.onDetach();
        chatSelectedListener = null;
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater,
                             @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        binding = FragmentChatListBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        viewModel = new ViewModelProvider(this).get(ChatListViewModel.class);

        setupToolbarAndMultiSelectBar();
        setupInboxHeader();
        setupRecyclerView();
        observeViewModel();
    }

    // ── Header Inbox OTTER ───────────────────────────────────────────────────

    private void setupInboxHeader() {
        binding.etInboxSearch.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                inboxQuery = s != null ? s.toString().trim() : "";
                applyInboxFilters();
            }
        });

        binding.tvFilterAll.setOnClickListener(v -> setInboxFilter(INBOX_FILTER_ALL));
        binding.layoutFilterUnread.setOnClickListener(v -> setInboxFilter(INBOX_FILTER_UNREAD));
        binding.tvFilterGroups.setOnClickListener(v -> setInboxFilter(INBOX_FILTER_GROUPS));
        binding.btnInboxFilterTags.setOnClickListener(v -> showTagFilterBottomSheet());
        binding.btnInboxSelectMode.setOnClickListener(v -> enterMultiSelectMode());
        renderInboxFilterPills();
    }

    private void setInboxFilter(int filter) {
        if (inboxFilter == filter) {
            return;
        }
        inboxFilter = filter;
        renderInboxFilterPills();
        applyInboxFilters();
    }

    private void renderInboxFilterPills() {
        if (binding == null) {
            return;
        }
        binding.tvFilterAll.setSelected(inboxFilter == INBOX_FILTER_ALL);
        binding.layoutFilterUnread.setSelected(inboxFilter == INBOX_FILTER_UNREAD);
        binding.tvFilterGroups.setSelected(inboxFilter == INBOX_FILTER_GROUPS);
    }

    /** Lọc danh sách hiển thị theo ô tìm kiếm + pill (chỉ lọc trên RAM, không truy vấn Room). */
    private void applyInboxFilters() {
        if (binding == null || adapter == null) {
            return;
        }
        String query = inboxQuery.toLowerCase(Locale.getDefault());
        List<ChatEntity> filtered = new ArrayList<>();
        int unreadChats = 0;
        for (ChatEntity chat : latestSourceChats) {
            boolean hasUnread = chat.getUnreadCount() > 0;
            if (hasUnread) {
                unreadChats++;
            }
            if (inboxFilter == INBOX_FILTER_UNREAD && !hasUnread) {
                continue;
            }
            if (inboxFilter == INBOX_FILTER_GROUPS && !"GROUP".equals(chat.getType())) {
                continue;
            }
            if (!query.isEmpty() && !matchesInboxQuery(chat, query)) {
                continue;
            }
            filtered.add(chat);
        }

        binding.tvFilterUnreadCount.setVisibility(unreadChats > 0 ? View.VISIBLE : View.GONE);
        binding.tvFilterUnreadCount.setText(unreadChats > 99
                ? getString(R.string.chat_unread_overflow) : String.valueOf(unreadChats));

        latestVisibleChats = filtered;
        adapter.submitList(latestVisibleChats);
        if (isMultiSelectMode) {
            pruneSelectionAgainstVisible();
            updateMultiSelectBarUi();
        }
        boolean isEmpty = latestVisibleChats.isEmpty();
        binding.layoutEmptyState.setVisibility(isEmpty ? View.VISIBLE : View.GONE);
        binding.rvChatList.setVisibility(isEmpty ? View.GONE : View.VISIBLE);
        updateEmptyStateCopy();
    }

    private static boolean matchesInboxQuery(@NonNull ChatEntity chat, @NonNull String lowerQuery) {
        Locale locale = Locale.getDefault();
        String title = chat.getTitle();
        if (!TextUtils.isEmpty(title) && title.toLowerCase(locale).contains(lowerQuery)) {
            return true;
        }
        String preview = chat.isSecureMode() ? null : chat.getLastMessagePreview();
        return !TextUtils.isEmpty(preview) && preview.toLowerCase(locale).contains(lowerQuery);
    }

    private boolean hasActiveInboxFilter() {
        return !inboxQuery.isEmpty() || inboxFilter != INBOX_FILTER_ALL;
    }

    /** Dải "Đang hoạt động": các hội thoại 1-1 mà đối phương đang Online (FR-02.04). */
    private void renderOnlineStrip() {
        if (binding == null) {
            return;
        }
        List<ChatEntity> onlineChats = new ArrayList<>();
        if (!isShowingHidden) {
            for (ChatEntity chat : latestSourceChats) {
                if ("DIRECT".equals(chat.getType())
                        && Boolean.TRUE.equals(latestOnlineMap.get(chat.getChatId()))) {
                    onlineChats.add(chat);
                }
            }
        }
        if (onlineChats.isEmpty()) {
            binding.layoutOnlineStrip.setVisibility(View.GONE);
            binding.containerOnlineUsers.removeAllViews();
            return;
        }
        binding.layoutOnlineStrip.setVisibility(View.VISIBLE);
        binding.tvOnlineCount.setText(getString(R.string.inbox_online_count, onlineChats.size()));

        LinearLayout container = binding.containerOnlineUsers;
        container.removeAllViews();
        LayoutInflater inflater = LayoutInflater.from(container.getContext());
        int shown = Math.min(onlineChats.size(), MAX_ONLINE_STRIP_ITEMS);
        for (int i = 0; i < shown; i++) {
            ChatEntity chat = onlineChats.get(i);
            View item = inflater.inflate(R.layout.item_online_contact, container, false);
            String title = !TextUtils.isEmpty(chat.getTitle()) ? chat.getTitle() : chat.getChatId();
            TextView tvName = item.findViewById(R.id.tv_online_name);
            TextView tvInitials = item.findViewById(R.id.tv_online_initials);
            ImageView ivAvatar = item.findViewById(R.id.iv_online_avatar);
            tvName.setText(firstWord(title));
            tvInitials.setText(buildInitials(title));
            if (!TextUtils.isEmpty(chat.getAvatarUrl())) {
                ivAvatar.setVisibility(View.VISIBLE);
                Glide.with(ivAvatar).load(chat.getAvatarUrl()).circleCrop().into(ivAvatar);
            }
            item.setContentDescription(title);
            item.setOnClickListener(v -> onChatClick(chat));
            container.addView(item);
        }
    }

    @NonNull
    private static String firstWord(@NonNull String name) {
        String trimmed = name.trim();
        int space = trimmed.lastIndexOf(' ');
        // Tên tiếng Việt: lấy từ cuối (tên gọi), ví dụ "Nguyễn Văn An" → "An"
        return space >= 0 ? trimmed.substring(space + 1) : trimmed;
    }

    @NonNull
    private static String buildInitials(@NonNull String name) {
        String[] parts = name.trim().split("\\s+");
        StringBuilder sb = new StringBuilder();
        if (parts.length > 0 && !parts[0].isEmpty()) {
            sb.appendCodePoint(parts[0].codePointAt(0));
        }
        if (parts.length > 1 && !parts[parts.length - 1].isEmpty()) {
            sb.appendCodePoint(parts[parts.length - 1].codePointAt(0));
        }
        return sb.toString().toUpperCase(Locale.getDefault());
    }

    /** Toolbar phụ chỉ hiện khi xem chat đã ẩn; header Inbox OTTER hiện ở danh sách chính. */
    private void updateHeaderVisibility() {
        if (binding == null) {
            return;
        }
        binding.toolbarChatList.setVisibility(isShowingHidden && !isMultiSelectMode ? View.VISIBLE : View.GONE);
        binding.layoutInboxHeader.setVisibility(isShowingHidden ? View.GONE : View.VISIBLE);
    }

    private void setupToolbarAndMultiSelectBar() {
        binding.toolbarChatList.setOnMenuItemClickListener(item -> {
            int id = item.getItemId();
            if (id == R.id.action_select_mode) {
                enterMultiSelectMode();
                return true;
            }
            if (id == R.id.action_filter_tags) {
                showTagFilterBottomSheet();
                return true;
            }
            return false;
        });

        binding.toolbarChatList.setNavigationOnClickListener(v -> {
            if (isShowingHidden) {
                viewModel.setShowingHiddenChats(false);
            }
        });

        binding.btnClearTagFilter.setOnClickListener(v -> viewModel.clearTagFilter());
        binding.layoutHiddenChatsFooter.setOnClickListener(v -> {
            exitMultiSelectMode();
            viewModel.setShowingHiddenChats(true);
        });

        // Multi-Select action bar
        binding.btnMultiClose.setOnClickListener(v -> exitMultiSelectMode());
        binding.btnMultiSelectAll.setOnClickListener(v -> toggleSelectAllVisible());
        binding.btnBulkTag.setOnClickListener(v -> handleBulkTag());
        binding.btnBulkPin.setOnClickListener(v -> handleBulkPin());
        binding.btnBulkMute.setOnClickListener(v -> handleBulkMute());
        binding.btnBulkRead.setOnClickListener(v -> handleBulkRead());
        binding.btnBulkHide.setOnClickListener(v -> handleBulkHide());
        binding.btnBulkDelete.setOnClickListener(v -> handleBulkDelete());
    }

    private void setupRecyclerView() {
        adapter = new ChatListAdapter(this);
        binding.rvChatList.setLayoutManager(new LinearLayoutManager(requireContext()));
        binding.rvChatList.setAdapter(adapter);
    }

    private void observeViewModel() {
        viewModel.isShowingHiddenChats().observe(getViewLifecycleOwner(), hidden -> {
            isShowingHidden = Boolean.TRUE.equals(hidden);
            exitMultiSelectMode();
            updateToolbarForHiddenMode();
            renderHiddenFooter();
            renderActiveFilterBar();
            updateEmptyStateCopy();
        });

        viewModel.getHiddenChatCount().observe(getViewLifecycleOwner(), count -> {
            latestHiddenCount = count != null ? count : 0;
            renderHiddenFooter();
        });

        viewModel.getAllTags().observe(getViewLifecycleOwner(), tags -> {
            latestTags = tags != null ? tags : Collections.emptyList();
            renderActiveFilterBar();
        });

        viewModel.getChatTagsMap().observe(getViewLifecycleOwner(), map -> {
            latestChatTagsMap = map != null ? map : Collections.emptyMap();
            if (adapter != null) {
                adapter.setChatTagsMap(latestChatTagsMap);
            }
        });

        viewModel.getSelectedFilterTagIds().observe(getViewLifecycleOwner(), selectedIds -> {
            latestFilterTagIds = selectedIds != null ? selectedIds : Collections.emptySet();
            renderActiveFilterBar();
            updateEmptyStateCopy();
        });

        viewModel.getChats().observe(getViewLifecycleOwner(), chats -> {
            if (binding == null) {
                return;
            }
            latestSourceChats = chats != null ? chats : Collections.emptyList();
            applyInboxFilters();
            renderOnlineStrip();
        });

        viewModel.getChatOnlineMap().observe(getViewLifecycleOwner(), onlineMap -> {
            if (binding == null || onlineMap == null) {
                return;
            }
            latestOnlineMap = onlineMap;
            adapter.setOnlineStatusMap(onlineMap);
            renderOnlineStrip();
        });
    }

    private void updateToolbarForHiddenMode() {
        if (binding == null) {
            return;
        }
        updateHeaderVisibility();
        renderOnlineStrip();
        if (isShowingHidden) {
            binding.toolbarChatList.setTitle(R.string.chat_hidden_title);
            binding.toolbarChatList.setNavigationIcon(R.drawable.ic_arrow_back);
            binding.toolbarChatList.setNavigationContentDescription(R.string.cd_navigate_back);
            MenuItem filterItem = binding.toolbarChatList.getMenu().findItem(R.id.action_filter_tags);
            if (filterItem != null) {
                filterItem.setVisible(false);
            }
        } else {
            binding.toolbarChatList.setTitle(R.string.label_chats);
            binding.toolbarChatList.setNavigationIcon(null);
            MenuItem filterItem = binding.toolbarChatList.getMenu().findItem(R.id.action_filter_tags);
            if (filterItem != null) {
                filterItem.setVisible(true);
            }
        }
    }

    private void renderHiddenFooter() {
        if (binding == null) {
            return;
        }
        boolean showFooter = !isShowingHidden && !isMultiSelectMode && latestHiddenCount > 0;
        binding.layoutHiddenChatsFooter.setVisibility(showFooter ? View.VISIBLE : View.GONE);
        if (showFooter) {
            binding.tvHiddenChatsCount.setText(getString(R.string.chat_hidden_footer_format, latestHiddenCount));
        }
    }

    private void updateEmptyStateCopy() {
        if (binding == null) {
            return;
        }
        if (isShowingHidden) {
            binding.tvEmptyTitle.setText(R.string.chat_hidden_empty_title);
            binding.tvEmptyMessage.setText(R.string.chat_hidden_empty_message);
        } else if (hasActiveInboxFilter() && !latestSourceChats.isEmpty()) {
            binding.tvEmptyTitle.setText(R.string.inbox_empty_search);
            binding.tvEmptyMessage.setText("");
        } else if (!latestFilterTagIds.isEmpty()) {
            binding.tvEmptyTitle.setText(R.string.chat_tag_empty_filter_title);
            binding.tvEmptyMessage.setText(R.string.chat_tag_empty_filter_message);
        } else {
            binding.tvEmptyTitle.setText(R.string.empty_chats_title);
            binding.tvEmptyMessage.setText(R.string.empty_chats_message);
        }
    }

    private void renderActiveFilterBar() {
        if (binding == null) {
            return;
        }
        boolean hasFilter = !isShowingHidden && !latestFilterTagIds.isEmpty();

        MenuItem filterItem = binding.toolbarChatList.getMenu().findItem(R.id.action_filter_tags);
        if (filterItem != null) {
            @ColorInt int tint = MaterialColors.getColor(
                    binding.toolbarChatList,
                    hasFilter
                            ? androidx.appcompat.R.attr.colorPrimary
                            : com.google.android.material.R.attr.colorOnSurface
            );
            MenuItemCompat.setIconTintList(filterItem, ColorStateList.valueOf(tint));
        }
        // Nút lọc nhãn trên header Inbox OTTER Flat: nền Accent Blue (#219BF1) + icon trắng khi đang lọc
        binding.btnInboxFilterTags.setBackgroundResource(hasFilter
                ? R.drawable.bg_otter_send_primary : R.drawable.bg_otter_outline_circle);
        ImageViewCompat.setImageTintList(binding.btnInboxFilterTags, ColorStateList.valueOf(hasFilter
                ? Color.WHITE
                : ContextCompat.getColor(requireContext(), R.color.chat_icon_tint)));

        binding.containerActiveFilterChips.removeAllViews();
        if (!hasFilter) {
            binding.layoutActiveTagFilter.setVisibility(View.GONE);
            return;
        }
        binding.layoutActiveTagFilter.setVisibility(View.VISIBLE);

        Context ctx = requireContext();
        float density = ctx.getResources().getDisplayMetrics().density;
        @ColorInt int textColor = MaterialColors.getColor(
                binding.layoutActiveTagFilter, com.google.android.material.R.attr.colorOnSurface);

        for (ChatTagEntity tag : latestTags) {
            if (!latestFilterTagIds.contains(tag.getTagId())) {
                continue;
            }
            LinearLayout chip = new LinearLayout(ctx);
            chip.setOrientation(LinearLayout.HORIZONTAL);
            chip.setGravity(Gravity.CENTER_VERTICAL);
            chip.setPadding(
                    Math.round(10 * density),
                    Math.round(5 * density),
                    Math.round(10 * density),
                    Math.round(5 * density)
            );
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
            );
            lp.setMarginEnd(Math.round(6 * density));
            chip.setLayoutParams(lp);

            GradientDrawable bg = new GradientDrawable();
            bg.setShape(GradientDrawable.RECTANGLE);
            bg.setCornerRadius(16 * density);
            bg.setColor(ColorUtils.setAlphaComponent(tag.getColorInt(), 42));
            bg.setStroke(Math.max(1, Math.round(density)), ColorUtils.setAlphaComponent(tag.getColorInt(), 120));
            chip.setBackground(bg);

            View dot = new View(ctx);
            int dotSize = Math.round(8 * density);
            LinearLayout.LayoutParams dotLp = new LinearLayout.LayoutParams(dotSize, dotSize);
            dotLp.setMarginEnd(Math.round(6 * density));
            dot.setLayoutParams(dotLp);
            GradientDrawable dotBg = new GradientDrawable();
            dotBg.setShape(GradientDrawable.OVAL);
            dotBg.setColor(tag.getColorInt());
            dot.setBackground(dotBg);
            chip.addView(dot);

            TextView tv = new TextView(ctx);
            tv.setText(tag.getName());
            tv.setTextColor(textColor);
            tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
            chip.addView(tv);

            chip.setOnClickListener(v -> {
                Set<String> updated = new HashSet<>(latestFilterTagIds);
                updated.remove(tag.getTagId());
                viewModel.setSelectedFilterTagIds(updated);
            });
            binding.containerActiveFilterChips.addView(chip);
        }
    }

    // ── Per-chat "..." Dropdown Menu (PopupWindow — đủ 6 tác vụ theo đúng thứ tự) ──

    private void showChatItemDropdown(@NonNull ChatEntity chat, @NonNull View anchor) {
        if (!isAdded() || binding == null) {
            return;
        }
        dismissRowMenuPopup();

        Context ctx = requireContext();
        View popupView = LayoutInflater.from(ctx).inflate(R.layout.popup_chat_item_menu, null);
        int popupWidthPx = getResources().getDimensionPixelSize(R.dimen.chat_item_menu_width);
        PopupWindow popupWindow = new PopupWindow(
                popupView,
                popupWidthPx,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                true
        );
        popupWindow.setOutsideTouchable(true);
        popupWindow.setElevation(16f);
        popupWindow.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));

        boolean isMuted = chat.isEffectivelyMuted(System.currentTimeMillis());
        boolean isUnread = chat.getUnreadCount() > 0;
        boolean isHidden = chat.isArchived();

        // 1. Gắn tag
        bindDropdownRow(
                popupView.findViewById(R.id.rowTag),
                R.drawable.ic_label_outline,
                getString(R.string.chat_menu_tag),
                false,
                () -> {
                    popupWindow.dismiss();
                    showAssignTagsChipDialog(Collections.singletonList(chat));
                }
        );

        // 2. Ghim / Bỏ ghim
        bindDropdownRow(
                popupView.findViewById(R.id.rowPin),
                R.drawable.ic_pin_outline,
                getString(chat.isPinned() ? R.string.chat_menu_unpin : R.string.chat_menu_pin),
                false,
                () -> {
                    popupWindow.dismiss();
                    viewModel.setPinned(Collections.singletonList(chat.getChatId()), !chat.isPinned());
                }
        );

        // 3. Tắt thông báo / Bật lại thông báo
        bindDropdownRow(
                popupView.findViewById(R.id.rowMute),
                isMuted ? R.drawable.ic_notifications_outline : R.drawable.ic_notifications_off_outline,
                getString(isMuted ? R.string.chat_menu_unmute : R.string.chat_menu_mute),
                false,
                () -> {
                    popupWindow.dismiss();
                    if (isMuted) {
                        viewModel.setMuted(Collections.singletonList(chat.getChatId()), false, 0L);
                    } else {
                        showMuteDurationDialog(Collections.singletonList(chat.getChatId()), false);
                    }
                }
        );

        // 4. Đánh dấu đã đọc / chưa đọc
        bindDropdownRow(
                popupView.findViewById(R.id.rowMarkRead),
                isUnread ? R.drawable.ic_mark_chat_read_outline : R.drawable.ic_mark_chat_unread_outline,
                getString(isUnread ? R.string.chat_menu_mark_read : R.string.chat_menu_mark_unread),
                false,
                () -> {
                    popupWindow.dismiss();
                    viewModel.setReadStatus(Collections.singletonList(chat.getChatId()), isUnread);
                }
        );

        // 5. Ẩn / Bỏ ẩn cuộc trò chuyện
        bindDropdownRow(
                popupView.findViewById(R.id.rowArchive),
                R.drawable.ic_visibility_off_outline,
                getString(isHidden ? R.string.chat_menu_unhide : R.string.chat_menu_hide),
                false,
                () -> {
                    popupWindow.dismiss();
                    viewModel.setArchived(Collections.singletonList(chat.getChatId()), !isHidden);
                }
        );

        // 6. Xóa cuộc trò chuyện (màu đỏ cảnh báo)
        bindDropdownRow(
                popupView.findViewById(R.id.rowDelete),
                R.drawable.ic_delete_outline,
                getString(R.string.chat_menu_delete),
                true,
                () -> {
                    popupWindow.dismiss();
                    confirmDeleteChats(Collections.singletonList(chat), false);
                }
        );

        // Đo kích thước để tự bật ngược lên trên nếu dòng chat sát đáy màn hình
        popupView.measure(
                View.MeasureSpec.makeMeasureSpec(popupWidthPx, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        );
        int popupHeightPx = popupView.getMeasuredHeight();
        int endMargin = getResources().getDimensionPixelSize(R.dimen.popup_menu_end_margin);
        int[] loc = new int[2];
        anchor.getLocationOnScreen(loc);
        int screenHeight = getResources().getDisplayMetrics().heightPixels;
        int spaceBelow = screenHeight - (loc[1] + anchor.getHeight());
        int xOff = anchor.getWidth() - popupWidthPx - endMargin;
        int yOff = spaceBelow >= popupHeightPx + endMargin
                ? Math.round(4 * getResources().getDisplayMetrics().density)
                : -(popupHeightPx + anchor.getHeight());

        popupWindow.showAsDropDown(anchor, xOff, yOff);
        activeRowMenuPopup = popupWindow;
    }

    private void bindDropdownRow(@NonNull View row,
                                 int iconRes,
                                 @NonNull String title,
                                 boolean destructive,
                                 @NonNull Runnable onClick) {
        ImageView ivIcon = row.findViewById(R.id.ivMenuIcon);
        TextView tvTitle = row.findViewById(R.id.tvMenuTitle);
        ivIcon.setImageResource(iconRes);
        tvTitle.setText(title);

        @ColorInt int tintColor = destructive
                ? MaterialColors.getColor(row, androidx.appcompat.R.attr.colorError)
                : ContextCompat.getColor(row.getContext(), R.color.popup_menu_text);
        ImageViewCompat.setImageTintList(ivIcon, ColorStateList.valueOf(tintColor));
        tvTitle.setTextColor(tintColor);
        row.setOnClickListener(v -> onClick.run());
    }

    private void dismissRowMenuPopup() {
        if (activeRowMenuPopup != null && activeRowMenuPopup.isShowing()) {
            activeRowMenuPopup.dismiss();
        }
        activeRowMenuPopup = null;
    }

    // ── Dialog thời lượng Tắt thông báo (1 giờ / 8 giờ / Cho đến khi tôi bật lại) ──

    private void showMuteDurationDialog(@NonNull List<String> chatIds, boolean exitMultiAfter) {
        if (!isAdded() || chatIds.isEmpty()) {
            return;
        }
        CharSequence[] options = new CharSequence[]{
                getString(R.string.chat_mute_1_hour),
                getString(R.string.chat_mute_8_hours),
                getString(R.string.chat_mute_until_enabled)
        };
        new MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.chat_mute_duration_title)
                .setItems(options, (dialog, which) -> {
                    long now = System.currentTimeMillis();
                    long mutedUntil = 0L;
                    if (which == 0) {
                        mutedUntil = now + TimeUnit.HOURS.toMillis(1);
                    } else if (which == 1) {
                        mutedUntil = now + TimeUnit.HOURS.toMillis(8);
                    }
                    viewModel.setMuted(chatIds, true, mutedUntil);
                    if (exitMultiAfter) {
                        exitMultiSelectMode();
                    }
                })
                .setNegativeButton(R.string.common_cancel, null)
                .show();
    }

    // ── Dialog xác nhận Xóa cuộc trò chuyện (chữ "Xóa" màu đỏ cảnh báo) ──

    private void confirmDeleteChats(@NonNull List<ChatEntity> targets, boolean exitMultiAfter) {
        if (!isAdded() || targets.isEmpty()) {
            return;
        }
        String message;
        if (targets.size() == 1) {
            ChatEntity c = targets.get(0);
            String title = !TextUtils.isEmpty(c.getTitle()) ? c.getTitle() : c.getChatId();
            message = getString(R.string.chat_delete_confirm_single, title);
        } else {
            message = getString(R.string.chat_delete_confirm_multi, targets.size());
        }

        List<String> ids = new ArrayList<>(targets.size());
        for (ChatEntity c : targets) {
            ids.add(c.getChatId());
        }

        AlertDialog dialog = new MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.chat_delete_confirm_title)
                .setMessage(message)
                .setNegativeButton(R.string.common_cancel, null)
                .setPositiveButton(R.string.chat_delete_action, (d, w) -> {
                    viewModel.deleteChatsLocal(ids);
                    if (exitMultiAfter) {
                        exitMultiSelectMode();
                    }
                })
                .create();

        dialog.setOnShowListener(d -> {
            Button positiveBtn = dialog.getButton(DialogInterface.BUTTON_POSITIVE);
            if (positiveBtn != null) {
                @ColorInt int errorColor = MaterialColors.getColor(
                        positiveBtn, androidx.appcompat.R.attr.colorError);
                positiveBtn.setTextColor(errorColor);
            }
        });
        dialog.show();
    }

    // ── Dialog Gắn tag dạng Chip chọn nhiều + "+ Tạo tag mới" ────────────────

    private void showAssignTagsChipDialog(@NonNull List<ChatEntity> targets) {
        if (!isAdded() || targets.isEmpty()) {
            return;
        }
        Context ctx = requireContext();
        View dialogView = getLayoutInflater().inflate(R.layout.dialog_assign_tags, null);
        ChipGroup chipGroup = dialogView.findViewById(R.id.chip_group_assign_tags);
        View btnCreateInline = dialogView.findViewById(R.id.btn_create_new_tag_inline);

        // Nếu chọn 1 chat: pre-check toàn bộ tag đã gắn; nếu nhiều chat: pre-check tag chung của tất cả chat chọn
        Set<String> preCheckedIds = new HashSet<>();
        if (targets.size() == 1) {
            List<ChatTagEntity> assigned = latestChatTagsMap.get(targets.get(0).getChatId());
            if (assigned != null) {
                for (ChatTagEntity t : assigned) {
                    preCheckedIds.add(t.getTagId());
                }
            }
        } else {
            for (int i = 0; i < targets.size(); i++) {
                List<ChatTagEntity> assigned = latestChatTagsMap.get(targets.get(i).getChatId());
                Set<String> ids = new HashSet<>();
                if (assigned != null) {
                    for (ChatTagEntity t : assigned) {
                        ids.add(t.getTagId());
                    }
                }
                if (i == 0) {
                    preCheckedIds.addAll(ids);
                } else {
                    preCheckedIds.retainAll(ids);
                }
            }
        }

        Set<String> workingSelection = new HashSet<>(preCheckedIds);
        float density = ctx.getResources().getDisplayMetrics().density;

        for (ChatTagEntity tag : latestTags) {
            Chip chip = new Chip(ctx);
            chip.setText(tag.getName());
            chip.setCheckable(true);
            chip.setCheckedIconVisible(true);
            chip.setChecked(workingSelection.contains(tag.getTagId()));

            GradientDrawable dot = new GradientDrawable();
            dot.setShape(GradientDrawable.OVAL);
            dot.setColor(tag.getColorInt());
            int dotPx = Math.round(10 * density);
            dot.setBounds(0, 0, dotPx, dotPx);
            dot.setSize(dotPx, dotPx);
            chip.setChipIcon(dot);
            chip.setChipIconVisible(true);

            int checkedBg = ColorUtils.setAlphaComponent(tag.getColorInt(), 50);
            int uncheckedBg = MaterialColors.getColor(
                    chipGroup, com.google.android.material.R.attr.colorSurfaceContainerLow);
            chip.setChipBackgroundColor(new ColorStateList(
                    new int[][]{new int[]{android.R.attr.state_checked}, new int[]{}},
                    new int[]{checkedBg, uncheckedBg}
            ));
            chip.setChipStrokeWidth(density);
            chip.setChipStrokeColor(ColorStateList.valueOf(
                    ColorUtils.setAlphaComponent(tag.getColorInt(), 140)
            ));

            chip.setOnCheckedChangeListener((btn, isChecked) -> {
                if (isChecked) {
                    workingSelection.add(tag.getTagId());
                } else {
                    workingSelection.remove(tag.getTagId());
                }
            });
            chipGroup.addView(chip);
        }

        List<String> targetChatIds = new ArrayList<>(targets.size());
        for (ChatEntity c : targets) {
            targetChatIds.add(c.getChatId());
        }

        AlertDialog dialog = new MaterialAlertDialogBuilder(ctx)
                .setTitle(R.string.chat_tag_assign_title)
                .setView(dialogView)
                .setNegativeButton(R.string.common_cancel, null)
                .setPositiveButton(R.string.action_save, (d, w) -> {
                    viewModel.setTagsForChats(targetChatIds, new ArrayList<>(workingSelection));
                    if (isMultiSelectMode) {
                        exitMultiSelectMode();
                    }
                })
                .create();

        btnCreateInline.setOnClickListener(v -> {
            dialog.dismiss();
            showEditTagDialog(null, targets);
        });

        dialog.show();
    }

    // ── Chế độ chọn nhiều (Multi-Select Mode) ────────────────────────────────

    private void enterMultiSelectMode() {
        if (binding == null || isMultiSelectMode) {
            return;
        }
        dismissRowMenuPopup();
        isMultiSelectMode = true;
        selectedChatIds.clear();
        binding.layoutMultiSelectBar.setVisibility(View.VISIBLE);
        updateHeaderVisibility();
        renderHiddenFooter();
        updateMultiSelectBarUi();
        if (adapter != null) {
            adapter.setSelectionState(true, selectedChatIds);
        }
    }

    private void exitMultiSelectMode() {
        if (binding == null) {
            return;
        }
        isMultiSelectMode = false;
        selectedChatIds.clear();
        binding.layoutMultiSelectBar.setVisibility(View.GONE);
        updateHeaderVisibility();
        renderHiddenFooter();
        if (adapter != null) {
            adapter.setSelectionState(false, selectedChatIds);
        }
    }

    private void pruneSelectionAgainstVisible() {
        Set<String> visibleIds = new HashSet<>();
        for (ChatEntity c : latestVisibleChats) {
            visibleIds.add(c.getChatId());
        }
        selectedChatIds.retainAll(visibleIds);
    }

    private void toggleSelectAllVisible() {
        if (latestVisibleChats.isEmpty()) {
            return;
        }
        if (selectedChatIds.size() >= latestVisibleChats.size()) {
            selectedChatIds.clear();
        } else {
            selectedChatIds.clear();
            for (ChatEntity c : latestVisibleChats) {
                selectedChatIds.add(c.getChatId());
            }
        }
        updateMultiSelectBarUi();
        if (adapter != null) {
            adapter.setSelectionState(true, selectedChatIds);
        }
    }

    private void updateMultiSelectBarUi() {
        if (binding == null) {
            return;
        }
        int count = selectedChatIds.size();
        binding.tvMultiCount.setText(getString(R.string.chat_multi_count_format, count));
        boolean allSelected = !latestVisibleChats.isEmpty() && count >= latestVisibleChats.size();
        binding.btnMultiSelectAll.setText(
                allSelected ? R.string.chat_multi_deselect_all : R.string.chat_multi_select_all
        );

        boolean hasSelection = count > 0;
        float alpha = hasSelection ? 1.0f : 0.35f;
        View[] bulkButtons = {
                binding.btnBulkTag,
                binding.btnBulkPin,
                binding.btnBulkMute,
                binding.btnBulkRead,
                binding.btnBulkHide,
                binding.btnBulkDelete
        };
        for (View b : bulkButtons) {
            b.setEnabled(hasSelection);
            b.setAlpha(alpha);
        }
    }

    @NonNull
    private List<ChatEntity> getSelectedChatEntities() {
        List<ChatEntity> selected = new ArrayList<>();
        for (ChatEntity c : latestVisibleChats) {
            if (selectedChatIds.contains(c.getChatId())) {
                selected.add(c);
            }
        }
        return selected;
    }

    @NonNull
    private List<String> getSelectedChatIdList() {
        return new ArrayList<>(selectedChatIds);
    }

    private void handleBulkTag() {
        List<ChatEntity> targets = getSelectedChatEntities();
        if (!targets.isEmpty()) {
            showAssignTagsChipDialog(targets);
        }
    }

    private void handleBulkPin() {
        List<ChatEntity> targets = getSelectedChatEntities();
        if (targets.isEmpty()) {
            return;
        }
        boolean anyUnpinned = false;
        for (ChatEntity c : targets) {
            if (!c.isPinned()) {
                anyUnpinned = true;
                break;
            }
        }
        viewModel.setPinned(getSelectedChatIdList(), anyUnpinned);
        exitMultiSelectMode();
    }

    private void handleBulkMute() {
        List<ChatEntity> targets = getSelectedChatEntities();
        if (targets.isEmpty()) {
            return;
        }
        long now = System.currentTimeMillis();
        boolean anyUnmuted = false;
        for (ChatEntity c : targets) {
            if (!c.isEffectivelyMuted(now)) {
                anyUnmuted = true;
                break;
            }
        }
        if (anyUnmuted) {
            showMuteDurationDialog(getSelectedChatIdList(), true);
        } else {
            viewModel.setMuted(getSelectedChatIdList(), false, 0L);
            exitMultiSelectMode();
        }
    }

    private void handleBulkRead() {
        List<ChatEntity> targets = getSelectedChatEntities();
        if (targets.isEmpty()) {
            return;
        }
        boolean anyUnread = false;
        for (ChatEntity c : targets) {
            if (c.getUnreadCount() > 0) {
                anyUnread = true;
                break;
            }
        }
        viewModel.setReadStatus(getSelectedChatIdList(), anyUnread);
        exitMultiSelectMode();
    }

    private void handleBulkHide() {
        List<String> ids = getSelectedChatIdList();
        if (ids.isEmpty()) {
            return;
        }
        viewModel.setArchived(ids, !isShowingHidden);
        exitMultiSelectMode();
    }

    private void handleBulkDelete() {
        List<ChatEntity> targets = getSelectedChatEntities();
        if (!targets.isEmpty()) {
            confirmDeleteChats(targets, true);
        }
    }

    // ── BottomSheet lọc theo nhãn ────────────────────────────────────────────

    private void showTagFilterBottomSheet() {
        if (!isAdded()) {
            return;
        }
        BottomSheetDialog dialog = new BottomSheetDialog(requireContext());
        View sheetView = getLayoutInflater().inflate(R.layout.bottom_sheet_tag_filter, null);
        dialog.setContentView(sheetView);
        dialog.setOnShowListener(d -> {
            View bottomSheet = dialog.findViewById(com.google.android.material.R.id.design_bottom_sheet);
            if (bottomSheet != null) {
                bottomSheet.setBackgroundColor(Color.TRANSPARENT);
            }
        });

        View rowAll = sheetView.findViewById(R.id.row_filter_all);
        ImageView ivAllCheck = sheetView.findViewById(R.id.iv_filter_all_check);
        LinearLayout containerTags = sheetView.findViewById(R.id.container_filter_tags);
        View btnManage = sheetView.findViewById(R.id.btn_manage_tags);
        View btnReset = sheetView.findViewById(R.id.btn_reset_filter);
        View btnApply = sheetView.findViewById(R.id.btn_apply_filter);

        Set<String> workingSelection = new HashSet<>(latestFilterTagIds);
        List<CheckBox> tagCheckBoxes = new ArrayList<>();

        Runnable syncAllIndicator = () -> {
            boolean allActive = workingSelection.isEmpty();
            ivAllCheck.setVisibility(allActive ? View.VISIBLE : View.INVISIBLE);
            rowAll.setBackgroundResource(allActive
                    ? R.drawable.bg_otter_active_box
                    : R.drawable.bg_otter_flat_inner_box);
        };

        rowAll.setOnClickListener(v -> {
            workingSelection.clear();
            for (CheckBox cb : tagCheckBoxes) {
                cb.setChecked(false);
            }
            syncAllIndicator.run();
            viewModel.clearTagFilter();
            dialog.dismiss();
        });

        Context ctx = requireContext();
        float density = ctx.getResources().getDisplayMetrics().density;
        @ColorInt int textColor = ContextCompat.getColor(ctx, R.color.otter_brand_title);
        ColorStateList accentCheckTint = ColorStateList.valueOf(
                ContextCompat.getColor(ctx, R.color.otter_accent_blue)
        );

        for (ChatTagEntity tag : latestTags) {
            LinearLayout row = new LinearLayout(ctx);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    Math.round(52 * density)
            );
            rowLp.bottomMargin = Math.round(8 * density);
            row.setLayoutParams(rowLp);
            row.setPadding(
                    Math.round(16 * density),
                    0,
                    Math.round(12 * density),
                    0
            );
            boolean initiallyChecked = workingSelection.contains(tag.getTagId());
            row.setBackgroundResource(initiallyChecked
                    ? R.drawable.bg_otter_active_box
                    : R.drawable.bg_otter_flat_inner_box);

            View dot = new View(ctx);
            int dotSize = Math.round(12 * density);
            LinearLayout.LayoutParams dotLp = new LinearLayout.LayoutParams(dotSize, dotSize);
            dotLp.setMarginEnd(Math.round(12 * density));
            dot.setLayoutParams(dotLp);
            GradientDrawable dotBg = new GradientDrawable();
            dotBg.setShape(GradientDrawable.OVAL);
            dotBg.setColor(tag.getColorInt());
            dot.setBackground(dotBg);
            row.addView(dot);

            TextView tvName = new TextView(ctx);
            tvName.setText(tag.getName());
            tvName.setTextAppearance(R.style.TextAppearance_Otter_BodyMd);
            tvName.setTextColor(textColor);
            tvName.setLayoutParams(new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            row.addView(tvName);

            CheckBox cb = new CheckBox(ctx);
            cb.setButtonTintList(accentCheckTint);
            cb.setChecked(initiallyChecked);
            cb.setOnCheckedChangeListener((buttonView, isChecked) -> {
                if (isChecked) {
                    workingSelection.add(tag.getTagId());
                } else {
                    workingSelection.remove(tag.getTagId());
                }
                row.setBackgroundResource(isChecked
                        ? R.drawable.bg_otter_active_box
                        : R.drawable.bg_otter_flat_inner_box);
                syncAllIndicator.run();
            });
            tagCheckBoxes.add(cb);
            row.addView(cb);

            row.setOnClickListener(v -> cb.toggle());
            containerTags.addView(row);
        }

        syncAllIndicator.run();

        btnManage.setOnClickListener(v -> {
            dialog.dismiss();
            showManageTagsDialog(null);
        });
        btnReset.setOnClickListener(v -> {
            viewModel.clearTagFilter();
            dialog.dismiss();
        });
        btnApply.setOnClickListener(v -> {
            viewModel.setSelectedFilterTagIds(workingSelection);
            dialog.dismiss();
        });

        dialog.show();
    }

    // ── Dialog Quản lý nhãn (Tạo / Sửa / Xóa) ────────────────────────────────

    private void showManageTagsDialog(@Nullable List<ChatEntity> returnToAssignTargets) {
        if (!isAdded() || binding == null) {
            return;
        }
        Context ctx = requireContext();
        float density = ctx.getResources().getDisplayMetrics().density;
        @ColorInt int textColor = MaterialColors.getColor(
                binding.getRoot(), com.google.android.material.R.attr.colorOnSurface);
        @ColorInt int iconTint = MaterialColors.getColor(
                binding.getRoot(), com.google.android.material.R.attr.colorOnSurfaceVariant);
        @ColorInt int errorColor = MaterialColors.getColor(
                binding.getRoot(), androidx.appcompat.R.attr.colorError);

        ScrollView scroll = new ScrollView(ctx);
        LinearLayout listLayout = new LinearLayout(ctx);
        listLayout.setOrientation(LinearLayout.VERTICAL);
        listLayout.setPadding(
                Math.round(20 * density),
                Math.round(8 * density),
                Math.round(12 * density),
                Math.round(8 * density)
        );
        scroll.addView(listLayout);

        AlertDialog dialog = new MaterialAlertDialogBuilder(ctx)
                .setTitle(R.string.chat_tag_manage)
                .setView(scroll)
                .setPositiveButton(R.string.chat_tag_create_new, (d, w) ->
                        showEditTagDialog(null, returnToAssignTargets))
                .setNegativeButton(R.string.common_cancel, (d, w) -> {
                    if (returnToAssignTargets != null && !returnToAssignTargets.isEmpty()) {
                        showAssignTagsChipDialog(returnToAssignTargets);
                    }
                })
                .create();

        if (latestTags.isEmpty()) {
            TextView empty = new TextView(ctx);
            empty.setText(R.string.chat_tag_empty_manage);
            empty.setTextColor(iconTint);
            empty.setPadding(0, Math.round(12 * density), 0, Math.round(12 * density));
            listLayout.addView(empty);
        } else {
            for (ChatTagEntity tag : latestTags) {
                LinearLayout row = new LinearLayout(ctx);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(0, Math.round(6 * density), 0, Math.round(6 * density));

                View dot = new View(ctx);
                int dotSize = Math.round(16 * density);
                LinearLayout.LayoutParams dotLp = new LinearLayout.LayoutParams(dotSize, dotSize);
                dotLp.setMarginEnd(Math.round(12 * density));
                dot.setLayoutParams(dotLp);
                GradientDrawable dotBg = new GradientDrawable();
                dotBg.setShape(GradientDrawable.OVAL);
                dotBg.setColor(tag.getColorInt());
                dot.setBackground(dotBg);
                row.addView(dot);

                TextView tvName = new TextView(ctx);
                tvName.setText(tag.getName());
                tvName.setTextColor(textColor);
                tvName.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f);
                tvName.setLayoutParams(new LinearLayout.LayoutParams(
                        0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                row.addView(tvName);

                ImageButton btnEdit = new ImageButton(ctx);
                btnEdit.setImageResource(R.drawable.ic_edit);
                btnEdit.setImageTintList(ColorStateList.valueOf(iconTint));
                btnEdit.setBackground(null);
                btnEdit.setPadding(Math.round(8 * density), Math.round(8 * density),
                        Math.round(8 * density), Math.round(8 * density));
                btnEdit.setContentDescription(getString(R.string.chat_tag_edit_title));
                btnEdit.setOnClickListener(v -> {
                    dialog.dismiss();
                    showEditTagDialog(tag, returnToAssignTargets);
                });
                row.addView(btnEdit);

                ImageButton btnDelete = new ImageButton(ctx);
                btnDelete.setImageResource(R.drawable.ic_delete_outline);
                btnDelete.setImageTintList(ColorStateList.valueOf(errorColor));
                btnDelete.setBackground(null);
                btnDelete.setPadding(Math.round(8 * density), Math.round(8 * density),
                        Math.round(8 * density), Math.round(8 * density));
                btnDelete.setContentDescription(getString(R.string.chat_tag_delete_title));
                btnDelete.setOnClickListener(v -> {
                    dialog.dismiss();
                    confirmDeleteTag(tag, returnToAssignTargets);
                });
                row.addView(btnDelete);

                listLayout.addView(row);
            }
        }

        dialog.show();
    }

    private void showEditTagDialog(@Nullable ChatTagEntity editingTag,
                                   @Nullable List<ChatEntity> returnToAssignTargets) {
        if (!isAdded()) {
            return;
        }
        Context ctx = requireContext();
        View dialogView = getLayoutInflater().inflate(R.layout.dialog_edit_tag, null);
        EditText etTagName = dialogView.findViewById(R.id.et_tag_name);
        LinearLayout swatchContainer = dialogView.findViewById(R.id.container_color_swatches);

        final int[] selectedColor = {
                editingTag != null ? editingTag.getColorInt() : ChatTagRepository.TAG_COLOR_PALETTE[0]
        };
        if (editingTag != null) {
            etTagName.setText(editingTag.getName());
            etTagName.setSelection(editingTag.getName().length());
        }

        float density = ctx.getResources().getDisplayMetrics().density;
        List<ImageView> checkIcons = new ArrayList<>();

        for (int color : ChatTagRepository.TAG_COLOR_PALETTE) {
            FrameLayout swatch = new FrameLayout(ctx);
            int size = Math.round(30 * density);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(size, size);
            lp.setMarginEnd(Math.round(8 * density));
            swatch.setLayoutParams(lp);

            GradientDrawable circle = new GradientDrawable();
            circle.setShape(GradientDrawable.OVAL);
            circle.setColor(color);
            swatch.setBackground(circle);

            ImageView check = new ImageView(ctx);
            check.setImageResource(R.drawable.ic_check);
            check.setImageTintList(ColorStateList.valueOf(Color.WHITE));
            int checkSize = Math.round(16 * density);
            FrameLayout.LayoutParams checkLp = new FrameLayout.LayoutParams(checkSize, checkSize, Gravity.CENTER);
            check.setLayoutParams(checkLp);
            check.setVisibility(color == selectedColor[0] ? View.VISIBLE : View.INVISIBLE);
            swatch.addView(check);
            checkIcons.add(check);

            swatch.setOnClickListener(v -> {
                selectedColor[0] = color;
                for (int i = 0; i < ChatTagRepository.TAG_COLOR_PALETTE.length; i++) {
                    checkIcons.get(i).setVisibility(
                            ChatTagRepository.TAG_COLOR_PALETTE[i] == color ? View.VISIBLE : View.INVISIBLE
                    );
                }
            });
            swatchContainer.addView(swatch);
        }

        new MaterialAlertDialogBuilder(ctx)
                .setTitle(editingTag != null ? R.string.chat_tag_edit_title : R.string.chat_tag_create_new)
                .setView(dialogView)
                .setNegativeButton(R.string.common_cancel, null)
                .setPositiveButton(R.string.action_save, (d, w) -> {
                    String name = etTagName.getText() != null ? etTagName.getText().toString().trim() : "";
                    if (TextUtils.isEmpty(name)) {
                        return;
                    }
                    if (editingTag != null) {
                        viewModel.updateTag(editingTag, name, selectedColor[0]);
                    } else {
                        viewModel.createTag(name, selectedColor[0]);
                    }
                    if (returnToAssignTargets != null && !returnToAssignTargets.isEmpty() && binding != null) {
                        binding.getRoot().postDelayed(() -> {
                            if (isAdded()) {
                                showAssignTagsChipDialog(returnToAssignTargets);
                            }
                        }, 150);
                    }
                })
                .show();
    }

    private void confirmDeleteTag(@NonNull ChatTagEntity tag,
                                  @Nullable List<ChatEntity> returnToAssignTargets) {
        if (!isAdded()) {
            return;
        }
        new MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.chat_tag_delete_title)
                .setMessage(getString(R.string.chat_tag_delete_confirm, tag.getName()))
                .setNegativeButton(R.string.common_cancel, null)
                .setPositiveButton(R.string.chat_tag_delete_action, (d, w) -> {
                    viewModel.deleteTag(tag.getTagId());
                    if (returnToAssignTargets != null && !returnToAssignTargets.isEmpty() && binding != null) {
                        binding.getRoot().postDelayed(() -> {
                            if (isAdded()) {
                                showAssignTagsChipDialog(returnToAssignTargets);
                            }
                        }, 150);
                    }
                })
                .show();
    }

    // ── Lifecycle & ChatListAdapter.OnChatActionListener ─────────────────────

    @Override
    public void onStart() {
        super.onStart();
        if (viewModel != null) {
            viewModel.startPresenceObservation();
            viewModel.startTagSync();
        }
    }

    @Override
    public void onResume() {
        super.onResume();
        if (viewModel != null) {
            viewModel.unmuteExpiredChatsNow();
        }
    }

    @Override
    public void onStop() {
        super.onStop();
        dismissRowMenuPopup();
        if (viewModel != null) {
            viewModel.stopPresenceObservation();
            viewModel.stopTagSync();
        }
    }

    @Override
    public void onChatClick(@NonNull ChatEntity chat) {
        if (chatSelectedListener != null) {
            chatSelectedListener.onChatSelected(chat);
        }
    }

    @Override
    public void onChatMoreClick(@NonNull ChatEntity chat, @NonNull View anchorView) {
        showChatItemDropdown(chat, anchorView);
    }

    @Override
    public void onChatToggleSelect(@NonNull ChatEntity chat) {
        if (!isMultiSelectMode) {
            return;
        }
        String id = chat.getChatId();
        if (selectedChatIds.contains(id)) {
            selectedChatIds.remove(id);
        } else {
            selectedChatIds.add(id);
        }
        updateMultiSelectBarUi();
        if (adapter != null) {
            adapter.setSelectionState(true, selectedChatIds);
        }
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        dismissRowMenuPopup();
        if (viewModel != null) {
            viewModel.stopPresenceObservation();
            viewModel.stopTagSync();
        }
        binding = null;
    }
}
