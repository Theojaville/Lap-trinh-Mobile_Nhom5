package com.prosumerchat.app.data.repository;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import androidx.annotation.NonNull;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.paging.PagingSource;
import androidx.work.ListenableWorker;

import com.prosumerchat.app.data.local.room.ChatDao;
import com.prosumerchat.app.data.local.room.ChatEntity;
import com.prosumerchat.app.data.local.room.MessageDao;
import com.prosumerchat.app.data.local.room.MessageEntity;
import com.prosumerchat.app.data.local.room.OutboxDao;
import com.prosumerchat.app.data.local.room.OutboxEntity;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * JVM Unit Test cho Outbox Pattern 2 giai đoạn & ChatRepository (Dev C - Tuần 4).
 *
 * Bao phủ các kịch bản cốt lõi:
 * 1. Gửi nhiều tin liên tiếp khi mất mạng rồi đồng bộ lại đúng thứ tự localSeq (và chống race-condition).
 * 2. Trùng clientTempId không gây insert đôi ở Room MessageEntity / OutboxEntity.
 * 3. Retry với exponential backoff & head-of-line preservation khi Firestore trả lỗi,
 *    đánh dấu FAILED sau MAX_RETRY_COUNT hoặc lỗi vĩnh viễn, và manual retry hoạt động lại.
 * 4. Chuyển trạng thái đơn điệu PENDING -> SENT -> DELIVERED -> SEEN (không hạ cấp khi nhận snapshot cũ).
 */
public class OutboxAndChatRepositoryTest {

    private FakeChatDao chatDao;
    private FakeMessageDao messageDao;
    private FakeOutboxDao outboxDao;
    private ExecutorService repoExecutor;

    @Before
    public void setUp() {
        chatDao = new FakeChatDao();
        messageDao = new FakeMessageDao();
        outboxDao = new FakeOutboxDao();
        repoExecutor = Executors.newSingleThreadExecutor();
    }

    @After
    public void tearDown() {
        repoExecutor.shutdownNow();
    }

    @Test
    public void sendMultipleMessagesOfflineThenReconnectSyncsInLocalSeqOrder() throws Exception {
        final String chatId = "chat_offline_burst";
        final int count = 5;
        final CountDownLatch enqueueLatch = new CountDownLatch(count);

        ChatRepository repository = new ChatRepository(
                chatDao,
                messageDao,
                outboxDao,
                repoExecutor,
                enqueueLatch::countDown,
                "user_self"
        );

        List<String> sentIds = new ArrayList<>();
        for (int i = 1; i <= count; i++) {
            sentIds.add(repository.sendTextMessage(chatId, "Tin nhan offline #" + i));
        }

        assertTrue("All offline sends should finish Phase 1 enqueue",
                enqueueLatch.await(5, TimeUnit.SECONDS));

        // Kiểm tra giai đoạn 1 (Offline): 5 bản ghi PENDING với localSeq 1..5
        assertEquals(count, outboxDao.getPendingCountSync());
        for (int i = 0; i < count; i++) {
            String id = sentIds.get(i);
            MessageEntity msg = messageDao.getMessageByIdSync(id);
            OutboxEntity outbox = outboxDao.getByClientTempIdSync(id);
            assertNotNull(msg);
            assertNotNull(outbox);
            assertEquals("PENDING", msg.getStatus());
            assertEquals("PENDING", outbox.getStatus());
            assertEquals(i + 1L, msg.getLocalSeq());
            assertEquals(i + 1L, outbox.getLocalSeq());
        }

        // Giả lập có mạng trở lại: OutboxWorker đẩy lên Firestore theo thứ tự localSeq
        List<String> deliveredOrder = new ArrayList<>();
        List<Long> deliveredSeqs = new ArrayList<>();
        OutboxWorker.RemoteSender recordingSender = new OutboxWorker.RemoteSender() {
            @Override
            public void sendTextMessage(@NonNull MessageEntity message, @NonNull OutboxEntity outbox) {
                deliveredOrder.add(outbox.getClientTempId());
                deliveredSeqs.add(outbox.getLocalSeq());
            }

            @Override
            public boolean isPermanentError(@NonNull Exception e) {
                return false;
            }
        };

        ListenableWorker.Result result = OutboxWorker.processPendingOutbox(
                outboxDao,
                messageDao,
                recordingSender,
                () -> 1_000_000L,
                () -> false
        );

        assertEquals(ListenableWorker.Result.success(), result);
        assertEquals(sentIds, deliveredOrder);
        assertEquals(java.util.Arrays.asList(1L, 2L, 3L, 4L, 5L), deliveredSeqs);
        assertEquals(0, outboxDao.getPendingCountSync());

        for (String id : sentIds) {
            MessageEntity synced = messageDao.getMessageByIdSync(id);
            assertNotNull(synced);
            assertEquals("SENT", synced.getStatus());
        }
    }

