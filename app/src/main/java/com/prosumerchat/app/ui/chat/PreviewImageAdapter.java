package com.prosumerchat.app.ui.chat;

import android.net.Uri;
import android.view.LayoutInflater;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.Glide;
import com.prosumerchat.app.databinding.ItemPreviewImageThumbBinding;

import java.util.List;

public class PreviewImageAdapter extends RecyclerView.Adapter<PreviewImageAdapter.ThumbVH> {
    public interface OnRemoveListener {
        void onRemove(int position);
    }

    private final List<Uri> uris;
    private final OnRemoveListener removeListener;

    public PreviewImageAdapter(@NonNull List<Uri> uris, @NonNull OnRemoveListener removeListener) {
        this.uris = uris;
        this.removeListener = removeListener;
    }

    @NonNull
    @Override
    public ThumbVH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        ItemPreviewImageThumbBinding binding = ItemPreviewImageThumbBinding.inflate(
                LayoutInflater.from(parent.getContext()),
                parent,
                false
        );
        return new ThumbVH(binding);
    }

    @Override
    public void onBindViewHolder(@NonNull ThumbVH holder, int position) {
        Uri uri = uris.get(position);
        Glide.with(holder.binding.getRoot().getContext())
                .load(uri)
                .centerCrop()
                .into(holder.binding.ivThumb);
        holder.binding.btnRemoveThumb.setOnClickListener(v -> {
            int pos = holder.getBindingAdapterPosition();
            if (pos != RecyclerView.NO_POSITION) {
                removeListener.onRemove(pos);
            }
        });
    }

    @Override
    public int getItemCount() {
        return uris.size();
    }

    static class ThumbVH extends RecyclerView.ViewHolder {
        final ItemPreviewImageThumbBinding binding;

        ThumbVH(ItemPreviewImageThumbBinding binding) {
            super(binding.getRoot());
            this.binding = binding;
        }
    }
}
