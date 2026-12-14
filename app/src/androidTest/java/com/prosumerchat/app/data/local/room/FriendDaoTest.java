package com.prosumerchat.app.data.local.room;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import androidx.room.Room;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

/** Test DAO trên Room in-memory (SQLite thường, không SQLCipher) — mỗi test DB sạch. */
@RunWith(AndroidJUnit4.class)
public class FriendDaoTest {

    private AppDatabase db;
    private FriendDao dao;

    @Before
    public void setUp() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), AppDatabase.class)
                .allowMainThreadQueries()
                .build();
        dao = db.friendDao();
    }

    @After
    public void tearDown() {
        db.close();
    }

    @Test
    public void insertThenUpdateStatus_readsBackNewStatus() {
        FriendEntity f = new FriendEntity("me", "u_an", "An", "an@mail.com", null, FriendEntity.STATUS_PENDING_SENT);
        dao.insertOrUpdate(f);

        assertEquals(FriendEntity.STATUS_PENDING_SENT, dao.getFriendshipWithUserSync("me", "u_an").getStatus());

        int rows = dao.updateFriendshipStatus(f.getFriendshipId(), FriendEntity.STATUS_ACCEPTED, 1L);
        assertEquals(1, rows);
        assertEquals(FriendEntity.STATUS_ACCEPTED, dao.getFriendshipWithUserSync("me", "u_an").getStatus());
    }

    @Test
    public void clearAllForUser_onlyDeletesThatUsersRows() {
        dao.insertOrUpdate(new FriendEntity("me", "u_an", "An", null, null, FriendEntity.STATUS_ACCEPTED));
        dao.insertOrUpdate(new FriendEntity("other", "u_an", "An", null, null, FriendEntity.STATUS_ACCEPTED));

        dao.clearAllForUser("me");

        assertNull(dao.getFriendshipWithUserSync("me", "u_an"));
        assertEquals("u_an", dao.getFriendshipWithUserSync("other", "u_an").getFriendUserId());
    }
}