    @Test
    public void concurrentSendsOnSameChatSerializeLocalSeqWithoutCollision() throws Exception {
        final String chatId = "chat_concurrent";
        final int threads = 12;
        final CountDownLatch startGate = new CountDownLatch(1);
        final CountDownLatch enqueuedLatch = new CountDownLatch(threads);

        ChatRepository repository = new ChatRepository(
                chatDao,
                messageDao,
                outboxDao,
                repoExecutor,
                enqueuedLatch::countDown,
                "user_self"
        );

        ExecutorService callers = Executors.newFixedThreadPool(threads);
        List<String> ids = Collections.synchronizedList(new ArrayList<>());
        for (int i = 0; i < threads; i++) {
            final int idx = i;
            callers.execute(() -> {
                try {
                    startGate.await();
                    ids.add(repository.sendTextMessage(chatId, "Concurrent #" + idx));
                } catch (InterruptedException ignored) {
                    Thread.currentThread().interrupt();
                }
            });
        }
        startGate.countDown();

        assertTrue("All concurrent sends should complete enqueue",
                enqueuedLatch.await(5, TimeUnit.SECONDS));
        callers.shutdownNow();

        assertEquals(threads, ids.size());
        Set<Long> uniqueSeqs = new HashSet<>();
        for (String id : ids) {
            MessageEntity msg = messageDao.getMessageByIdSync(id);
            assertNotNull(msg);
            uniqueSeqs.add(msg.getLocalSeq());
        }
        assertEquals("Every message in same chat must receive a distinct localSeq",
                threads, uniqueSeqs.size());
        for (long seq = 1L; seq <= threads; seq++) {
            assertTrue("Missing localSeq=" + seq, uniqueSeqs.contains(seq));
        }
    }

    @Test
    public void duplicateClientTempIdDoesNotDoubleInsert() {
        final String chatId = "chat_dedup";
        final String clientTempId = "temp-uuid-fixed-001";

        MessageEntity firstMsg = new MessageEntity(
                clientTempId, clientTempId, chatId, "user_self", "Tôi",
                "Xin chào", 10_000L, "PENDING", 0L, 0, 0L
        );
        OutboxEntity firstOutbox = new OutboxEntity(
                clientTempId, chatId, 0L, "SEND_TEXT",
                "Xin chào", "PENDING", 0, 0L, 0L
        );

        long seq1 = messageDao.enqueueOutgoingMessageAtomic(chatDao, outboxDao, firstMsg, firstOutbox);
        assertEquals(1L, seq1);
        assertEquals(1, messageDao.countByChat(chatId));
        assertEquals(1, outboxDao.getAll().size());

        // Cố tình chèn lại cùng clientTempId (trùng Outbox + trùng Message)
        MessageEntity duplicateMsg = new MessageEntity(
                clientTempId, clientTempId, chatId, "user_self", "Tôi",
                "Xin chào", 10_001L, "PENDING", 0L, 0, 0L
        );
        OutboxEntity duplicateOutbox = new OutboxEntity(
                clientTempId, chatId, 0L, "SEND_TEXT",
                "Xin chào", "PENDING", 0, 0L, 0L
        );
        messageDao.enqueueOutgoingMessageAtomic(chatDao, outboxDao, duplicateMsg, duplicateOutbox);

        assertEquals("Duplicate clientTempId must not create 2 messages",
                1, messageDao.countByChat(chatId));
        assertEquals("Duplicate clientTempId must not create 2 outbox rows",
                1, outboxDao.getAll().size());

        // Khi SnapshotListener trả về document từ Firestore (localSeq=0), merge không tạo bản ghi đôi
        // và vẫn giữ nguyên localSeq cục bộ
        MessageEntity remoteSnapshot = new MessageEntity(
                clientTempId, clientTempId, chatId, "user_self", "Tôi",
                "Xin chào", 10_500L, "SENT", 0L, 0, 0L
        );
        messageDao.upsertFromFirestoreAtomic(Collections.singletonList(remoteSnapshot));

        assertEquals(1, messageDao.countByChat(chatId));
        MessageEntity merged = messageDao.getMessageByIdSync(clientTempId);
        assertNotNull(merged);
        assertEquals("SENT", merged.getStatus());
        assertEquals(2L, merged.getLocalSeq());
    }

