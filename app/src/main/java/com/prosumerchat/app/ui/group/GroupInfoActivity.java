package com.prosumerchat.app.ui.group;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.LinearLayout;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.PickVisualMediaRequest;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.lifecycle.ViewModelProvider;
import androidx.recyclerview.widget.LinearLayoutManager;

import com.bumptech.glide.Glide;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.snackbar.Snackbar;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;
import com.prosumerchat.app.R;
import com.prosumerchat.app.ui.sharedmedia.SharedMediaActivity;
import com.prosumerchat.app.data.local.room.ChatMemberEntity;
import com.prosumerchat.app.data.local.room.FriendEntity;
import com.prosumerchat.app.data.remote.firebase.GroupRbacPolicy;
import com.prosumerchat.app.databinding.ActivityGroupInfoBinding;
import com.prosumerchat.app.viewmodel.GroupInfoViewModel;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * GroupInfoActivity — Màn hình Quản trị nhóm chat & phân quyền RBAC 3 cấp (FR-04.01, FR-04.02).
 */
public class GroupInfoActivity extends AppCompatActivity {

    public static final String EXTRA_CHAT_ID = "extra_chat_id";

    private ActivityGroupInfoBinding binding;
    private GroupInfoViewModel viewModel;
    private GroupMemberAdapter memberAdapter;

    private String chatId;
    private String currentTitle = "";
    private String currentUserRole = ChatMemberEntity.ROLE_MEMBER;
    private List<ChatMemberEntity> currentMembers = Collections.emptyList();
    private List<FriendEntity> acceptedFriends = Collections.emptyList();
    private boolean updatingAnnouncementSwitch = false;
    private boolean updatingSecureSwitch = false;
    private boolean updatingNoForwardSwitch = false;
    private boolean updatingAdminOnlyTasksSwitch = false;

    private final ActivityResultLauncher<Intent> cropGroupAvatarLauncher =
            registerForActivityResult(
                    new ActivityResultContracts.StartActivityForResult(),
                    result -> {
                        if (result.getResultCode() == RESULT_OK && result.getData() != null && viewModel != null) {
                            android.net.Uri cropped = result.getData().getParcelableExtra(
                                    com.prosumerchat.app.ui.avatar.AvatarCropActivity.EXTRA_CROPPED_URI);
                            if (cropped != null) {
                                viewModel.updateGroupAvatar(cropped);
                            }
                        }
                    }
            );

    private final ActivityResultLauncher<PickVisualMediaRequest> pickGroupAvatarLauncher =
            registerForActivityResult(
                    new ActivityResultContracts.PickVisualMedia(),
                    uri -> {
                        if (uri != null) {
                            cropGroupAvatarLauncher.launch(
                                    com.prosumerchat.app.ui.avatar.AvatarCropActivity.createCropIntent(this, uri));
                        }
                    }
            );

    @NonNull
    public static Intent createIntent(@NonNull Context context, @NonNull String chatId) {
        Intent intent = new Intent(context, GroupInfoActivity.class);
        intent.putExtra(EXTRA_CHAT_ID, chatId);
        return intent;
    }

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        binding = ActivityGroupInfoBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        chatId = getIntent().getStringExtra(EXTRA_CHAT_ID);
        if (chatId == null || chatId.trim().isEmpty()) {
            finish();
            return;
        }
        chatId = chatId.trim();

        viewModel = new ViewModelProvider(this).get(GroupInfoViewModel.class);

        ViewCompat.setOnApplyWindowInsetsListener(binding.rootGroupInfo, (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            binding.appBarGroupInfo.setPadding(
                    binding.appBarGroupInfo.getPaddingLeft(),
                    systemBars.top,
                    binding.appBarGroupInfo.getPaddingRight(),
                    binding.appBarGroupInfo.getPaddingBottom()
            );
            v.setPadding(systemBars.left, 0, systemBars.right, systemBars.bottom);
            return insets;
        });

        binding.toolbarGroupInfo.setNavigationOnClickListener(
                v -> getOnBackPressedDispatcher().onBackPressed()
        );

