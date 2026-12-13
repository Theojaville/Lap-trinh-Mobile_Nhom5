package com.prosumerchat.app.ui.sharedmedia;

import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.Glide;
import com.prosumerchat.app.R;
import com.prosumerchat.app.data.local.room.MessageEntity;
import com.prosumerchat.app.data.repository.MediaRepository;
import com.prosumerchat.app.data.repository.MediaRepositoryImpl;
import com.prosumerchat.app.databinding.FragmentSharedMediaListBinding;
import com.prosumerchat.app.databinding.ItemSharedFileBinding;
import com.prosumerchat.app.databinding.ItemSharedImageGridBinding;
import com.prosumerchat.app.databinding.ItemSharedLinkBinding;
import com.prosumerchat.app.databinding.ItemSharedVoiceBinding;
import com.prosumerchat.app.domain.LinkExtractor;
import com.prosumerchat.app.media.cache.MediaCacheManager;
import com.prosumerchat.app.media.cache.MediaCachePolicy;
import com.prosumerchat.app.media.voice.VoicePlayerManager;
import com.prosumerchat.app.media.voice.WaveformCodec;
import com.prosumerchat.app.ui.chat.ImageViewerActivity;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executors;

/**
 * Fragment hiển thị nội dung cho từng Tab trong Shared Media 4 Tab (FR-05.04):
 * 0 = Ảnh (Grid 3 cột), 1 = Tài liệu, 2 = Âm thanh (Voice Notes), 3 = Liên kết (Links).
 */
public class SharedMediaListFragment extends Fragment {
    private static final String ARG_CHAT_ID = "arg_chat_id";
    private static final String ARG_TAB_INDEX = "arg_tab_index";

    private FragmentSharedMediaListBinding binding;
    private String chatId;
    private int tabIndex;

    public static SharedMediaListFragment newInstance(@NonNull String chatId, int tabIndex) {
        SharedMediaListFragment f = new SharedMediaListFragment();
        Bundle args = new Bundle();
        args.putString(ARG_CHAT_ID, chatId);
        args.putInt(ARG_TAB_INDEX, tabIndex);
        f.setArguments(args);
        return f;
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater,
                             @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        binding = FragmentSharedMediaListBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        Bundle args = requireArguments();
        chatId = args.getString(ARG_CHAT_ID, "");
        tabIndex = args.getInt(ARG_TAB_INDEX, 0);

        MediaRepository repo = MediaRepositoryImpl.getInstance(requireContext());

        if (tabIndex == 0) {
            binding.rvSharedItems.setLayoutManager(new GridLayoutManager(requireContext(), 3));
            repo.observeSharedImages(chatId).observe(getViewLifecycleOwner(), list -> {
                toggleEmpty(list == null || list.isEmpty());
                binding.rvSharedItems.setAdapter(new ImageGridAdapter(list != null ? list : new ArrayList<>()));
            });
        } else if (tabIndex == 1) {
            binding.rvSharedItems.setLayoutManager(new LinearLayoutManager(requireContext()));
            repo.observeSharedFiles(chatId).observe(getViewLifecycleOwner(), list -> {
                toggleEmpty(list == null || list.isEmpty());
                binding.rvSharedItems.setAdapter(new FileListAdapter(list != null ? list : new ArrayList<>()));
            });
        } else if (tabIndex == 2) {
            binding.rvSharedItems.setLayoutManager(new LinearLayoutManager(requireContext()));
            repo.observeSharedVoices(chatId).observe(getViewLifecycleOwner(), list -> {
                toggleEmpty(list == null || list.isEmpty());
                binding.rvSharedItems.setAdapter(new VoiceListAdapter(list != null ? list : new ArrayList<>()));
            });
        } else {
            binding.rvSharedItems.setLayoutManager(new LinearLayoutManager(requireContext()));
            repo.observeSharedLinksMessages(chatId).observe(getViewLifecycleOwner(), messages -> {
                List<LinkEntry> links = new ArrayList<>();
                if (messages != null) {
                    for (MessageEntity msg : messages) {
                        for (String url : LinkExtractor.extractUrls(msg.getContent())) {
                            links.add(new LinkEntry(url, msg.getSenderName() != null ? msg.getSenderName() : "Chat"));
                        }
                    }
                }
                toggleEmpty(links.isEmpty());
                binding.rvSharedItems.setAdapter(new LinkListAdapter(links));
            });
        }
    }

    private void toggleEmpty(boolean isEmpty) {
        binding.tvEmptyState.setVisibility(isEmpty ? View.VISIBLE : View.GONE);
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        binding = null;
    }

    private static final class LinkEntry {
        final String url;
        final String sender;

        LinkEntry(String url, String sender) {
            this.url = url;
            this.sender = sender;
        }
    }

    private class ImageGridAdapter extends RecyclerView.Adapter<ImageGridAdapter.VH> {
        private final List<MessageEntity> items;

        ImageGridAdapter(List<MessageEntity> items) {
            this.items = items;
        }

        @NonNull
        @Override
        public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            return new VH(ItemSharedImageGridBinding.inflate(LayoutInflater.from(parent.getContext()), parent, false));
        }

