package com.prosumerchat.app.ui.group;

import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.PickVisualMediaRequest;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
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

    private final ActivityResultLauncher<PickVisualMediaRequest> pickAvatarLauncher =
            registerForActivityResult(
                    new ActivityResultContracts.PickVisualMedia(),
                    uri -> {
                        if (uri != null && binding != null) {
                            selectedAvatarUri = uri;
                            Glide.with(this)
                                    .load(uri)
                                    .placeholder(R.drawable.ic_person_placeholder)
                                    .circleCrop()
                                    .into(binding.ivGroupAvatar);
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

        binding.btnBackCreateGroup.setOnClickListener(
                v -> getOnBackPressedDispatcher().onBackPressed()
        );

        adapter = new SelectGroupMemberAdapter(count -> {
            if (count <= 0) {
                binding.tvSelectedCount.setText(R.string.group_select_members_hint);
            } else {
                binding.tvSelectedCount.setText(getString(R.string.group_selected_count, count));
            }
            binding.btnCreateGroup.setEnabled(count >= GroupRbacPolicy.MIN_OTHER_MEMBERS_FOR_CREATE);
        });
        binding.rvSelectMembers.setLayoutManager(new LinearLayoutManager(this));
        binding.rvSelectMembers.setAdapter(adapter);
        binding.btnCreateGroup.setEnabled(false);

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
            binding.btnCreateGroup.setEnabled(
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

    @Override
    protected void onDestroy() {
        super.onDestroy();
        binding = null;
    }
}
