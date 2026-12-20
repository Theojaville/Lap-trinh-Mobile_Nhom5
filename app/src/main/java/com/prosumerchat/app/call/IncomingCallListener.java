package com.prosumerchat.app.call;

import android.content.Context;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.firestore.ListenerRegistration;
import com.prosumerchat.app.call.model.CallSession;

/**
 * IncomingCallListener — Lắng nghe cuộc gọi đến realtime qua Firestore khi người dùng đang đăng nhập.
 * Gắn theo FirebaseAuth.AuthStateListener trong ChatApplication.
 */
public class IncomingCallListener {

    private static final String TAG = "IncomingCallListener";

    public interface IncomingCallDispatcher {
        void onIncomingCall(@NonNull Context context, @NonNull CallSession session);
    }

    private static volatile IncomingCallListener INSTANCE;

    private final Object lock = new Object();
    private boolean initialized = false;
    @Nullable
    private Context appContext;
    @Nullable
    private String listeningUid;
    @Nullable
    private ListenerRegistration registration;
    @Nullable
    private IncomingCallDispatcher dispatcher;

    public static IncomingCallListener getInstance() {
        if (INSTANCE == null) {
            synchronized (IncomingCallListener.class) {
                if (INSTANCE == null) {
                    INSTANCE = new IncomingCallListener();
                }
            }
        }
        return INSTANCE;
    }

    private IncomingCallListener() {
    }

    public void setDispatcher(@Nullable IncomingCallDispatcher dispatcher) {
        synchronized (lock) {
            this.dispatcher = dispatcher;
        }
    }

    public void initialize(@NonNull Context context) {
        synchronized (lock) {
            this.appContext = context.getApplicationContext();
            if (initialized) {
                return;
            }
            initialized = true;
        }

        try {
            FirebaseAuth.getInstance().addAuthStateListener(auth -> {
                FirebaseUser user = auth.getCurrentUser();
                String newUid = user != null ? user.getUid() : null;
                updateListeningUser(newUid);
            });
        } catch (Exception e) {
            Log.w(TAG, "Unable to attach AuthStateListener", e);
        }
    }

    public void stop() {
        updateListeningUser(null);
    }

    private void updateListeningUser(@Nullable String newUid) {
        synchronized (lock) {
            if (newUid != null && newUid.equals(listeningUid) && registration != null) {
                return;
            }
            if (registration != null) {
                registration.remove();
                registration = null;
            }
            listeningUid = newUid;
            if (newUid == null || newUid.isEmpty()) {
                return;
            }
            registration = CallSignalingRepository.getInstance().listenIncomingCalls(newUid, session -> {
                Context ctx;
                IncomingCallDispatcher target;
                synchronized (lock) {
                    ctx = appContext;
                    target = dispatcher;
                }
                if (ctx != null && target != null) {
                    target.onIncomingCall(ctx, session);
                }
            });
        }
    }
}