    @Test
    public void transientFirestoreErrorRetriesWithBackoffAndPreservesHeadOfLineOrder() throws Exception {
        final String chatId = "chat_retry_order";
        final CountDownLatch enqueueLatch = new CountDownLatch(2);

        ChatRepository repository = new ChatRepository(
                chatDao,
                messageDao,
                outboxDao,
                repoExecutor,
                enqueueLatch::countDown,
                "user_self"
        );

        String id1 = repository.sendTextMessage(chatId, "Tin so 1");
        String id2 = repository.sendTextMessage(chatId, "Tin so 2");
        assertTrue(enqueueLatch.await(5, TimeUnit.SECONDS));

        final AtomicLong fakeNow = new AtomicLong(10_000L);
        final AtomicInteger attemptsForId1 = new AtomicInteger(0);
        final List<String> sentSuccessOrder = new ArrayList<>();

        OutboxWorker.RemoteSender flakySender = new OutboxWorker.RemoteSender() {
            @Override
            public void sendTextMessage(@NonNull MessageEntity message, @NonNull OutboxEntity outbox) {
                if (id1.equals(outbox.getClientTempId()) && attemptsForId1.getAndIncrement() == 0) {
                    throw new RuntimeException("Simulated UNAVAILABLE");
                }
                sentSuccessOrder.add(outbox.getClientTempId());
            }

            @Override
            public boolean isPermanentError(@NonNull Exception e) {
                return false;
            }
        };

        // Lần 1: id1 lỗi -> phải chặn id2 (head-of-line) để không đảo thứ tự
        ListenableWorker.Result firstRun = OutboxWorker.processPendingOutbox(
                outboxDao, messageDao, flakySender, fakeNow::get, () -> false
        );
        assertEquals(ListenableWorker.Result.retry(), firstRun);
        assertTrue("Message #2 must NOT bypass failed Message #1", sentSuccessOrder.isEmpty());

        OutboxEntity outbox1 = outboxDao.getByClientTempIdSync(id1);
        MessageEntity msg1 = messageDao.getMessageByIdSync(id1);
        assertNotNull(outbox1);
        assertNotNull(msg1);
        assertEquals("RETRY", outbox1.getStatus());
        assertEquals(1, outbox1.getRetryCount());
        assertEquals(10_000L + OutboxWorker.computeBackoffMillis(1), outbox1.getNextRetryAt());
        assertEquals("PENDING", msg1.getStatus());
        assertEquals(1, msg1.getRetryCount());

        // Lần 2: chưa đến nextRetryAt -> bỏ qua chưa gửi lại, trả Result.retry()
        fakeNow.set(11_000L);
        ListenableWorker.Result tooEarlyRun = OutboxWorker.processPendingOutbox(
                outboxDao, messageDao, flakySender, fakeNow::get, () -> false
        );
        assertEquals(ListenableWorker.Result.retry(), tooEarlyRun);
        assertTrue(sentSuccessOrder.isEmpty());

        // Lần 3: qua mốc backoff -> gửi id1 trước rồi mới tới id2
        fakeNow.set(outbox1.getNextRetryAt() + 1L);
        ListenableWorker.Result recoveredRun = OutboxWorker.processPendingOutbox(
                outboxDao, messageDao, flakySender, fakeNow::get, () -> false
        );
        assertEquals(ListenableWorker.Result.success(), recoveredRun);
        assertEquals(java.util.Arrays.asList(id1, id2), sentSuccessOrder);
        assertEquals(0, outboxDao.getPendingCountSync());
    }

