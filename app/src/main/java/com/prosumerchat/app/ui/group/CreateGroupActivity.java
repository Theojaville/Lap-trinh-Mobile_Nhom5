package com.prosumerchat.app.ui.group;

import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.widget.ImageView;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.PickVisualMediaRequest;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.lifecycle.ViewModelProvider;
import androidx.recyclerview.widget.LinearLayoutManager;

import com.bumptech.glide.Glide;
import com.google.android.material.snackbar.Snackbar;
import com.prosumerchat.app.R;
import com.prosumerchat.app.data.remote.firebase.GroupRbacPolicy;
import com.prosumerchat.app.databinding.ActivityCreateGroupBinding;
import com.prosumerchat.app.viewmodel.CreateGroupViewModel;

import java.util.Collections;

/**
 * CreateGroupActivity — Màn hình Tạo nhóm chat mới (FR-04.01).
 * Yêu cầu tên nhóm hợp lệ và chọn ít nhất 2 thành viên từ danh bạ bạn bè.
 */
public class CreateGroupActivity extends AppCompatActivity {

    public static final String EXTRA_CREATED_CHAT_ID = "extra_created_chat_id";
    public static final String EXTRA_CREATED_CHAT_TITLE = "extra_created_chat_title";

    private ActivityCreateGroupBinding binding;
    private CreateGroupViewModel viewModel;
    private SelectGroupMemberAdapter adapter;
    @Nullable
    private Uri selectedAvatarUri;

    private final ActivityResultLauncher<Intent> cropAvatarLauncher =
            registerForActivityResult(
                    new ActivityResultContracts.StartActivityForResult(),
                    result -> {
                        if (result.getResultCode() == RESULT_OK && result.getData() != null && binding != null) {
                            Uri cropped = result.getData().getParcelableExtra(
                                    com.prosumerchat.app.ui.avatar.AvatarCropActivity.EXTRA_CROPPED_URI);
                            if (cropped != null) {
                                selectedAvatarUri = cropped;
                                binding.ivGroupAvatar.setPadding(0, 0, 0, 0);
                                binding.ivGroupAvatar.setScaleType(ImageView.ScaleType.CENTER_CROP);
                                binding.ivGroupAvatar.setImageTintList(null);
                                Glide.with(this)
                                        .load(cropped)
                                        .placeholder(R.drawable.ic_person_placeholder)
                                        .circleCrop()
                                        .into(binding.ivGroupAvatar);
                            }
                        }
                    }
            );

    private final ActivityResultLauncher<PickVisualMediaRequest> pickAvatarLauncher =
            registerForActivityResult(
                    new ActivityResultContracts.PickVisualMedia(),
                    uri -> {
                        if (uri != null) {
                            cropAvatarLauncher.launch(
                                    com.prosumerchat.app.ui.avatar.AvatarCropActivity.createCropIntent(this, uri));
                        }
                    }
            );

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        binding = ActivityCreateGroupBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        viewModel = new ViewModelProvider(this).get(CreateGroupViewModel.class);

        ViewCompat.setOnApplyWindowInsetsListener(binding.rootCreateGroup, (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom);
            return insets;
        });

        binding.btnCreateGroupBack.setOnClickListener(
                v -> getOnBackPressedDispatcher().onBackPressed()
        );

        adapter = new SelectGroupMemberAdapter(count -> {
            binding.tvSelectedCount.setText(getString(R.string.group_selected_count, count));
            updateCreateButtonState(count >= GroupRbacPolicy.MIN_OTHER_MEMBERS_FOR_CREATE);
        });
        binding.rvSelectMembers.setLayoutManager(new LinearLayoutManager(this));
        binding.rvSelectMembers.setAdapter(adapter);
        updateCreateButtonState(false);

        View.OnClickListener pickAvatarClick = v -> pickAvatarLauncher.launch(
                new PickVisualMediaRequest.Builder()
                        .setMediaType(ActivityResultContracts.PickVisualMedia.ImageOnly.INSTANCE)
                        .build()
        );
        binding.ivGroupAvatar.setOnClickListener(pickAvatarClick);
        binding.btnPickGroupAvatar.setOnClickListener(pickAvatarClick);

        binding.btnCreateGroup.setOnClickListener(v -> {
            String title = binding.etGroupTitle.getText() != null
                    ? binding.etGroupTitle.getText().toString()
                    : "";
            viewModel.createGroup(title, selectedAvatarUri, adapter.getSelectedUserIds());
        });

        observeViewModel();
    }

    private void observeViewModel() {
        viewModel.getAcceptedFriends().observe(this, friends ->
                adapter.submitList(friends != null ? friends : Collections.emptyList())
        );

        viewModel.isLoading().observe(this, loading -> {
            boolean isLoading = Boolean.TRUE.equals(loading);
            binding.progressCreateGroup.setVisibility(isLoading ? View.VISIBLE : View.GONE);
            updateCreateButtonState(
                    !isLoading && adapter.getSelectedUserIds().size() >= GroupRbacPolicy.MIN_OTHER_MEMBERS_FOR_CREATE
            );
        });

        viewModel.getFeedbackMessage().observe(this, message -> {
            if (message != null) {
                Snackbar.make(binding.rootCreateGroup, message.resolve(this), Snackbar.LENGTH_SHORT).show();
                viewModel.consumeFeedback();
            }
        });

        viewModel.getCreatedGroup().observe(this, chat -> {
            if (chat != null) {
                Intent result = new Intent();
                result.putExtra(EXTRA_CREATED_CHAT_ID, chat.getChatId());
                result.putExtra(EXTRA_CREATED_CHAT_TITLE, chat.getTitle());
                setResult(RESULT_OK, result);
                finish();
            }
        });
    }

    private void updateCreateButtonState(boolean enabled) {
        if (binding == null) {
            return;
        }
        binding.btnCreateGroup.setEnabled(enabled);
        binding.btnCreateGroup.setBackgroundResource(
                enabled ? R.drawable.bg_otter_pill_active : R.drawable.bg_otter_pill_flat
        );
        binding.btnCreateGroup.setTextColor(
                enabled ? Color.WHITE : ContextCompat.getColor(this, R.color.otter_text_disabled)
        );
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        binding = null;
    }
}
