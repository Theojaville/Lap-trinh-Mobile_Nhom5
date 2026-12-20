package com.prosumerchat.app.ui.chatdetail;

import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.lifecycle.ViewModelProvider;
import androidx.recyclerview.widget.LinearLayoutManager;

import com.google.android.material.bottomsheet.BottomSheetDialogFragment;
import com.prosumerchat.app.data.local.room.ChatEntity;
import com.prosumerchat.app.data.remote.firebase.FriendshipMapper;
import com.prosumerchat.app.databinding.BottomSheetForwardMessageBinding;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * ForwardMessageBottomSheet — Bảng chọn cuộc trò chuyện để chuyển tiếp tin nhắn (OTTER Flat).
 */
public class ForwardMessageBottomSheet extends BottomSheetDialogFragment {

    private static final String ARG_MESSAGE_ID = "arg_message_id";
    private static final String ARG_PREVIEW = "arg_preview";

    private BottomSheetForwardMessageBinding binding;
    private ChatDetailViewModel viewModel;
    private ForwardTargetAdapter adapter;
    private List<ChatEntity> allTargets = Collections.emptyList();
    private String messageId = "";
    private String previewText = "";

    @NonNull
    public static ForwardMessageBottomSheet newInstance(@NonNull String messageId,
                                                        @NonNull String previewText) {
        ForwardMessageBottomSheet sheet = new ForwardMessageBottomSheet();
        Bundle args = new Bundle();
        args.putString(ARG_MESSAGE_ID, messageId);
        args.putString(ARG_PREVIEW, previewText);
        sheet.setArguments(args);
        return sheet;
    }

    @Override
    public void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (getArguments() != null) {
            messageId = getArguments().getString(ARG_MESSAGE_ID, "");
            previewText = getArguments().getString(ARG_PREVIEW, "");
        }
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater,
                             @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        binding = BottomSheetForwardMessageBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        viewModel = new ViewModelProvider(requireParentFragment()).get(ChatDetailViewModel.class);

        binding.tvForwardPreview.setText(previewText);
        adapter = new ForwardTargetAdapter(chat -> {
            if (!messageId.isEmpty()) {
                viewModel.forwardMessageToChat(messageId, chat.getChatId());
                adapter.markSent(chat.getChatId());
            }
        });
        binding.rvForwardTargets.setLayoutManager(new LinearLayoutManager(requireContext()));
        binding.rvForwardTargets.setAdapter(adapter);

        binding.etForwardSearch.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                applyFilter(s != null ? s.toString() : "");
            }

            @Override
            public void afterTextChanged(Editable s) {
            }
        });

        viewModel.loadForwardTargets(targets -> {
            if (binding == null) {
                return;
            }
            allTargets = targets != null ? targets : Collections.emptyList();
            applyFilter(binding.etForwardSearch.getText() != null
                    ? binding.etForwardSearch.getText().toString()
                    : "");
        });
    }

    private void applyFilter(@NonNull String rawQuery) {
        if (binding == null) {
            return;
        }
        String normQuery = FriendshipMapper.stripVietnameseDiacritics(rawQuery)
                .toLowerCase(java.util.Locale.ROOT).trim();
        List<ChatEntity> filtered;
        if (normQuery.isEmpty()) {
            filtered = allTargets;
        } else {
            filtered = new ArrayList<>();
            for (ChatEntity chat : allTargets) {
                String normTitle = FriendshipMapper.stripVietnameseDiacritics(chat.getTitle())
                        .toLowerCase(java.util.Locale.ROOT);
                if (normTitle.contains(normQuery)) {
                    filtered.add(chat);
                }
            }
        }
        adapter.submitList(filtered);
        boolean empty = filtered.isEmpty();
        binding.tvForwardEmpty.setVisibility(empty ? View.VISIBLE : View.GONE);
        binding.rvForwardTargets.setVisibility(empty ? View.GONE : View.VISIBLE);
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        binding = null;
    }
}