    @Test
    public void maxRetriesAndPermanentErrorMarkFailedAndManualRetryRecovers() throws Exception {
        final String chatId = "chat_failed_retry";
        final CountDownLatch initialEnqueue = new CountDownLatch(1);
        final CountDownLatch manualRetrySignal = new CountDownLatch(1);
        final AtomicInteger enqueueCalls = new AtomicInteger(0);

        ChatRepository repository = new ChatRepository(
                chatDao,
                messageDao,
                outboxDao,
                repoExecutor,
                () -> {
                    if (enqueueCalls.getAndIncrement() == 0) {
                        initialEnqueue.countDown();
                    } else {
                        manualRetrySignal.countDown();
                    }
                },
                "user_self"
        );

        String id = repository.sendTextMessage(chatId, "Tin hay loi");
        assertTrue(initialEnqueue.await(5, TimeUnit.SECONDS));

        AtomicLong fakeNow = new AtomicLong(1_000L);
        OutboxWorker.RemoteSender alwaysTransientFail = new OutboxWorker.RemoteSender() {
            @Override
            public void sendTextMessage(@NonNull MessageEntity message, @NonNull OutboxEntity outbox) {
                throw new RuntimeException("Network timeout");
            }

            @Override
            public boolean isPermanentError(@NonNull Exception e) {
                return false;
            }
        };

        for (int attempt = 1; attempt < OutboxWorker.MAX_RETRY_COUNT; attempt++) {
            ListenableWorker.Result res = OutboxWorker.processPendingOutbox(
                    outboxDao, messageDao, alwaysTransientFail, fakeNow::get, () -> false
            );
            assertEquals(ListenableWorker.Result.retry(), res);
            OutboxEntity item = outboxDao.getByClientTempIdSync(id);
            assertNotNull(item);
            assertEquals("RETRY", item.getStatus());
            assertEquals(attempt, item.getRetryCount());
            fakeNow.set(item.getNextRetryAt() + 1L);
        }

        // Lần thứ MAX_RETRY_COUNT (5) -> chuyển FAILED, Worker kết thúc
        ListenableWorker.Result finalFailRes = OutboxWorker.processPendingOutbox(
                outboxDao, messageDao, alwaysTransientFail, fakeNow::get, () -> false
        );
        assertEquals(ListenableWorker.Result.success(), finalFailRes);

        OutboxEntity failedOutbox = outboxDao.getByClientTempIdSync(id);
        MessageEntity failedMsg = messageDao.getMessageByIdSync(id);
        assertNotNull(failedOutbox);
        assertNotNull(failedMsg);
        assertEquals("FAILED", failedOutbox.getStatus());
        assertEquals(OutboxWorker.MAX_RETRY_COUNT, failedOutbox.getRetryCount());
        assertEquals("FAILED", failedMsg.getStatus());

        // Người dùng bấm nút Retry thủ công -> reset PENDING & retryCount=0 rồi gửi thành công
        repository.retryFailedMessage(id);
        assertTrue(manualRetrySignal.await(5, TimeUnit.SECONDS));

        OutboxEntity resetOutbox = outboxDao.getByClientTempIdSync(id);
        assertNotNull(resetOutbox);
        assertEquals("PENDING", resetOutbox.getStatus());
        assertEquals(0, resetOutbox.getRetryCount());

        ListenableWorker.Result recovered = OutboxWorker.processPendingOutbox(
                outboxDao,
                messageDao,
                new OutboxWorker.RemoteSender() {
                    @Override
                    public void sendTextMessage(@NonNull MessageEntity message, @NonNull OutboxEntity outbox) {
                        // Thành công
                    }

                    @Override
                    public boolean isPermanentError(@NonNull Exception e) {
                        return false;
                    }
                },
                fakeNow::get,
                () -> false
        );
        assertEquals(ListenableWorker.Result.success(), recovered);
        assertNull(outboxDao.getByClientTempIdSync(id));
        assertEquals("SENT", messageDao.getMessageByIdSync(id).getStatus());
    }

    @Test
    public void permanentFirestoreErrorMarksFailedImmediatelyWithoutRetry() throws Exception {
        final String chatId = "chat_perm_error";
        final CountDownLatch enqueueLatch = new CountDownLatch(1);

        ChatRepository repository = new ChatRepository(
                chatDao,
                messageDao,
                outboxDao,
                repoExecutor,
                enqueueLatch::countDown,
                "user_self"
        );

        String id = repository.sendTextMessage(chatId, "Tin bi tu choi quyen");
        assertTrue(enqueueLatch.await(5, TimeUnit.SECONDS));

        ListenableWorker.Result res = OutboxWorker.processPendingOutbox(
                outboxDao,
                messageDao,
                new OutboxWorker.RemoteSender() {
                    @Override
                    public void sendTextMessage(@NonNull MessageEntity message, @NonNull OutboxEntity outbox) {
                        throw new SecurityException("PERMISSION_DENIED");
                    }

                    @Override
                    public boolean isPermanentError(@NonNull Exception e) {
                        return e instanceof SecurityException;
                    }
                },
                () -> 2_000L,
                () -> false
        );

        assertEquals(ListenableWorker.Result.success(), res);
        OutboxEntity failedOutbox = outboxDao.getByClientTempIdSync(id);
        MessageEntity failedMsg = messageDao.getMessageByIdSync(id);
        assertNotNull(failedOutbox);
        assertNotNull(failedMsg);
        assertEquals("FAILED", failedOutbox.getStatus());
        assertEquals(1, failedOutbox.getRetryCount());
        assertEquals("FAILED", failedMsg.getStatus());
        assertEquals(0, outboxDao.getPendingCountSync());
    }

