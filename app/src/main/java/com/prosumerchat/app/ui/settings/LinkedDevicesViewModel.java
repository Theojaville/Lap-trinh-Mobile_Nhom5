package com.prosumerchat.app.ui.settings;

import android.app.Application;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import com.google.firebase.firestore.ListenerRegistration;
import com.prosumerchat.app.data.repository.LinkedDevicesRepository;
import com.prosumerchat.app.security.LinkedDevicePolicy;

import java.util.Collections;
import java.util.List;

/**
 * LinkedDevicesViewModel — Giữ danh sách phiên đăng nhập realtime và kết quả đăng xuất từ xa.
 */
public class LinkedDevicesViewModel extends AndroidViewModel {

    public enum Event {
        REVOKED,
        REVOKED_ALL,
        ERROR
    }

    private final LinkedDevicesRepository repository;
    private final MutableLiveData<List<LinkedDevicePolicy.LinkedDevice>> devices =
            new MutableLiveData<>(Collections.emptyList());
    private final MutableLiveData<Boolean> loading = new MutableLiveData<>(true);
    private final MutableLiveData<Boolean> busy = new MutableLiveData<>(false);
    private final MutableLiveData<Event> events = new MutableLiveData<>();
    @Nullable
    private ListenerRegistration registration;

    public LinkedDevicesViewModel(@NonNull Application application) {
        super(application);
        repository = new LinkedDevicesRepository(application);
        registration = repository.listen(new LinkedDevicesRepository.DevicesListener() {
            @Override
            public void onDevices(@NonNull List<LinkedDevicePolicy.LinkedDevice> list) {
                devices.postValue(list);
                loading.postValue(false);
            }

            @Override
            public void onError(@NonNull Exception error) {
                loading.postValue(false);
                events.postValue(Event.ERROR);
            }
        });
    }

    @NonNull public LiveData<List<LinkedDevicePolicy.LinkedDevice>> getDevices() { return devices; }
    @NonNull public LiveData<Boolean> isLoading() { return loading; }
    @NonNull public LiveData<Boolean> isBusy() { return busy; }
    @NonNull public LiveData<Event> getEvents() { return events; }

    public void consumeEvent() {
        events.setValue(null);
    }

    public void revoke(@NonNull LinkedDevicePolicy.LinkedDevice device) {
        if (!LinkedDevicePolicy.canRevoke(device)) {
            return;
        }
        busy.setValue(true);
        repository.revoke(device.sessionId, resultCallback(Event.REVOKED));
    }

    public void revokeAllOthers() {
        List<LinkedDevicePolicy.LinkedDevice> current = devices.getValue();
        busy.setValue(true);
        repository.revokeAllOthers(current != null ? current : Collections.emptyList(),
                resultCallback(Event.REVOKED_ALL));
    }

    @NonNull
    private LinkedDevicesRepository.ResultCallback resultCallback(@NonNull Event successEvent) {
        return new LinkedDevicesRepository.ResultCallback() {
            @Override
            public void onSuccess() {
                busy.postValue(false);
                events.postValue(successEvent);
            }

            @Override
            public void onError(@NonNull Exception error) {
                busy.postValue(false);
                events.postValue(Event.ERROR);
            }
        };
    }

    @Override
    protected void onCleared() {
        if (registration != null) {
            registration.remove();
            registration = null;
        }
        super.onCleared();
    }
}