        @Override
        public void onBindViewHolder(@NonNull VH holder, int position) {
            MessageEntity m = items.get(position);
            Object model = (m.getLocalCachePath() != null && new File(m.getLocalCachePath()).exists())
                    ? new File(m.getLocalCachePath())
                    : m.getMediaUrl();
            Glide.with(holder.b.getRoot().getContext()).load(model).centerCrop().into(holder.b.ivSharedImage);
            holder.b.getRoot().setOnClickListener(v -> {
                Intent intent = new Intent(requireContext(), ImageViewerActivity.class);
                intent.putExtra(ImageViewerActivity.EXTRA_MESSAGE_ID, m.getMessageId());
                intent.putExtra(ImageViewerActivity.EXTRA_CHAT_ID, m.getChatId());
                intent.putExtra(ImageViewerActivity.EXTRA_MEDIA_ID, m.getMediaId());
                intent.putExtra(ImageViewerActivity.EXTRA_LOCAL_PATH, m.getLocalCachePath());
                intent.putExtra(ImageViewerActivity.EXTRA_MEDIA_URL, m.getMediaUrl());
                startActivity(intent);
            });
        }

        @Override
        public int getItemCount() {
            return items.size();
        }

        class VH extends RecyclerView.ViewHolder {
            final ItemSharedImageGridBinding b;

            VH(ItemSharedImageGridBinding b) {
                super(b.getRoot());
                this.b = b;
            }
        }
    }

    private class FileListAdapter extends RecyclerView.Adapter<FileListAdapter.VH> {
        private final List<MessageEntity> items;
        private final MediaCacheManager cacheManager = new MediaCacheManager(requireContext());

        FileListAdapter(List<MessageEntity> items) {
            this.items = items;
        }

        @NonNull
        @Override
        public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            return new VH(ItemSharedFileBinding.inflate(LayoutInflater.from(parent.getContext()), parent, false));
        }

        @Override
        public void onBindViewHolder(@NonNull VH holder, int position) {
            MessageEntity m = items.get(position);
            holder.b.tvSharedFileName.setText(m.getFileName() != null ? m.getFileName() : "document");
            holder.b.tvSharedFileMeta.setText(MediaCachePolicy.formatBytesReadable(m.getFileSize()));
            holder.b.btnSharedFilePin.setOnClickListener(v ->
                    Executors.newSingleThreadExecutor().execute(() -> {
                        try {
                            boolean ok = cacheManager.setPinnedOffline(m.getMessageId(), true);
                            if (getActivity() != null) {
                                getActivity().runOnUiThread(() -> Toast.makeText(
                                        requireContext(),
                                        ok ? "Đã ghim tệp xem ngoại tuyến (Lớp 1)" : "Chưa có cache cục bộ",
                                        Toast.LENGTH_SHORT
                                ).show());
                            }
                        } catch (Exception ignored) {
                        }
                    })
            );
        }

        @Override
        public int getItemCount() {
            return items.size();
        }

        class VH extends RecyclerView.ViewHolder {
            final ItemSharedFileBinding b;

            VH(ItemSharedFileBinding b) {
                super(b.getRoot());
                this.b = b;
            }
        }
    }

    private class VoiceListAdapter extends RecyclerView.Adapter<VoiceListAdapter.VH> {
        private final List<MessageEntity> items;
        private final VoicePlayerManager player = VoicePlayerManager.getInstance(requireContext());

        VoiceListAdapter(List<MessageEntity> items) {
            this.items = items;
        }

        @NonNull
        @Override
        public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            return new VH(ItemSharedVoiceBinding.inflate(LayoutInflater.from(parent.getContext()), parent, false));
        }

        @Override
        public void onBindViewHolder(@NonNull VH holder, int position) {
            MessageEntity m = items.get(position);
            holder.b.sharedVoiceWaveform.setBars(WaveformCodec.decode(m.getWaveformData()));
            holder.b.tvSharedVoiceDuration.setText(WaveformCodec.formatDuration(m.getVoiceDurationMs()));
            boolean playing = player.isPlayingMessage(m.getMessageId());
            holder.b.btnSharedVoicePlay.setImageResource(playing ? R.drawable.ic_pause : R.drawable.ic_play);
            holder.b.btnSharedVoicePlay.setOnClickListener(v -> {
                String src = (m.getLocalCachePath() != null && new File(m.getLocalCachePath()).exists())
                        ? m.getLocalCachePath()
                        : m.getMediaUrl();
                if (src != null) {
                    player.togglePlayPause(m.getMessageId(), src);
                    notifyDataSetChanged();
                }
            });
        }

        @Override
        public int getItemCount() {
            return items.size();
        }

        class VH extends RecyclerView.ViewHolder {
            final ItemSharedVoiceBinding b;

            VH(ItemSharedVoiceBinding b) {
                super(b.getRoot());
                this.b = b;
            }
        }
    }

    private class LinkListAdapter extends RecyclerView.Adapter<LinkListAdapter.VH> {
        private final List<LinkEntry> items;

        LinkListAdapter(List<LinkEntry> items) {
            this.items = items;
        }

        @NonNull
        @Override
        public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            return new VH(ItemSharedLinkBinding.inflate(LayoutInflater.from(parent.getContext()), parent, false));
        }

        @Override
        public void onBindViewHolder(@NonNull VH holder, int position) {
            LinkEntry entry = items.get(position);
            holder.b.tvSharedUrl.setText(entry.url);
            holder.b.tvSharedLinkSource.setText(entry.sender);
            holder.b.getRoot().setOnClickListener(v -> {
                try {
                    startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(entry.url)));
                } catch (Exception e) {
                    Toast.makeText(requireContext(), "Không thể mở liên kết", Toast.LENGTH_SHORT).show();
                }
            });
        }

        @Override
        public int getItemCount() {
            return items.size();
        }

        class VH extends RecyclerView.ViewHolder {
            final ItemSharedLinkBinding b;

            VH(ItemSharedLinkBinding b) {
                super(b.getRoot());
                this.b = b;
            }
        }
    }
}