    @Test
    public void statusLifecycleTransitionsMonotonicallyPendingToSentToDeliveredToSeen() throws Exception {
        final String chatId = "chat_status_lifecycle";
        final CountDownLatch enqueueLatch = new CountDownLatch(1);

        ChatRepository repository = new ChatRepository(
                chatDao,
                messageDao,
                outboxDao,
                repoExecutor,
                enqueueLatch::countDown,
                "user_self"
        );

        String msgId = repository.sendTextMessage(chatId, "Kiểm tra 4 trạng thái");
        assertTrue(enqueueLatch.await(5, TimeUnit.SECONDS));

        // 1. PENDING
        assertEquals("PENDING", messageDao.getMessageByIdSync(msgId).getStatus());

        // 2. SENT (sau khi OutboxWorker đẩy thành công)
        OutboxWorker.processPendingOutbox(
                outboxDao,
                messageDao,
                new OutboxWorker.RemoteSender() {
                    @Override
                    public void sendTextMessage(@NonNull MessageEntity message, @NonNull OutboxEntity outbox) {
                        // Success
                    }

                    @Override
                    public boolean isPermanentError(@NonNull Exception e) {
                        return false;
                    }
                },
                () -> 5_000L,
                () -> false
        );
        assertEquals("SENT", messageDao.getMessageByIdSync(msgId).getStatus());

        // 3. DELIVERED
        repository.updateMessageStatus(msgId, "DELIVERED");
        flushExecutor(repoExecutor);
        assertEquals("DELIVERED", messageDao.getMessageByIdSync(msgId).getStatus());

        // Snapshot cũ (SENT) không được phép hạ cấp DELIVERED
        MessageEntity staleSnapshot = new MessageEntity(
                msgId, msgId, chatId, "user_self", "Tôi",
                "Kiểm tra 4 trạng thái", 5_000L, "SENT", 0L, 0, 0L
        );
        messageDao.upsertFromFirestoreAtomic(Collections.singletonList(staleSnapshot));
        assertEquals("DELIVERED", messageDao.getMessageByIdSync(msgId).getStatus());

        // 4. SEEN
        repository.updateMessageStatus(msgId, "SEEN");
        flushExecutor(repoExecutor);
        assertEquals("SEEN", messageDao.getMessageByIdSync(msgId).getStatus());

        // Không hạ cấp SEEN về DELIVERED hoặc SENT
        repository.updateMessageStatus(msgId, "DELIVERED");
        repository.updateMessageStatus(msgId, "SENT");
        flushExecutor(repoExecutor);
        assertEquals("SEEN", messageDao.getMessageByIdSync(msgId).getStatus());

        // Kiểm tra thêm markChatMessagesAsSeen với tin nhắn đến từ người khác
        ChatEntity chat = chatDao.getChatByIdSync(chatId);
        assertNotNull(chat);
        chat.setUnreadCount(2);
        chatDao.update(chat);

        MessageEntity incoming1 = new MessageEntity(
                "incoming_1", "incoming_1", chatId, "user_other", "Bạn B",
                "Chào bạn", 6_000L, "DELIVERED", 0L, 0, 0L
        );
        MessageEntity incoming2 = new MessageEntity(
                "incoming_2", "incoming_2", chatId, "user_other", "Bạn B",
                "Khỏe không?", 7_000L, "SENT", 0L, 0, 0L
        );
        messageDao.insertAll(java.util.Arrays.asList(incoming1, incoming2));

        repository.markChatMessagesAsSeen(chatId);
        flushExecutor(repoExecutor);

        assertEquals("SEEN", messageDao.getMessageByIdSync("incoming_1").getStatus());
        assertEquals("SEEN", messageDao.getMessageByIdSync("incoming_2").getStatus());
        assertEquals(0, chatDao.getChatByIdSync(chatId).getUnreadCount());
    }

    private static void flushExecutor(@NonNull ExecutorService executor) throws Exception {
        CountDownLatch barrier = new CountDownLatch(1);
        executor.execute(barrier::countDown);
        assertTrue(barrier.await(5, TimeUnit.SECONDS));
    }

    // ── In-memory Fake DAOs (chạy trực tiếp trên JVM không cần Robolectric) ──

    private static final class FakeChatDao implements ChatDao {
        private final Map<String, ChatEntity> store = new LinkedHashMap<>();

        @Override
        public LiveData<List<ChatEntity>> getAllActiveChats() {
            return new MutableLiveData<>(new ArrayList<>(store.values()));
        }

        @Override
        public LiveData<List<ChatEntity>> getWorkChats() {
            return new MutableLiveData<>(Collections.emptyList());
        }

        @Override
        public LiveData<List<ChatEntity>> getUnreadChats() {
            return new MutableLiveData<>(Collections.emptyList());
        }

        @Override
        public LiveData<List<ChatEntity>> getArchivedChats() {
            return new MutableLiveData<>(Collections.emptyList());
        }

        @Override
        public LiveData<ChatEntity> getChatById(String chatId) {
            return new MutableLiveData<>(store.get(chatId));
        }

        @Override
        public synchronized void updateSecureMode(String chatId, boolean enabled, long updatedAt) {
            ChatEntity chat = store.get(chatId);
            if (chat != null) {
                chat.setSecureMode(enabled);
                chat.setUpdatedAt(updatedAt);
            }
        }

