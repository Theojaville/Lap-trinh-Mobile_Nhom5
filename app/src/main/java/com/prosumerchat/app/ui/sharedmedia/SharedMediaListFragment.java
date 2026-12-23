package com.prosumerchat.app.ui.sharedmedia;

import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.Menu;
import android.view.View;
import android.view.ViewGroup;
import android.widget.PopupMenu;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.Glide;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.snackbar.Snackbar;
import com.prosumerchat.app.R;
import com.prosumerchat.app.data.local.room.ChatEntity;
import com.prosumerchat.app.data.local.room.MessageEntity;
import com.prosumerchat.app.data.remote.firebase.GroupRbacPolicy;
import com.prosumerchat.app.data.repository.MediaRepository;
import com.prosumerchat.app.data.repository.MediaRepositoryImpl;
import com.prosumerchat.app.databinding.FragmentSharedMediaListBinding;
import com.prosumerchat.app.databinding.ItemSharedFileBinding;
import com.prosumerchat.app.databinding.ItemSharedImageGridBinding;
import com.prosumerchat.app.databinding.ItemSharedLinkBinding;
import com.prosumerchat.app.databinding.ItemSharedSectionHeaderBinding;
import com.prosumerchat.app.databinding.ItemSharedVoiceBinding;
import com.prosumerchat.app.domain.LinkExtractor;
import com.prosumerchat.app.media.cache.MediaCacheManager;
import com.prosumerchat.app.media.cache.MediaCachePolicy;
import com.prosumerchat.app.media.voice.VoicePlayerManager;
import com.prosumerchat.app.media.voice.WaveformCodec;
import com.prosumerchat.app.ui.chat.ImageViewerActivity;
import com.prosumerchat.app.util.AppExecutors;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Fragment hiển thị nội dung cho từng Tab trong Shared Media 4 Tab (FR-05.04):
 * 0 = Ảnh (Grid 3 cột), 1 = Tài liệu, 2 = Âm thanh (Voice Notes), 3 = Liên kết (Links).
 * Thẻ 5: tìm kiếm + lọc người gửi + sắp xếp ở mọi tab; tab Tài liệu có chip loại tệp và mục "Đã ghim".
 */
public class SharedMediaListFragment extends Fragment {
    private static final String ARG_CHAT_ID = "arg_chat_id";
    private static final String ARG_TAB_INDEX = "arg_tab_index";

    private static final int TAB_IMAGES = 0;
    private static final int TAB_FILES = 1;
    private static final int TAB_AUDIO = 2;

    private FragmentSharedMediaListBinding binding;
    private SharedMediaViewModel viewModel;
    private String chatId;
    private int tabIndex;

    @Nullable
    private List<MessageEntity> sourceMessages;
    @Nullable
    private String myRole;
    @Nullable
    private ChatEntity chat;
    @Nullable
    private VoiceListAdapter voiceAdapter;
    private final VoicePlayerManager.PlaybackListener voicePlaybackListener =
            (activeId, isPlaying, positionMs, durationMs, speed) -> {
                if (voiceAdapter != null) {
                    voiceAdapter.onPlaybackChanged(activeId);
                }
            };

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

        viewModel = new ViewModelProvider(requireActivity()).get(SharedMediaViewModel.class);
        viewModel.init(chatId);
        MediaRepository repo = MediaRepositoryImpl.getInstance(requireContext());

        binding.rvSharedItems.setLayoutManager(tabIndex == TAB_IMAGES
                ? new GridLayoutManager(requireContext(), 3)
                : new LinearLayoutManager(requireContext()));
        binding.scrollDocTypes.setVisibility(tabIndex == TAB_FILES ? View.VISIBLE : View.GONE);
        if (tabIndex == TAB_FILES) {
            setupDocTypeChips();
        }
        binding.btnFilterSender.setOnClickListener(v -> showSenderPicker());
        binding.btnSort.setOnClickListener(v -> showSortPicker());
        binding.btnClearFilters.setOnClickListener(v -> viewModel.clearFilters());

