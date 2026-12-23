package com.prosumerchat.app.ui.group;

import android.app.Application;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import com.google.firebase.firestore.DocumentSnapshot;
import com.prosumerchat.app.data.remote.firebase.AuditLogAction;
import com.prosumerchat.app.data.remote.firebase.AuditLogEntry;
import com.prosumerchat.app.data.remote.firebase.GroupDataSource;
import com.prosumerchat.app.data.repository.GroupRepository;
import com.prosumerchat.app.util.AppExecutors;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TimeZone;

/**
 * Thẻ 4 — ViewModel màn Nhật ký quản trị: tải 30 dòng / trang, lọc theo chip ở máy.
 */
public class GroupAuditLogViewModel extends AndroidViewModel {

    public static final int PAGE_SIZE = 30;
    /** Sau khi lọc còn ít hơn số này mà vẫn còn trang -> tự tải tiếp. */
    private static final int MIN_VISIBLE_AFTER_FILTER = 12;

    private final GroupRepository repository;
    private final List<AuditLogEntry> loaded = new ArrayList<>();
    private final MutableLiveData<List<AuditLogListBuilder.Row>> rows = new MutableLiveData<>(Collections.emptyList());
    private final MutableLiveData<Map<String, String>> memberNames = new MutableLiveData<>(Collections.emptyMap());
    private final MutableLiveData<Boolean> loading = new MutableLiveData<>(false);
    private final MutableLiveData<Boolean> error = new MutableLiveData<>(false);

    @Nullable
    private String chatId;
    @Nullable
    private DocumentSnapshot lastDoc;
    private boolean hasMore = true;
    private boolean inFlight;
    @NonNull
    private AuditLogAction.Category filter = AuditLogAction.Category.ALL;

    public GroupAuditLogViewModel(@NonNull Application application) {
        super(application);
        repository = GroupRepository.getInstance(application);
    }

    public void init(@NonNull String chatId) {
        if (chatId.equals(this.chatId)) {
            return;
        }
        this.chatId = chatId;
        AppExecutors.getInstance().diskIO().execute(() ->
                memberNames.postValue(repository.getMemberNamesSync(chatId)));
        refresh();
    }

    public LiveData<List<AuditLogListBuilder.Row>> getRows() {
        return rows;
    }

    public LiveData<Map<String, String>> getMemberNames() {
        return memberNames;
    }

    public LiveData<Boolean> isLoading() {
        return loading;
    }

    public LiveData<Boolean> hasError() {
        return error;
    }

    @NonNull
    public AuditLogAction.Category getFilter() {
        return filter;
    }

    public boolean canLoadMore() {
        return hasMore && !inFlight;
    }

    public void setFilter(@NonNull AuditLogAction.Category newFilter) {
        if (filter == newFilter) {
            return;
        }
        filter = newFilter;
        publish();
        maybeLoadMoreForFilter();
    }

    public void refresh() {
        loaded.clear();
        lastDoc = null;
        hasMore = true;
        inFlight = false;
        error.setValue(false);
        publish();
        loadMore();
    }

    public void loadMore() {
        if (chatId == null || inFlight || !hasMore) {
            return;
        }
        inFlight = true;
        loading.setValue(true);
        repository.loadAuditLogs(chatId, lastDoc, PAGE_SIZE, new GroupDataSource.AuditPageCallback() {
            @Override
            public void onLoaded(@NonNull List<AuditLogEntry> entries,
                                 @Nullable DocumentSnapshot newLastDoc,
                                 boolean more) {
                inFlight = false;
                loading.setValue(false);
                loaded.addAll(entries);
                if (newLastDoc != null) {
                    lastDoc = newLastDoc;
                }
                hasMore = more && newLastDoc != null;
                publish();
                maybeLoadMoreForFilter();
            }

            @Override
            public void onError(@NonNull Exception e) {
                inFlight = false;
                loading.setValue(false);
                error.setValue(true);
            }
        });
    }

    private void maybeLoadMoreForFilter() {
        List<AuditLogListBuilder.Row> current = rows.getValue();
        if (hasMore && !inFlight && current != null
                && AuditLogListBuilder.countEntries(current) < MIN_VISIBLE_AFTER_FILTER) {
            loadMore();
        }
    }

    private void publish() {
        rows.setValue(AuditLogListBuilder.build(new ArrayList<>(loaded), filter, TimeZone.getDefault()));
    }
}