        @Override
        public synchronized void updateAdminOnlyTasks(String chatId, boolean enabled, long updatedAt) {
            ChatEntity chat = store.get(chatId);
            if (chat != null) {
                chat.setAdminOnlyTasks(enabled);
                chat.setUpdatedAt(updatedAt);
            }
        }

        @Override
        public synchronized void updateNoForward(String chatId, boolean enabled, long updatedAt) {
            ChatEntity chat = store.get(chatId);
            if (chat != null) {
                chat.setNoForward(enabled);
                chat.setUpdatedAt(updatedAt);
            }
        }

        @Override
        public synchronized void updateDirectChatPeerProfile(String chatId, String title, String avatarUrl) {
            ChatEntity chat = store.get(chatId);
            if (chat != null && "DIRECT".equals(chat.getType())) {
                chat.setTitle(title);
                chat.setAvatarUrl(avatarUrl);
            }
        }

        @Override
        public synchronized ChatEntity getChatByIdSync(String chatId) {
            return store.get(chatId);
        }

        @Override
        public synchronized void insert(ChatEntity chat) {
            store.put(chat.getChatId(), chat);
        }

        @Override
        public synchronized void insertAll(List<ChatEntity> chats) {
            for (ChatEntity chat : chats) {
                store.put(chat.getChatId(), chat);
            }
        }

        @Override
        public synchronized void update(ChatEntity chat) {
            store.put(chat.getChatId(), chat);
        }

        @Override
        public synchronized void delete(ChatEntity chat) {
            store.remove(chat.getChatId());
        }

        @Override
        public synchronized void updatePinStatus(String chatId, boolean isPinned) {
            ChatEntity chat = store.get(chatId);
            if (chat != null) chat.setPinned(isPinned);
        }

        @Override
        public synchronized void updateMuteStatus(String chatId, boolean isMuted) {
            ChatEntity chat = store.get(chatId);
            if (chat != null) chat.setMuted(isMuted);
        }

        @Override
        public synchronized void updateMuteWithExpiry(String chatId, boolean isMuted, long mutedUntil) {
            ChatEntity chat = store.get(chatId);
            if (chat != null) {
                chat.setMuted(isMuted);
                chat.setMutedUntil(mutedUntil);
            }
        }

        @Override
        public synchronized int unmuteExpiredChats(long nowMs) {
            int count = 0;
            for (ChatEntity chat : store.values()) {
                if (chat.isMuted() && chat.getMutedUntil() > 0L && chat.getMutedUntil() <= nowMs) {
                    chat.setMuted(false);
                    chat.setMutedUntil(0L);
                    count++;
                }
            }
            return count;
        }

        @Override
        public synchronized void deleteById(String chatId) {
            store.remove(chatId);
        }

        @Override
        public synchronized void updateArchiveStatus(String chatId, boolean isArchived) {
            ChatEntity chat = store.get(chatId);
            if (chat != null) chat.setArchived(isArchived);
        }

        @Override
        public synchronized void updateWorkTabStatus(String chatId, boolean isWorkTab) {
            ChatEntity chat = store.get(chatId);
            if (chat != null) chat.setWorkTab(isWorkTab);
        }

        @Override
        public synchronized void updateUnreadCount(String chatId, int unreadCount) {
            ChatEntity chat = store.get(chatId);
            if (chat != null) chat.setUnreadCount(unreadCount);
        }

        @Override
        public synchronized void updateLastMessagePreviewIfLatest(String chatId, long messageTimestamp, String recalledPreview) {
            ChatEntity chat = store.get(chatId);
            if (chat != null && chat.getLastMessageTimestamp() <= messageTimestamp) {
                chat.setLastMessagePreview(recalledPreview);
            }
        }

        @Override
        public synchronized List<ChatEntity> getForwardableChatsSync(String currentUserId, String excludeChatId) {
            List<ChatEntity> result = new ArrayList<>();
            for (ChatEntity chat : store.values()) {
                if (!chat.isArchived() && !chat.getChatId().equals(excludeChatId)) {
                    result.add(chat);
                }
            }
            return result;
        }
    }

    private static final class FakeMessageDao implements MessageDao {
        private final Map<String, MessageEntity> store = new LinkedHashMap<>();

        synchronized int countByChat(String chatId) {
            int count = 0;
            for (MessageEntity msg : store.values()) {
                if (chatId.equals(msg.getChatId())) {
                    count++;
                }
            }
            return count;
        }

        @Override
        public LiveData<List<MessageEntity>> getMessagesForChat(String chatId) {
            return new MutableLiveData<>(Collections.emptyList());
        }

        @Override
        public PagingSource<Integer, MessageEntity> getMessagesPagingSource(String chatId) {
            return null;
        }

