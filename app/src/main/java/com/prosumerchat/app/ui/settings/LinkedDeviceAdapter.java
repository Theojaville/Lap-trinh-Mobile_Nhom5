package com.prosumerchat.app.ui.settings;

import android.content.Context;
import android.text.format.DateFormat;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.ListAdapter;
import androidx.recyclerview.widget.RecyclerView;

import com.prosumerchat.app.R;
import com.prosumerchat.app.databinding.ItemLinkedDeviceBinding;
import com.prosumerchat.app.security.LinkedDevicePolicy;

/**
 * LinkedDeviceAdapter — Mỗi dòng là một phiên đăng nhập; máy hiện tại có nhãn "Thiết bị này".
 */
public class LinkedDeviceAdapter
        extends ListAdapter<LinkedDevicePolicy.LinkedDevice, LinkedDeviceAdapter.DeviceViewHolder> {

    public interface OnRevokeClickListener {
        void onRevokeClick(@NonNull LinkedDevicePolicy.LinkedDevice device);
    }

    private static final DiffUtil.ItemCallback<LinkedDevicePolicy.LinkedDevice> DIFF =
            new DiffUtil.ItemCallback<LinkedDevicePolicy.LinkedDevice>() {
                @Override
                public boolean areItemsTheSame(@NonNull LinkedDevicePolicy.LinkedDevice a,
                                               @NonNull LinkedDevicePolicy.LinkedDevice b) {
                    return a.sessionId.equals(b.sessionId);
                }

                @Override
                public boolean areContentsTheSame(@NonNull LinkedDevicePolicy.LinkedDevice a,
                                                  @NonNull LinkedDevicePolicy.LinkedDevice b) {
                    return a.equals(b);
                }
            };

    private final OnRevokeClickListener listener;
    private boolean actionsEnabled = true;

    public LinkedDeviceAdapter(@NonNull OnRevokeClickListener listener) {
        super(DIFF);
        this.listener = listener;
    }

    public void setActionsEnabled(boolean enabled) {
        if (actionsEnabled != enabled) {
            actionsEnabled = enabled;
            notifyItemRangeChanged(0, getItemCount());
        }
    }

    @NonNull
    @Override
    public DeviceViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        return new DeviceViewHolder(ItemLinkedDeviceBinding.inflate(
                LayoutInflater.from(parent.getContext()), parent, false));
    }

    @Override
    public void onBindViewHolder(@NonNull DeviceViewHolder holder, int position) {
        holder.bind(getItem(position));
    }

    class DeviceViewHolder extends RecyclerView.ViewHolder {
        private final ItemLinkedDeviceBinding binding;

        DeviceViewHolder(@NonNull ItemLinkedDeviceBinding binding) {
            super(binding.getRoot());
            this.binding = binding;
        }

        void bind(@NonNull LinkedDevicePolicy.LinkedDevice device) {
            Context ctx = binding.getRoot().getContext();
            binding.tvDeviceName.setText(device.deviceName.isEmpty()
                    ? ctx.getString(R.string.linked_devices_unknown_device)
                    : device.deviceName);

            String lastActive = device.current
                    ? ctx.getString(R.string.linked_devices_active_now)
                    : formatLastActive(ctx, device.lastActiveMs);
            binding.tvDeviceDetail.setText(device.osVersion.isEmpty()
                    ? lastActive
                    : ctx.getString(R.string.linked_devices_detail_format, device.osVersion, lastActive));

            binding.tvThisDevice.setVisibility(device.current ? View.VISIBLE : View.GONE);
            boolean canRevoke = LinkedDevicePolicy.canRevoke(device);
            binding.btnRevokeDevice.setVisibility(canRevoke ? View.VISIBLE : View.GONE);
            binding.btnRevokeDevice.setEnabled(actionsEnabled);
            binding.btnRevokeDevice.setOnClickListener(v -> listener.onRevokeClick(device));
        }
    }

    @NonNull
    static String formatLastActive(@NonNull Context ctx, long lastActiveMs) {
        LinkedDevicePolicy.LastActive la =
                LinkedDevicePolicy.describeLastActive(System.currentTimeMillis(), lastActiveMs);
        int amount = (int) Math.min(Integer.MAX_VALUE, la.amount);
        switch (la.unit) {
            case JUST_NOW:
                return ctx.getString(R.string.linked_devices_just_now);
            case MINUTES:
                return ctx.getResources().getQuantityString(R.plurals.linked_devices_minutes_ago, amount, amount);
            case HOURS:
                return ctx.getResources().getQuantityString(R.plurals.linked_devices_hours_ago, amount, amount);
            case DAYS:
                return ctx.getResources().getQuantityString(R.plurals.linked_devices_days_ago, amount, amount);
            case DATE:
                return ctx.getString(R.string.linked_devices_last_active_date,
                        DateFormat.getMediumDateFormat(ctx).format(new java.util.Date(lastActiveMs)));
            case UNKNOWN:
            default:
                return ctx.getString(R.string.linked_devices_last_active_unknown);
        }
    }
}