        memberAdapter = new GroupMemberAdapter(new GroupMemberAdapter.OnMemberActionListener() {
            @Override
            public void onToggleModerator(@NonNull ChatMemberEntity member) {
                viewModel.toggleModerator(member);
            }

            @Override
            public void onTransferOwnership(@NonNull ChatMemberEntity member) {
                confirmTransferOwnership(member);
            }

            @Override
            public void onRemoveMember(@NonNull ChatMemberEntity member) {
                confirmRemoveMember(member);
            }
        });
        binding.rvGroupMembers.setLayoutManager(new LinearLayoutManager(this));
        binding.rvGroupMembers.setAdapter(memberAdapter);

        setupActions();
        observeViewModel();
        viewModel.init(chatId);
    }

    private void setupActions() {
        binding.btnRenameGroup.setOnClickListener(v -> showRenameDialog());
        binding.btnChangeGroupAvatar.setOnClickListener(v -> pickGroupAvatarLauncher.launch(
                new PickVisualMediaRequest.Builder()
                        .setMediaType(ActivityResultContracts.PickVisualMedia.ImageOnly.INSTANCE)
                        .build()
        ));
        binding.btnAddMembers.setOnClickListener(v -> showAddMembersDialog());
        binding.btnSharedMedia.setOnClickListener(v -> startActivity(
                new Intent(this, SharedMediaActivity.class)
                        .putExtra(SharedMediaActivity.EXTRA_CHAT_ID, chatId)));
        binding.btnAuditLog.setOnClickListener(v -> startActivity(GroupAuditLogActivity.createIntent(this, chatId)));
        binding.switchAnnouncementMode.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (!updatingAnnouncementSwitch && buttonView.isPressed()) {
                viewModel.setAnnouncementOnly(isChecked);
            }
        });
        binding.switchGroupSecureMode.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (!updatingSecureSwitch && buttonView.isPressed()) {
                if (isChecked) {
                    com.prosumerchat.app.security.AppLockManager.getInstance().markSecureChatUnlocked(chatId);
                }
                viewModel.setGroupSecureMode(isChecked);
            }
        });
        binding.switchGroupNoForward.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (!updatingNoForwardSwitch && buttonView.isPressed()) {
                viewModel.setGroupNoForward(isChecked);
            }
        });
        binding.switchGroupAdminOnlyTasks.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (!updatingAdminOnlyTasksSwitch && buttonView.isPressed()) {
                viewModel.setGroupAdminOnlyTasks(isChecked);
            }
        });
        binding.btnLeaveGroup.setOnClickListener(v -> confirmLeaveOrDisband());
        binding.btnDisbandGroup.setOnClickListener(v -> confirmDisbandByOwner());
    }

    private void observeViewModel() {
        viewModel.isLoading().observe(this, loading ->
                binding.progressGroupInfo.setVisibility(Boolean.TRUE.equals(loading) ? View.VISIBLE : View.GONE)
        );

        viewModel.getChatInfo().observe(this, chat -> {
            if (chat == null) {
                return;
            }
            currentTitle = chat.getTitle() != null ? chat.getTitle() : chat.getChatId();
            binding.tvGroupTitle.setText(currentTitle);
            if (chat.getAvatarUrl() != null && !chat.getAvatarUrl().trim().isEmpty()) {
                Glide.with(this)
                        .load(chat.getAvatarUrl())
                        .placeholder(R.drawable.ic_person_placeholder)
                        .error(R.drawable.ic_person_placeholder)
                        .circleCrop()
                        .into(binding.ivGroupInfoAvatar);
            } else {
                Glide.with(this).clear(binding.ivGroupInfoAvatar);
                binding.ivGroupInfoAvatar.setImageResource(R.drawable.ic_person_placeholder);
            }
            updatingAnnouncementSwitch = true;
            binding.switchAnnouncementMode.setChecked(chat.isAnnouncementOnly());
            updatingAnnouncementSwitch = false;
            updatingSecureSwitch = true;
            binding.switchGroupSecureMode.setChecked(chat.isSecureMode());
            updatingSecureSwitch = false;
            updatingNoForwardSwitch = true;
            binding.switchGroupNoForward.setChecked(chat.isNoForward());
            updatingNoForwardSwitch = false;
            updatingAdminOnlyTasksSwitch = true;
            binding.switchGroupAdminOnlyTasks.setChecked(chat.isAdminOnlyTasks());
            updatingAdminOnlyTasksSwitch = false;
        });

        viewModel.getMembers().observe(this, members -> {
            currentMembers = members != null ? members : Collections.emptyList();
            memberAdapter.submitList(currentMembers);
            renderSummaryAndControls();
        });

        viewModel.getCurrentUserRole().observe(this, role -> {
            currentUserRole = GroupRbacPolicy.normalizeRole(role);
            memberAdapter.setActorContext(viewModel.getCurrentUserId(), currentUserRole);
            renderSummaryAndControls();
        });

        viewModel.getAcceptedFriends().observe(this, friends ->
                acceptedFriends = friends != null ? friends : Collections.emptyList()
        );

        viewModel.getFeedbackMessage().observe(this, msg -> {
            if (msg != null) {
                Snackbar.make(binding.rootGroupInfo, msg.resolve(this), Snackbar.LENGTH_SHORT).show();
                viewModel.consumeFeedback();
            }
        });

        viewModel.getLeftGroupEvent().observe(this, left -> {
            if (Boolean.TRUE.equals(left)) {
                finish();
            }
        });
    }

    private void renderSummaryAndControls() {
        String roleText;
        if (ChatMemberEntity.ROLE_OWNER.equals(currentUserRole)) {
            roleText = getString(R.string.group_role_owner);
        } else if (ChatMemberEntity.ROLE_MODERATOR.equals(currentUserRole)) {
            roleText = getString(R.string.group_role_moderator);
        } else {
            roleText = getString(R.string.group_role_member);
        }

        binding.tvGroupRoleSummary.setText(
                getString(R.string.group_summary_format, currentMembers.size(), roleText)
        );
        binding.tvMembersHeader.setText(
                getString(R.string.group_members_count_header, currentMembers.size())
        );

        boolean canEdit = GroupRbacPolicy.canEditGroupInfo(currentUserRole);
        binding.btnRenameGroup.setVisibility(canEdit ? View.VISIBLE : View.GONE);
        binding.btnChangeGroupAvatar.setVisibility(canEdit ? View.VISIBLE : View.GONE);
        binding.btnAddMembers.setVisibility(
                GroupRbacPolicy.canAddMembers(currentUserRole) ? View.VISIBLE : View.GONE
        );
        binding.btnAuditLog.setVisibility(
                GroupRbacPolicy.canViewAuditLog(currentUserRole) ? View.VISIBLE : View.GONE
        );
        binding.switchAnnouncementMode.setEnabled(
                GroupRbacPolicy.canToggleAnnouncementMode(currentUserRole)
        );
        binding.switchGroupSecureMode.setEnabled(
                GroupRbacPolicy.canToggleSecureGroup(currentUserRole)
        );
        binding.switchGroupNoForward.setEnabled(
                GroupRbacPolicy.canToggleNoForward(currentUserRole)
        );
        binding.switchGroupAdminOnlyTasks.setEnabled(
                GroupRbacPolicy.canToggleAdminOnlyTasks(currentUserRole)
        );

        boolean soleMemberDisband = GroupRbacPolicy.isOwner(currentUserRole) && currentMembers.size() <= 1;
        binding.btnLeaveGroup.setText(soleMemberDisband ? R.string.group_action_disband : R.string.group_action_leave);
        binding.btnDisbandGroup.setVisibility(
                GroupRbacPolicy.canDisbandGroup(currentUserRole) && currentMembers.size() > 1
                        ? View.VISIBLE
                        : View.GONE
        );
    }

    private void showRenameDialog() {
        int padH = (int) (20 * getResources().getDisplayMetrics().density);
        int padT = (int) (12 * getResources().getDisplayMetrics().density);
        LinearLayout container = new LinearLayout(this);
        container.setOrientation(LinearLayout.VERTICAL);
        container.setPadding(padH, padT, padH, 0);

        TextInputLayout til = new TextInputLayout(this);
        til.setHint(getString(R.string.group_hint_title));
        TextInputEditText et = new TextInputEditText(this);
        et.setSingleLine(true);
        et.setText(currentTitle);
        et.setSelection(currentTitle.length());
        til.addView(et);
        container.addView(til);

        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.group_action_rename)
                .setView(container)
                .setNegativeButton(R.string.common_cancel, null)
                .setPositiveButton(R.string.public_profile_action_save, (d, w) -> {
                    String title = et.getText() != null ? et.getText().toString() : "";
                    viewModel.updateGroupTitle(title);
                })
                .show();
    }

    private void showAddMembersDialog() {
        Set<String> existingUids = new HashSet<>();
        for (ChatMemberEntity m : currentMembers) {
            existingUids.add(m.getUserId());
        }
        List<FriendEntity> candidates = new ArrayList<>();
        for (FriendEntity f : acceptedFriends) {
            if (!existingUids.contains(f.getFriendUserId())) {
                candidates.add(f);
            }
        }
        if (candidates.isEmpty()) {
            Snackbar.make(binding.rootGroupInfo, R.string.group_no_friends_to_add, Snackbar.LENGTH_SHORT).show();
            return;
        }

        String[] names = new String[candidates.size()];
        boolean[] checked = new boolean[candidates.size()];
        for (int i = 0; i < candidates.size(); i++) {
            names[i] = candidates.get(i).getFriendDisplayName();
        }

        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.group_action_add_members)
                .setMultiChoiceItems(names, checked, (d, which, isChecked) -> checked[which] = isChecked)
                .setNegativeButton(R.string.common_cancel, null)
                .setPositiveButton(R.string.group_action_add_members, (d, w) -> {
                    List<String> selectedUids = new ArrayList<>();
                    for (int i = 0; i < checked.length; i++) {
                        if (checked[i]) {
                            selectedUids.add(candidates.get(i).getFriendUserId());
                        }
                    }
                    if (!selectedUids.isEmpty()) {
                        viewModel.addMembers(selectedUids);
                    }
                })
                .show();
    }

    private void confirmTransferOwnership(@NonNull ChatMemberEntity member) {
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.group_action_transfer_owner)
                .setMessage(getString(R.string.group_confirm_transfer_message, member.getDisplayName()))
                .setNegativeButton(R.string.common_cancel, null)
                .setPositiveButton(R.string.group_action_transfer_owner, (d, w) ->
                        viewModel.transferOwnership(member))
                .show();
    }

    private void confirmRemoveMember(@NonNull ChatMemberEntity member) {
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.group_action_remove_member)
                .setMessage(getString(R.string.group_confirm_remove_message, member.getDisplayName()))
                .setNegativeButton(R.string.common_cancel, null)
                .setPositiveButton(R.string.group_action_remove_member, (d, w) ->
                        viewModel.removeMember(member))
                .show();
    }

    private void confirmLeaveOrDisband() {
        boolean disband = GroupRbacPolicy.isOwner(currentUserRole) && currentMembers.size() <= 1;
        new MaterialAlertDialogBuilder(this)
                .setTitle(disband ? R.string.group_action_disband : R.string.group_action_leave)
                .setMessage(disband ? R.string.group_confirm_disband_message : R.string.group_confirm_leave_message)
                .setNegativeButton(R.string.common_cancel, null)
                .setPositiveButton(disband ? R.string.group_action_disband : R.string.group_action_leave,
                        (d, w) -> viewModel.leaveOrDisbandGroup())
                .show();
    }

    private void confirmDisbandByOwner() {
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.group_action_disband)
                .setMessage(R.string.group_confirm_disband_owner_message)
                .setNegativeButton(R.string.common_cancel, null)
                .setPositiveButton(R.string.group_action_disband, (d, w) -> viewModel.disbandGroup())
                .show();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        binding = null;
    }
}