        @Override
        public synchronized Long getOldestSyncedTimestampSync(String chatId) {
            Long min = null;
            for (MessageEntity msg : store.values()) {
                if (chatId.equals(msg.getChatId()) && MessageDao.statusRank(msg.getStatus()) >= 2) {
                    if (min == null || msg.getTimestamp() < min) {
                        min = msg.getTimestamp();
                    }
                }
            }
            return min;
        }

        @Override
        public synchronized List<MessageEntity> getVisibleAlbumItemsSync(String chatId, String albumId) {
            List<MessageEntity> result = new ArrayList<>();
            for (MessageEntity msg : store.values()) {
                if (chatId.equals(msg.getChatId()) && albumId.equals(msg.getAlbumId()) && !msg.isRecalled()) {
                    result.add(msg);
                }
            }
            return result;
        }

        @Override
        public synchronized MessageEntity getLatestVisibleMessageSync(String chatId) {
            MessageEntity best = null;
            for (MessageEntity msg : store.values()) {
                if (chatId.equals(msg.getChatId())
                        && (best == null || msg.getTimestamp() > best.getTimestamp())) {
                    best = msg;
                }
            }
            return best;
        }

        @Override
        public synchronized long getMaxLocalSeqSync(String chatId) {
            long max = 0L;
            for (MessageEntity msg : store.values()) {
                if (chatId.equals(msg.getChatId()) && msg.getLocalSeq() > max) {
                    max = msg.getLocalSeq();
                }
            }
            return max;
        }

        @Override
        public synchronized void updateReplyPreviewForRecalledMessage(String chatId, String messageId, String recalledPreview) {
            for (MessageEntity msg : store.values()) {
                if (chatId.equals(msg.getChatId()) && messageId.equals(msg.getReplyToMessageId())) {
                    msg.setReplyToPreview(recalledPreview);
                }
            }
        }

        @Override
        public LiveData<MessageEntity> getMessageById(String messageId) {
            return new MutableLiveData<>(store.get(messageId));
        }

        @Override
        public synchronized MessageEntity getMessageByIdSync(String messageId) {
            return store.get(messageId);
        }

        @Override
        public synchronized List<MessageEntity> getUnseenIncomingMessagesSync(String chatId, String currentUserId) {
            List<MessageEntity> res = new ArrayList<>();
            for (MessageEntity msg : store.values()) {
                if (chatId.equals(msg.getChatId())
                        && !currentUserId.equals(msg.getSenderId())
                        && ("SENT".equals(msg.getStatus()) || "DELIVERED".equals(msg.getStatus()))) {
                    res.add(msg);
                }
            }
            return res;
        }

        @Override
        public synchronized void markRecalled(String messageId) {
            MessageEntity msg = store.get(messageId);
            if (msg != null) {
                msg.setRecalled(true);
            }
        }

        @Override
        public synchronized void updateDocPinned(String messageId, boolean pinned) {
            MessageEntity msg = store.get(messageId);
            if (msg != null) {
                msg.setDocPinned(pinned);
            }
        }

        @Override
        public synchronized int countPinnedDocsSync(String chatId) {
            int count = 0;
            for (MessageEntity msg : store.values()) {
                if (chatId.equals(msg.getChatId()) && "FILE".equals(msg.getType())
                        && msg.isDocPinned() && !msg.isRecalled()) {
                    count++;
                }
            }
            return count;
        }

        @Override
        public synchronized void updateReactions(String messageId, String reactionsJson) {
            MessageEntity msg = store.get(messageId);
            if (msg != null) {
                msg.setReactionsJson(reactionsJson);
            }
        }

        @Override
        public synchronized void updateEditedContent(String messageId, String content, boolean isEdited) {
            MessageEntity msg = store.get(messageId);
            if (msg != null && !msg.isRecalled()) {
                msg.setContent(content);
                msg.setEdited(isEdited);
            }
        }

        @Override
        public synchronized int countActiveReferencesByMediaId(String mediaId) {
            int count = 0;
            for (MessageEntity msg : store.values()) {
                if (mediaId != null && mediaId.equals(msg.getMediaId()) && !msg.isRecalled()) {
                    count++;
                }
            }
            return count;
        }

        @Override
        public LiveData<List<MessageEntity>> observeSharedMediaByType(String chatId, String type) {
            return new MutableLiveData<>(Collections.emptyList());
        }

        @Override
        public LiveData<List<MessageEntity>> observeTextMessagesWithLinks(String chatId, String keyword1, String keyword2) {
            return new MutableLiveData<>(Collections.emptyList());
        }

