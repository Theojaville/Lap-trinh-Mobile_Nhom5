package com.prosumerchat.app.ui.friends;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.text.InputFilter;
import android.view.View;
import android.widget.LinearLayout;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.lifecycle.ViewModelProvider;
import androidx.recyclerview.widget.LinearLayoutManager;

import com.bumptech.glide.Glide;
import com.google.android.material.color.MaterialColors;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.snackbar.Snackbar;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;
import com.prosumerchat.app.R;
import com.prosumerchat.app.data.remote.firebase.MutualGroupItem;
import com.prosumerchat.app.data.remote.firebase.PresenceModel;
import com.prosumerchat.app.data.remote.firebase.PublicProfileModel;
import com.prosumerchat.app.data.remote.firebase.PublicProfilePolicy;
import com.prosumerchat.app.databinding.ActivityPublicProfileBinding;
import com.prosumerchat.app.ui.chat.ImageViewerActivity;
import com.prosumerchat.app.ui.main.MainActivity;
import com.prosumerchat.app.ui.sharedmedia.SharedMediaActivity;
import com.prosumerchat.app.util.PresenceUiFormatter;
import com.prosumerchat.app.viewmodel.PublicProfileViewModel;

import java.util.List;

/**
 * PublicProfileActivity — Màn hình Xem Hồ sơ người khác (FR-02.03):
 * - Avatar phóng to (bấm để xem toàn màn hình), Tên hiển thị / Biệt danh, @username, Bio,
 *   Trạng thái hoạt động (tuân theo quyền riêng tư FR-07.04).
 * - Điểm chung: Danh sách Nhóm chat chung (Mutual Groups) & lối tắt Shared Media (FR-05.04).
 * - Thao tác nhanh: Nhắn tin, Đặt biệt danh (/users/{myUid}/contacts/{targetUid}),
 *   Chặn (status = BLOCKED), Báo cáo (/reports).
 *
 * Phụ trách: Dev B (Friends & Search).
 */
public class PublicProfileActivity extends AppCompatActivity {

    public static final String EXTRA_TARGET_UID = "extra_target_uid";
    public static final String EXTRA_FALLBACK_DISPLAY_NAME = "extra_fallback_display_name";
    public static final String EXTRA_FALLBACK_AVATAR_URL = "extra_fallback_avatar_url";
    public static final String EXTRA_FALLBACK_BIO = "extra_fallback_bio";
    public static final String EXTRA_CHAT_ID = "extra_chat_id";

    private ActivityPublicProfileBinding binding;
    private PublicProfileViewModel viewModel;
    private MutualGroupAdapter mutualGroupAdapter;

    private String targetUid;
    @Nullable
    private String explicitChatId;
    @Nullable
    private PublicProfileModel latestProfile;
    @Nullable
    private PresenceModel latestPresence;
    @NonNull
    private String myLastSeenPrivacy = PublicProfileModel.PRIVACY_EVERYONE;

    @NonNull
    public static Intent createIntent(
            @NonNull Context context,
            @NonNull String targetUid,
            @Nullable String fallbackDisplayName,
            @Nullable String fallbackAvatarUrl,
            @Nullable String fallbackBio,
            @Nullable String chatId
    ) {
        Intent intent = new Intent(context, PublicProfileActivity.class);
        intent.putExtra(EXTRA_TARGET_UID, targetUid);
        if (fallbackDisplayName != null) {
            intent.putExtra(EXTRA_FALLBACK_DISPLAY_NAME, fallbackDisplayName);
        }
        if (fallbackAvatarUrl != null) {
            intent.putExtra(EXTRA_FALLBACK_AVATAR_URL, fallbackAvatarUrl);
        }
        if (fallbackBio != null) {
            intent.putExtra(EXTRA_FALLBACK_BIO, fallbackBio);
        }
        if (chatId != null) {
            intent.putExtra(EXTRA_CHAT_ID, chatId);
        }
        return intent;
    }

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        binding = ActivityPublicProfileBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        targetUid = getIntent().getStringExtra(EXTRA_TARGET_UID);
        if (targetUid == null || targetUid.trim().isEmpty()) {
            finish();
            return;
        }
        targetUid = targetUid.trim();
        explicitChatId = getIntent().getStringExtra(EXTRA_CHAT_ID);

