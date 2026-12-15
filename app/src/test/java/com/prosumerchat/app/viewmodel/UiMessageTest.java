package com.prosumerchat.app.viewmodel;

import static org.junit.Assert.assertEquals;

import com.google.firebase.firestore.FirebaseFirestoreException;
import com.prosumerchat.app.R;
import com.prosumerchat.app.data.remote.firebase.FriendDataSource;

import org.junit.Test;

/**
 * UiMessageTest — lỗi hạ tầng Firestore không được hiển thị thành thông báo nghiệp vụ mặc định.
 * (Lỗi cũ: PERMISSION_DENIED khi mở chat lần đầu hiện "chỉ nhắn được sau khi kết bạn".)
 */
public class UiMessageTest {

    @Test
    public void permissionDenied_mapsToNotAuthorized_notFallback() {
        FirebaseFirestoreException error = new FirebaseFirestoreException(
                "Missing or insufficient permissions.",
                FirebaseFirestoreException.Code.PERMISSION_DENIED);

        UiMessage message = UiMessage.fromError(error, R.string.public_profile_message_friends_only);

        assertEquals(R.string.friends_error_not_authorized, message.getResIdForTest());
    }

    @Test
    public void unavailable_mapsToNetworkError() {
        FirebaseFirestoreException error = new FirebaseFirestoreException(
                "offline", FirebaseFirestoreException.Code.UNAVAILABLE);

        UiMessage message = UiMessage.fromError(error, R.string.public_profile_message_friends_only);

        assertEquals(R.string.error_network, message.getResIdForTest());
    }

    @Test
    public void notFriendsCode_stillMapsToFriendsOnly() {
        UiMessage message = UiMessage.fromError(
                new IllegalStateException(FriendDataSource.ERR_NOT_FRIENDS), R.string.error_network);

        assertEquals(R.string.public_profile_message_friends_only, message.getResIdForTest());
    }

    @Test
    public void unknownError_usesFallback() {
        UiMessage message = UiMessage.fromError(
                new RuntimeException("boom"), R.string.public_profile_message_friends_only);

        assertEquals(R.string.public_profile_message_friends_only, message.getResIdForTest());
    }
}