        @Override
        public synchronized List<MessageEntity> searchMessagesInChatSync(String chatId, String query) {
            List<MessageEntity> res = new ArrayList<>();
            if (query == null || query.isEmpty()) {
                return res;
            }
            String lower = query.toLowerCase();
            for (MessageEntity msg : store.values()) {
                if (chatId.equals(msg.getChatId()) && !msg.isRecalled()
                        && msg.getContent() != null && msg.getContent().toLowerCase().contains(lower)) {
                    res.add(msg);
                }
            }
            return res;
        }

        @Override
        public synchronized void updateLocalCachePath(String messageId, String localCachePath) {
            MessageEntity msg = store.get(messageId);
            if (msg != null) {
                msg.setLocalCachePath(localCachePath);
            }
        }

        @Override
        public synchronized void insert(MessageEntity message) {
            store.put(message.getMessageId(), message);
        }

        @Override
        public synchronized void insertAll(List<MessageEntity> messages) {
            for (MessageEntity message : messages) {
                store.put(message.getMessageId(), message);
            }
        }

        @Override
        public synchronized void update(MessageEntity message) {
            store.put(message.getMessageId(), message);
        }

        @Override
        public synchronized void delete(MessageEntity message) {
            store.remove(message.getMessageId());
        }

        @Override
        public synchronized void deleteMessagesByChat(String chatId) {
            store.values().removeIf(msg -> chatId.equals(msg.getChatId()));
        }

        @Override
        public synchronized void updateStatus(String messageId, String status) {
            MessageEntity msg = store.get(messageId);
            if (msg != null) {
                msg.setStatus(status);
            }
        }

        @Override
        public synchronized void updateOutboxAttempt(String messageId,
                                                    String status,
                                                    int retryCount,
                                                    long lastAttemptTimestamp) {
            MessageEntity msg = store.get(messageId);
            if (msg != null) {
                msg.setStatus(status);
                msg.setRetryCount(retryCount);
                msg.setLastAttemptTimestamp(lastAttemptTimestamp);
            }
        }
    }

    private static final class FakeOutboxDao implements OutboxDao {
        private final Map<String, OutboxEntity> byClientTempId = new HashMap<>();
        private long autoIncrementId = 1L;

        @Override
        public synchronized long insert(OutboxEntity outbox) {
            if (outbox.getId() <= 0L) {
                outbox.setId(autoIncrementId++);
            }
            byClientTempId.put(outbox.getClientTempId(), outbox);
            return outbox.getId();
        }

        @Override
        public synchronized List<OutboxEntity> getAll() {
            return new ArrayList<>(byClientTempId.values());
        }

        @Override
        public synchronized List<OutboxEntity> getRunnableItemsOrderedSync() {
            List<OutboxEntity> result = new ArrayList<>();
            for (OutboxEntity item : byClientTempId.values()) {
                String status = item.getStatus();
                if ("PENDING".equals(status) || "RETRY".equals(status) || "IN_PROGRESS".equals(status)) {
                    result.add(item);
                }
            }
            result.sort(Comparator.comparing(OutboxEntity::getChatId)
                    .thenComparingLong(OutboxEntity::getLocalSeq));
            return result;
        }

        @Override
        public synchronized OutboxEntity getByClientTempIdSync(String clientTempId) {
            return byClientTempId.get(clientTempId);
        }

        @Override
        public synchronized long getMaxLocalSeqSync(String chatId) {
            long max = 0L;
            for (OutboxEntity item : byClientTempId.values()) {
                if (chatId.equals(item.getChatId()) && item.getLocalSeq() > max) {
                    max = item.getLocalSeq();
                }
            }
            return max;
        }

        @Override
        public synchronized void updateAttemptState(String clientTempId,
                                                   String status,
                                                   int retryCount,
                                                   long lastAttemptTimestamp,
                                                   long nextRetryAt) {
            OutboxEntity item = byClientTempId.get(clientTempId);
            if (item != null) {
                item.setStatus(status);
                item.setRetryCount(retryCount);
                item.setLastAttemptTimestamp(lastAttemptTimestamp);
                item.setNextRetryAt(nextRetryAt);
            }
        }

        @Override
        public synchronized void deleteByClientTempId(String clientTempId) {
            byClientTempId.remove(clientTempId);
        }

        @Override
        public synchronized int getPendingCountSync() {
            int count = 0;
            for (OutboxEntity item : byClientTempId.values()) {
                String status = item.getStatus();
                if ("PENDING".equals(status) || "RETRY".equals(status) || "IN_PROGRESS".equals(status)) {
                    count++;
                }
            }
            return count;
        }

        @Override
        public synchronized void delete(OutboxEntity outbox) {
            byClientTempId.remove(outbox.getClientTempId());
        }

        @Override
        public synchronized void deleteById(long id) {
            byClientTempId.values().removeIf(item -> item.getId() == id);
        }
    }
}