        viewModel = new ViewModelProvider(this).get(PublicProfileViewModel.class);

        applyWindowInsets();
        setupToolbar();
        setupMutualGroupsRecycler();
        setupActions();
        observeViewModel();

        viewModel.loadProfile(
                targetUid,
                getIntent().getStringExtra(EXTRA_FALLBACK_DISPLAY_NAME),
                getIntent().getStringExtra(EXTRA_FALLBACK_AVATAR_URL),
                getIntent().getStringExtra(EXTRA_FALLBACK_BIO)
        );
    }

    private void applyWindowInsets() {
        ViewCompat.setOnApplyWindowInsetsListener(binding.rootPublicProfile, (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            binding.appBarPublicProfile.setPadding(
                    binding.appBarPublicProfile.getPaddingLeft(),
                    systemBars.top,
                    binding.appBarPublicProfile.getPaddingRight(),
                    binding.appBarPublicProfile.getPaddingBottom()
            );
            v.setPadding(systemBars.left, 0, systemBars.right, systemBars.bottom);
            return insets;
        });
    }

    private void setupToolbar() {
        binding.toolbarPublicProfile.setNavigationOnClickListener(
                v -> getOnBackPressedDispatcher().onBackPressed()
        );
    }

    private void setupMutualGroupsRecycler() {
        mutualGroupAdapter = new MutualGroupAdapter();
        binding.rvMutualGroups.setLayoutManager(new LinearLayoutManager(this));
        binding.rvMutualGroups.setAdapter(mutualGroupAdapter);
    }

    private void setupActions() {
        // Phóng to Avatar khi bấm vào ảnh đại diện (tuân theo quyền riêng tư FR-07.04)
        binding.ivProfileAvatar.setOnClickListener(v -> openAvatarFullScreen());

        // Hành động chính thích ứng theo trạng thái quan hệ (Nhắn tin / Kết bạn / Chấp nhận / Hủy lời mời)
        binding.btnProfileMessage.setOnClickListener(v -> handlePrimaryRelationAction());

        // Đặt biệt danh (Nickname)
        binding.btnProfileNickname.setOnClickListener(v -> showNicknameDialog());

        // Lối tắt Kho tệp chia sẻ chung (Shared Media — Dev D)
        binding.cardSharedMedia.setOnClickListener(v -> openSharedMedia());

        // Chặn người dùng
        binding.btnProfileBlock.setOnClickListener(v -> confirmBlockUser());

        // Báo cáo người dùng
        binding.btnProfileReport.setOnClickListener(v -> showReportDialog());
    }

    private void observeViewModel() {
        viewModel.getLoading().observe(this, loading -> {
            boolean isLoading = Boolean.TRUE.equals(loading);
            binding.progressPublicProfile.setVisibility(isLoading ? View.VISIBLE : View.GONE);
            if (latestProfile != null) {
                renderPrimaryActionButton(latestProfile, isLoading);
            }
        });

        viewModel.getProfile().observe(this, profile -> {
            if (profile == null) {
                return;
            }
            latestProfile = profile;
            renderProfile(profile);
            renderPresence(profile, latestPresence);
        });

        viewModel.getPresence().observe(this, presence -> {
            latestPresence = presence;
            if (latestProfile != null) {
                renderPresence(latestProfile, presence);
            }
        });

        viewModel.getCurrentUserLastSeenPrivacy().observe(this, level -> {
            myLastSeenPrivacy = PublicProfilePolicy.normalizePrivacyLevel(level);
            if (latestProfile != null) {
                renderPresence(latestProfile, latestPresence);
            }
        });

        viewModel.getOpenChatEvent().observe(this, chat -> {
            if (chat != null) {
                viewModel.consumeOpenChatEvent();
                startActivity(MainActivity.createOpenChatIntent(
                        this,
                        chat.getChatId(),
                        chat.getTitle()
                ));
            }
        });

        viewModel.getFeedbackMessage().observe(this, message -> {
            if (message != null) {
                Snackbar.make(binding.getRoot(), message.resolve(this), Snackbar.LENGTH_SHORT).show();
                viewModel.clearFeedbackMessage();
            }
        });

        viewModel.getBlockedEvent().observe(this, blocked -> {
            if (Boolean.TRUE.equals(blocked)) {
                binding.btnProfileBlock.setEnabled(false);
                binding.btnProfileMessage.setEnabled(false);
            }
        });
    }

    private void renderProfile(@NonNull PublicProfileModel profile) {
        // Tên chính (ưu tiên biệt danh) + tên gốc phụ
        String primaryTitle = PublicProfilePolicy.resolvePrimaryTitle(
                profile.getDisplayName(),
                profile.getNickname(),
                profile.getUsername(),
                profile.getUid()
        );
        binding.tvProfilePrimaryName.setText(primaryTitle);

        if (PublicProfilePolicy.shouldShowOriginalNameSubtitle(profile.getDisplayName(), profile.getNickname())) {
            binding.tvProfileOriginalName.setText(
                    getString(R.string.public_profile_original_name, profile.getDisplayName())
            );
            binding.tvProfileOriginalName.setVisibility(View.VISIBLE);
        } else {
            binding.tvProfileOriginalName.setVisibility(View.GONE);
        }

        // @username
        if (profile.getUsername() != null && !profile.getUsername().trim().isEmpty()) {
            String rawUsername = profile.getUsername().trim();
            binding.tvProfileUsername.setText(rawUsername.startsWith("@") ? rawUsername : ("@" + rawUsername));
            binding.tvProfileUsername.setVisibility(View.VISIBLE);
        } else {
            binding.tvProfileUsername.setVisibility(View.GONE);
        }

        // Bio
        if (profile.getBio() != null && !profile.getBio().trim().isEmpty()) {
            binding.tvProfileBio.setText(profile.getBio().trim());
            binding.tvProfileBio.setVisibility(View.VISIBLE);
        } else {
            binding.tvProfileBio.setVisibility(View.GONE);
        }

        // Avatar (tuân theo quyền riêng tư FR-07.04)
        boolean canShowAvatar = PublicProfilePolicy.canViewByPrivacy(
                profile.getAvatarVisibility(),
                profile.isFriend()
        );
        if (canShowAvatar && profile.getAvatarUrl() != null && !profile.getAvatarUrl().trim().isEmpty()) {
            Glide.with(this)
                    .load(profile.getAvatarUrl())
                    .placeholder(R.drawable.ic_person_placeholder)
                    .error(R.drawable.ic_person_placeholder)
                    .circleCrop()
                    .into(binding.ivProfileAvatar);
        } else {
            Glide.with(this).clear(binding.ivProfileAvatar);
            binding.ivProfileAvatar.setImageResource(R.drawable.ic_person_placeholder);
        }

        // Nhóm chat chung
        List<MutualGroupItem> groups = profile.getMutualGroups();
        binding.tvMutualGroupsHeader.setText(
                getString(R.string.public_profile_mutual_groups_count, groups.size())
        );
        if (groups.isEmpty()) {
            binding.rvMutualGroups.setVisibility(View.GONE);
            binding.tvMutualGroupsEmpty.setVisibility(View.VISIBLE);
        } else {
            binding.tvMutualGroupsEmpty.setVisibility(View.GONE);
            binding.rvMutualGroups.setVisibility(View.VISIBLE);
            mutualGroupAdapter.submitList(groups);
        }

        // Trạng thái quan hệ & nút hành động chính
        boolean isLoading = Boolean.TRUE.equals(viewModel.getLoading().getValue());
        binding.btnProfileBlock.setEnabled(!profile.isBlocked());
        renderPrimaryActionButton(profile, isLoading);
    }

    private void renderPrimaryActionButton(@NonNull PublicProfileModel profile, boolean isLoading) {
        String relation = profile.getRelationStatus();
        if (PublicProfileModel.RELATION_ACCEPTED.equals(relation)) {
            binding.btnProfileMessage.setText(R.string.public_profile_action_message);
            binding.btnProfileMessage.setIconResource(R.drawable.ic_chat_bubble);
            binding.btnProfileMessage.setEnabled(!isLoading);
        } else if (PublicProfileModel.RELATION_PENDING_IN.equals(relation)) {
            binding.btnProfileMessage.setText(R.string.friends_action_accept);
            binding.btnProfileMessage.setIconResource(R.drawable.ic_person_add);
            binding.btnProfileMessage.setEnabled(!isLoading);
        } else if (PublicProfileModel.RELATION_PENDING_OUT.equals(relation)) {
            binding.btnProfileMessage.setText(R.string.friends_action_cancel_request);
            binding.btnProfileMessage.setIcon(null);
            binding.btnProfileMessage.setEnabled(!isLoading);
        } else if (PublicProfileModel.RELATION_BLOCKED.equals(relation)) {
            binding.btnProfileMessage.setText(R.string.friends_status_blocked);
            binding.btnProfileMessage.setIcon(null);
            binding.btnProfileMessage.setEnabled(false);
        } else {
            binding.btnProfileMessage.setText(R.string.friends_action_add);
            binding.btnProfileMessage.setIconResource(R.drawable.ic_person_add);
            binding.btnProfileMessage.setEnabled(!isLoading);
        }
    }

    private void handlePrimaryRelationAction() {
        if (latestProfile == null) {
            return;
        }
        String relation = latestProfile.getRelationStatus();
        if (PublicProfileModel.RELATION_BLOCKED.equals(relation)) {
            Snackbar.make(binding.getRoot(), R.string.friends_error_user_blocked, Snackbar.LENGTH_SHORT).show();
            return;
        }
        if (PublicProfileModel.RELATION_ACCEPTED.equals(relation)) {
            viewModel.openDirectChat();
            return;
        }
        if (PublicProfileModel.RELATION_PENDING_IN.equals(relation)) {
            viewModel.acceptFriendRequest();
            return;
        }
        if (PublicProfileModel.RELATION_PENDING_OUT.equals(relation)) {
            viewModel.cancelFriendRequest();
            return;
        }
        viewModel.sendFriendRequest();
    }

    private void renderPresence(@NonNull PublicProfileModel profile, @Nullable PresenceModel presence) {
        boolean canShowPresence = !profile.isBlocked()
                && PublicProfilePolicy.canViewPresence(
                        myLastSeenPrivacy,
                        profile.getLastSeenVisibility(),
                        profile.isFriend()
                );

        if (!canShowPresence || presence == null) {
            binding.viewProfileOnlineDot.setVisibility(View.GONE);
            binding.tvProfilePresence.setVisibility(View.GONE);
            return;
        }

        String formatted = PresenceUiFormatter.formatPresenceText(this, presence);
        if (presence.isOnline()) {
            binding.viewProfileOnlineDot.setVisibility(View.VISIBLE);
            binding.tvProfilePresence.setText(formatted);
            binding.tvProfilePresence.setTextColor(ContextCompat.getColor(this, R.color.status_online));
            binding.tvProfilePresence.setVisibility(View.VISIBLE);
        } else {
            binding.viewProfileOnlineDot.setVisibility(View.GONE);
            if (formatted != null) {
                binding.tvProfilePresence.setText(formatted);
                binding.tvProfilePresence.setTextColor(
                        MaterialColors.getColor(binding.tvProfilePresence, com.google.android.material.R.attr.colorOnSurfaceVariant)
                );
                binding.tvProfilePresence.setVisibility(View.VISIBLE);
            } else {
                binding.tvProfilePresence.setVisibility(View.GONE);
            }
        }
    }

    private void openAvatarFullScreen() {
        if (latestProfile == null) {
            return;
        }
        boolean canShowAvatar = PublicProfilePolicy.canViewByPrivacy(
                latestProfile.getAvatarVisibility(),
                latestProfile.isFriend()
        );
        if (!canShowAvatar || latestProfile.getAvatarUrl() == null || latestProfile.getAvatarUrl().trim().isEmpty()) {
            return;
        }
        Intent intent = new Intent(this, ImageViewerActivity.class);
        intent.putExtra(ImageViewerActivity.EXTRA_MEDIA_URL, latestProfile.getAvatarUrl().trim());
        startActivity(intent);
    }

    private void openSharedMedia() {
        String chatId = explicitChatId;
        if (chatId == null || chatId.trim().isEmpty()) {
            String myUid = viewModel.getCurrentUserId();
            if (myUid != null && !myUid.isEmpty()) {
                chatId = PublicProfilePolicy.buildDirectChatId(myUid, targetUid);
            }
        }
        Intent intent = new Intent(this, SharedMediaActivity.class);
        if (chatId != null && !chatId.trim().isEmpty()) {
            intent.putExtra(SharedMediaActivity.EXTRA_CHAT_ID, chatId);
        }
        startActivity(intent);
    }

    private void showNicknameDialog() {
        String currentNickname = latestProfile != null && latestProfile.getNickname() != null
                ? latestProfile.getNickname()
                : "";

        int paddingHorizontal = (int) (20 * getResources().getDisplayMetrics().density);
        int paddingTop = (int) (12 * getResources().getDisplayMetrics().density);

        LinearLayout container = new LinearLayout(this);
        container.setOrientation(LinearLayout.VERTICAL);
        container.setPadding(paddingHorizontal, paddingTop, paddingHorizontal, 0);

        TextInputLayout inputLayout = new TextInputLayout(this);
        inputLayout.setHint(getString(R.string.public_profile_nickname_hint));
        TextInputEditText editText = new TextInputEditText(this);
        editText.setSingleLine(true);
        editText.setFilters(new InputFilter[]{new InputFilter.LengthFilter(PublicProfilePolicy.MAX_NICKNAME_LENGTH)});
        editText.setText(currentNickname);
        editText.setSelection(currentNickname.length());
        inputLayout.addView(editText);
        container.addView(inputLayout);

        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.public_profile_dialog_nickname_title)
                .setView(container)
                .setNegativeButton(R.string.common_cancel, null)
                .setNeutralButton(R.string.public_profile_action_clear_nickname, (dialog, which) ->
                        viewModel.saveNickname(""))
                .setPositiveButton(R.string.public_profile_action_save, (dialog, which) -> {
                    String entered = editText.getText() != null ? editText.getText().toString() : "";
                    viewModel.saveNickname(entered);
                })
                .show();
    }

    private void confirmBlockUser() {
        String name = latestProfile != null ? latestProfile.getDisplayName() : targetUid;
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.friends_confirm_block_title)
                .setMessage(getString(R.string.friends_confirm_block_message, name))
                .setNegativeButton(R.string.common_cancel, null)
                .setPositiveButton(R.string.friends_action_block, (dialog, which) -> viewModel.blockUser())
                .show();
    }

    private void showReportDialog() {
        final String[] reasons = new String[]{
                getString(R.string.public_profile_report_reason_spam),
                getString(R.string.public_profile_report_reason_harassment),
                getString(R.string.public_profile_report_reason_impersonation),
                getString(R.string.public_profile_report_reason_other)
        };
        final int[] selectedIndex = new int[]{0};

        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.public_profile_dialog_report_title)
                .setSingleChoiceItems(reasons, 0, (dialog, which) -> selectedIndex[0] = which)
                .setNegativeButton(R.string.common_cancel, null)
                .setPositiveButton(R.string.public_profile_action_submit_report, (dialog, which) ->
                        viewModel.reportUser(reasons[selectedIndex[0]], ""))
                .show();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        binding = null;
    }
}