        if (tabIndex == TAB_IMAGES) {
            repo.observeSharedImages(chatId).observe(getViewLifecycleOwner(), this::onSource);
        } else if (tabIndex == TAB_FILES) {
            repo.observeSharedFiles(chatId).observe(getViewLifecycleOwner(), this::onSource);
        } else if (tabIndex == TAB_AUDIO) {
            repo.observeSharedVoices(chatId).observe(getViewLifecycleOwner(), this::onSource);
            VoicePlayerManager.getInstance(requireContext()).addListener(voicePlaybackListener);
        } else {
            repo.observeSharedLinksMessages(chatId).observe(getViewLifecycleOwner(), this::onSource);
        }
        viewModel.getFilter().observe(getViewLifecycleOwner(), state -> render());
        viewModel.getSenderName().observe(getViewLifecycleOwner(), name -> binding.btnFilterSender.setText(
                name != null ? getString(R.string.shared_filter_sender_format, name)
                        : getString(R.string.shared_filter_sender_all)));
        viewModel.getMyRole().observe(getViewLifecycleOwner(), role -> {
            myRole = role;
            if (tabIndex == TAB_FILES) {
                render();
            }
        });
        viewModel.getChat().observe(getViewLifecycleOwner(), c -> {
            chat = c;
            if (tabIndex == TAB_FILES) {
                render();
            }
        });
    }

    private void onSource(@Nullable List<MessageEntity> list) {
        sourceMessages = list != null ? list : new ArrayList<>();
        render();
    }

    private boolean canPinDocuments() {
        return chat != null && "GROUP".equals(chat.getType()) && GroupRbacPolicy.canPinDocument(myRole);
    }

    private void render() {
        if (binding == null || sourceMessages == null) {
            return;
        }
        SharedMediaFilterPolicy.FilterState state = viewModel.currentFilter();
        binding.btnSort.setText(sortLabel(state.sort));
        boolean empty;
        if (tabIndex == TAB_IMAGES) {
            List<MessageEntity> items = SharedMediaFilterPolicy.filterMedia(sourceMessages, state);
            binding.rvSharedItems.setAdapter(new ImageGridAdapter(items));
            empty = items.isEmpty();
        } else if (tabIndex == TAB_FILES) {
            SharedMediaFilterPolicy.DocResult result = SharedMediaFilterPolicy.filterDocuments(sourceMessages, state);
            binding.rvSharedItems.setAdapter(new FileListAdapter(result, canPinDocuments()));
            empty = result.isEmpty();
        } else if (tabIndex == TAB_AUDIO) {
            List<MessageEntity> items = SharedMediaFilterPolicy.filterMedia(sourceMessages, state);
            if (voiceAdapter == null) {
                voiceAdapter = new VoiceListAdapter(items);
                binding.rvSharedItems.setAdapter(voiceAdapter);
            } else {
                voiceAdapter.setItems(items); // tải sẵn xong một tin cũng vào đây: giữ vị trí cuộn
            }
            empty = items.isEmpty();
        } else {
            List<SharedMediaFilterPolicy.LinkItem> links = new ArrayList<>();
            for (MessageEntity msg : sourceMessages) {
                String sender = msg.getSenderName() != null ? msg.getSenderName() : getString(R.string.shared_link_source_chat);
                for (String url : LinkExtractor.extractUrls(msg.getContent())) {
                    links.add(new SharedMediaFilterPolicy.LinkItem(url, msg.getSenderId(), sender, msg.getTimestamp()));
                }
            }
            List<SharedMediaFilterPolicy.LinkItem> filtered = SharedMediaFilterPolicy.filterLinks(links, state);
            binding.rvSharedItems.setAdapter(new LinkListAdapter(filtered));
            empty = filtered.isEmpty();
        }
        boolean filtering = state.isFiltering();
        binding.layoutEmptyState.setVisibility(empty ? View.VISIBLE : View.GONE);
        binding.tvEmptyState.setText(empty && filtering ? R.string.shared_empty_filtered : R.string.shared_empty);
        binding.btnClearFilters.setVisibility(empty && filtering ? View.VISIBLE : View.GONE);
        syncDocTypeChip(state.docType);
    }

    // ── Bộ lọc ────────────────────────────────────────────────

    private void setupDocTypeChips() {
        binding.chipDocAll.setOnClickListener(v -> viewModel.setDocType(SharedMediaFilterPolicy.DocType.ALL));
        binding.chipDocPdf.setOnClickListener(v -> viewModel.setDocType(SharedMediaFilterPolicy.DocType.PDF));
        binding.chipDocWord.setOnClickListener(v -> viewModel.setDocType(SharedMediaFilterPolicy.DocType.WORD));
        binding.chipDocExcel.setOnClickListener(v -> viewModel.setDocType(SharedMediaFilterPolicy.DocType.EXCEL));
        binding.chipDocPpt.setOnClickListener(v -> viewModel.setDocType(SharedMediaFilterPolicy.DocType.POWERPOINT));
        binding.chipDocZip.setOnClickListener(v -> viewModel.setDocType(SharedMediaFilterPolicy.DocType.ZIP));
        binding.chipDocOther.setOnClickListener(v -> viewModel.setDocType(SharedMediaFilterPolicy.DocType.OTHER));
    }

    private void syncDocTypeChip(@NonNull SharedMediaFilterPolicy.DocType type) {
        if (tabIndex != TAB_FILES) {
            return;
        }
        int id;
        switch (type) {
            case PDF:
                id = R.id.chipDocPdf;
                break;
            case WORD:
                id = R.id.chipDocWord;
                break;
            case EXCEL:
                id = R.id.chipDocExcel;
                break;
            case POWERPOINT:
                id = R.id.chipDocPpt;
                break;
            case ZIP:
                id = R.id.chipDocZip;
                break;
            case OTHER:
                id = R.id.chipDocOther;
                break;
            case ALL:
            default:
                id = R.id.chipDocAll;
                break;
        }
        if (binding.chipGroupDocType.getCheckedChipId() != id) {
            binding.chipGroupDocType.check(id);
        }
    }

    private void showSenderPicker() {
        Map<String, String> senders = SharedMediaFilterPolicy.sendersOf(sourceMessages);
        List<String> uids = new ArrayList<>(senders.keySet());
        String[] labels = new String[uids.size() + 1];
        labels[0] = getString(R.string.shared_filter_sender_all);
        int checked = 0;
        String current = viewModel.currentFilter().senderId;
        for (int i = 0; i < uids.size(); i++) {
            labels[i + 1] = senders.get(uids.get(i));
            if (uids.get(i).equals(current)) {
                checked = i + 1;
            }
        }
        new MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.shared_filter_sender)
                .setSingleChoiceItems(labels, checked, (dialog, which) -> {
                    if (which == 0) {
                        viewModel.setSender(null, null);
                    } else {
                        String uid = uids.get(which - 1);
                        viewModel.setSender(uid, senders.get(uid));
                    }
                    dialog.dismiss();
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void showSortPicker() {
        SharedMediaFilterPolicy.SortOrder[] orders = tabIndex == TAB_FILES
                ? SharedMediaFilterPolicy.SortOrder.values()
                : new SharedMediaFilterPolicy.SortOrder[]{
                        SharedMediaFilterPolicy.SortOrder.NEWEST, SharedMediaFilterPolicy.SortOrder.OLDEST};
        String[] labels = new String[orders.length];
        int checked = 0;
        for (int i = 0; i < orders.length; i++) {
            labels[i] = getString(sortLabel(orders[i]));
            if (orders[i] == viewModel.currentFilter().sort) {
                checked = i;
            }
        }
        new MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.shared_sort)
                .setSingleChoiceItems(labels, checked, (dialog, which) -> {
                    viewModel.setSort(orders[which]);
                    dialog.dismiss();
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    @StringRes
    private static int sortLabel(@NonNull SharedMediaFilterPolicy.SortOrder order) {
        switch (order) {
            case OLDEST:
                return R.string.shared_sort_oldest;
            case NAME:
                return R.string.shared_sort_name;
            case SIZE:
                return R.string.shared_sort_size;
            case NEWEST:
            default:
                return R.string.shared_sort_newest;
        }
    }

    @StringRes
    private static int docTypeLabel(@NonNull SharedMediaFilterPolicy.DocType type) {
        switch (type) {
            case PDF:
                return R.string.shared_doc_type_pdf;
            case WORD:
                return R.string.shared_doc_type_word;
            case EXCEL:
                return R.string.shared_doc_type_excel;
            case POWERPOINT:
                return R.string.shared_doc_type_ppt;
            case ZIP:
                return R.string.shared_doc_type_zip;
            case ALL:
            case OTHER:
            default:
                return R.string.shared_doc_type_other;
        }
    }

    private void showPinMenu(@NonNull View anchor, @NonNull MessageEntity m) {
        PopupMenu menu = new PopupMenu(requireContext(), anchor);
        boolean pinned = m.isDocPinned();
        menu.getMenu().add(Menu.NONE, 1, Menu.NONE, pinned ? R.string.shared_doc_unpin : R.string.shared_doc_pin);
        menu.setOnMenuItemClickListener(item -> {
            viewModel.setDocumentPinned(m.getMessageId(), !pinned, new MediaRepository.DocPinCallback() {
                @Override
                public void onDone(boolean nowPinned) {
                    showSnack(nowPinned ? R.string.shared_doc_pinned_done : R.string.shared_doc_unpinned_done);
                }

                @Override
                public void onError(@NonNull String reason) {
                    showSnack(MediaRepository.PIN_ERROR_LIMIT.equals(reason)
                            ? R.string.shared_doc_pin_limit : R.string.shared_doc_pin_failed);
                }
            });
            return true;
        });
        menu.show();
    }

    private void showSnack(@StringRes int msg) {
        if (binding != null && isAdded()) {
            Snackbar.make(binding.getRoot(), msg, Snackbar.LENGTH_SHORT).show();
        }
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        VoicePlayerManager.getInstance(requireContext()).removeListener(voicePlaybackListener);
        voiceAdapter = null;
        binding = null;
    }

    // ── Adapters ─────────────────────────────────────────────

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

    /** Tab Tài liệu: [tiêu đề "Đã ghim" + tệp ghim] + [tiêu đề "Tất cả tài liệu" + tệp còn lại]. */
    private class FileListAdapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {
        private static final int TYPE_HEADER = 0;
        private static final int TYPE_FILE = 1;

        private final List<Object> rows = new ArrayList<>();
        private final boolean canPin;
        private final MediaCacheManager cacheManager = new MediaCacheManager(requireContext());

        FileListAdapter(@NonNull SharedMediaFilterPolicy.DocResult result, boolean canPin) {
            this.canPin = canPin;
            if (!result.pinned.isEmpty()) {
                rows.add(R.string.shared_section_pinned);
                rows.addAll(result.pinned);
                if (!result.others.isEmpty()) {
                    rows.add(R.string.shared_section_all_docs);
                }
            }
            rows.addAll(result.others);
        }

        @Override
        public int getItemViewType(int position) {
            return rows.get(position) instanceof Integer ? TYPE_HEADER : TYPE_FILE;
        }

        @NonNull
        @Override
        public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            LayoutInflater inflater = LayoutInflater.from(parent.getContext());
            if (viewType == TYPE_HEADER) {
                return new HeaderVH(ItemSharedSectionHeaderBinding.inflate(inflater, parent, false));
            }
            return new VH(ItemSharedFileBinding.inflate(inflater, parent, false));
        }

        @Override
        public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
            Object row = rows.get(position);
            if (holder instanceof HeaderVH) {
                ((HeaderVH) holder).b.tvSharedSection.setText((Integer) row);
                return;
            }
            VH vh = (VH) holder;
            MessageEntity m = (MessageEntity) row;
            vh.b.tvSharedFileName.setText(m.getFileName() != null ? m.getFileName() : getString(R.string.shared_file_default_name));
            SharedMediaFilterPolicy.DocType type = SharedMediaFilterPolicy.docTypeOf(m.getFileName(), m.getMimeType());
            String sender = m.getSenderName() != null && !m.getSenderName().trim().isEmpty()
                    ? m.getSenderName().trim() : getString(R.string.shared_link_source_chat);
            vh.b.tvSharedFileMeta.setText(getString(R.string.shared_file_meta_format,
                    getString(docTypeLabel(type)),
                    MediaCachePolicy.formatBytesReadable(m.getFileSize()),
                    sender));
            vh.b.ivDocPinned.setVisibility(m.isDocPinned() ? View.VISIBLE : View.GONE);
            if (canPin) {
                vh.b.getRoot().setOnLongClickListener(v -> {
                    showPinMenu(v, m);
                    return true;
                });
            } else {
                vh.b.getRoot().setOnLongClickListener(null);
                vh.b.getRoot().setLongClickable(false);
            }
            vh.b.btnSharedFilePin.setOnClickListener(v ->
                    AppExecutors.getInstance().diskIO().execute(() -> {
                        boolean ok = false;
                        try {
                            ok = cacheManager.setPinnedOffline(m.getMessageId(), true);
                        } catch (Exception ignored) {
                        }
                        boolean result = ok;
                        AppExecutors.getInstance().mainThread().execute(() -> {
                            if (isAdded()) {
                                Toast.makeText(requireContext(),
                                        result ? R.string.shared_offline_pinned : R.string.shared_offline_not_cached,
                                        Toast.LENGTH_SHORT).show();
                            }
                        });
                    })
            );
        }

        @Override
        public int getItemCount() {
            return rows.size();
        }

        class HeaderVH extends RecyclerView.ViewHolder {
            final ItemSharedSectionHeaderBinding b;

            HeaderVH(ItemSharedSectionHeaderBinding b) {
                super(b.getRoot());
                this.b = b;
            }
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
        private List<MessageEntity> items;
        private final VoicePlayerManager player = VoicePlayerManager.getInstance(requireContext());
        @Nullable
        private String shownActiveId = player.getActiveMessageId();

        VoiceListAdapter(List<MessageEntity> items) {
            this.items = items;
        }

        void setItems(@NonNull List<MessageEntity> items) {
            this.items = items;
            notifyDataSetChanged();
        }

        void onPlaybackChanged(@Nullable String activeId) {
            for (int i = 0; i < items.size(); i++) {
                String id = items.get(i).getMessageId();
                if (id.equals(activeId) || id.equals(shownActiveId)) {
                    notifyItemChanged(i, Boolean.TRUE); // có payload nên không nhấp nháy
                }
            }
            shownActiveId = activeId;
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
            boolean active = m.getMessageId().equals(player.getActiveMessageId());
            holder.b.btnSharedVoicePlay.setImageResource(playing ? R.drawable.ic_pause : R.drawable.ic_play);
            holder.b.btnSharedVoicePlay.setAlpha(active && player.isLoading() ? 0.4f : 1f);
            holder.b.sharedVoiceWaveform.setProgressFraction(active
                    ? WaveformCodec.progressFraction(player.getCurrentPositionMs(), player.getDurationMs())
                    : 0f);
            player.prefetch(m);
            holder.b.btnSharedVoicePlay.setOnClickListener(v -> player.playOrPause(m.getMessageId()));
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
        private final List<SharedMediaFilterPolicy.LinkItem> items;

        LinkListAdapter(List<SharedMediaFilterPolicy.LinkItem> items) {
            this.items = items;
        }

        @NonNull
        @Override
        public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            return new VH(ItemSharedLinkBinding.inflate(LayoutInflater.from(parent.getContext()), parent, false));
        }

        @Override
        public void onBindViewHolder(@NonNull VH holder, int position) {
            SharedMediaFilterPolicy.LinkItem entry = items.get(position);
            holder.b.tvSharedUrl.setText(entry.url);
            holder.b.tvSharedLinkSource.setText(entry.senderName);
            holder.b.getRoot().setOnClickListener(v -> {
                try {
                    startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(entry.url)));
                } catch (Exception e) {
                    Toast.makeText(requireContext(), R.string.shared_link_open_failed, Toast.LENGTH_SHORT).show();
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
