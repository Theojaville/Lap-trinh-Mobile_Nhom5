package com.prosumerchat.app.call;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.media.AudioAttributes;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Build;

import androidx.annotation.NonNull;
import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;
import androidx.core.app.Person;

import com.prosumerchat.app.R;
import com.prosumerchat.app.call.model.CallSession;
import com.prosumerchat.app.call.policy.CallStatePolicy;
import com.prosumerchat.app.ui.call.CallActionReceiver;
import com.prosumerchat.app.ui.call.InCallActivity;
import com.prosumerchat.app.ui.call.IncomingCallActivity;

/**
 * CallNotificationHelper — Kênh thông báo cuộc gọi đến (CallStyle + FLAG_INSISTENT + FullScreenIntent)
 * và thông báo cuộc gọi đang diễn ra (CallStyle.forOngoingCall).
 */
public final class CallNotificationHelper {

    public static final String CHANNEL_INCOMING_CALLS = "incoming_calls";
    public static final String CHANNEL_ACTIVE_CALLS = "active_calls";
    public static final int ONGOING_NOTIFICATION_ID = 99001;

    private CallNotificationHelper() {
    }

    public static void ensureChannels(@NonNull Context context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            return;
        }
        NotificationManager nm = context.getSystemService(NotificationManager.class);
        if (nm == null) {
            return;
        }

        if (nm.getNotificationChannel(CHANNEL_INCOMING_CALLS) == null) {
            NotificationChannel incoming = new NotificationChannel(
                    CHANNEL_INCOMING_CALLS,
                    com.prosumerchat.app.util.AppLocale.getString(context, R.string.notification_channel_incoming_calls),
                    NotificationManager.IMPORTANCE_HIGH
            );
            Uri ringtoneUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE);
            AudioAttributes attrs = new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build();
            incoming.setSound(ringtoneUri, attrs);
            incoming.enableVibration(true);
            incoming.setVibrationPattern(new long[]{0L, 600L, 400L, 600L});
            incoming.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
            nm.createNotificationChannel(incoming);
        } else {
            NotificationChannel existing = nm.getNotificationChannel(CHANNEL_INCOMING_CALLS);
            existing.setName(com.prosumerchat.app.util.AppLocale.getString(
                    context, R.string.notification_channel_incoming_calls));
            nm.createNotificationChannel(existing);
        }

        if (nm.getNotificationChannel(CHANNEL_ACTIVE_CALLS) == null) {
            NotificationChannel active = new NotificationChannel(
                    CHANNEL_ACTIVE_CALLS,
                    com.prosumerchat.app.util.AppLocale.getString(context, R.string.notification_channel_active_calls),
                    NotificationManager.IMPORTANCE_LOW
            );
            active.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
            nm.createNotificationChannel(active);
        } else {
            NotificationChannel existing = nm.getNotificationChannel(CHANNEL_ACTIVE_CALLS);
            existing.setName(com.prosumerchat.app.util.AppLocale.getString(
                    context, R.string.notification_channel_active_calls));
            nm.createNotificationChannel(existing);
        }
    }

    public static int incomingNotificationId(@NonNull String callId) {
        return 70000 + Math.abs(callId.hashCode() % 20000);
    }

    public static void showIncomingCallNotification(@NonNull Context context,
                                                  @NonNull CallSession session,
                                                  boolean isSecureChat) {
        ensureChannels(context);

        String displayName = isSecureChat
                ? context.getString(R.string.call_incoming_secure_title)
                : (!session.getCallerName().isEmpty()
                        ? session.getCallerName()
                        : context.getString(R.string.app_name));

        Person caller = new Person.Builder()
                .setName(displayName)
                .setImportant(true)
                .build();

        Intent fullScreenIntent = IncomingCallActivity.createIntent(context, session, isSecureChat);
        PendingIntent fullScreenPi = PendingIntent.getActivity(
                context,
                incomingNotificationId(session.getCallId()),
                fullScreenIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );

        // Nút Nghe PHẢI là PendingIntent.getActivity mở thẳng InCallActivity (chuẩn Android 14+ FGS)
        Intent answerIntent = InCallActivity.createAnswerIntent(context, session, isSecureChat);
        PendingIntent answerPi = PendingIntent.getActivity(
                context,
                incomingNotificationId(session.getCallId()) + 1,
                answerIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );

        Intent declineIntent = CallActionReceiver.createDeclineIntent(context, session);
        PendingIntent declinePi = PendingIntent.getBroadcast(
                context,
                incomingNotificationId(session.getCallId()) + 2,
                declineIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );

        String subtitle = session.isVideo()
                ? context.getString(R.string.call_incoming_video_subtitle)
                : context.getString(R.string.call_incoming_voice_subtitle);

        NotificationCompat.Builder builder = new NotificationCompat.Builder(context, CHANNEL_INCOMING_CALLS)
                .setSmallIcon(R.drawable.ic_phone_outline_24)
                .setContentTitle(displayName)
                .setContentText(subtitle)
                .setPriority(NotificationCompat.PRIORITY_MAX)
                .setCategory(NotificationCompat.CATEGORY_CALL)
                .setOngoing(true)
                .setAutoCancel(false)
                .setFullScreenIntent(fullScreenPi, true)
                .setContentIntent(fullScreenPi)
                .setTimeoutAfter(CallStatePolicy.INCOMING_FRESHNESS_WINDOW_MS)
                .setStyle(NotificationCompat.CallStyle.forIncomingCall(caller, declinePi, answerPi));

        Notification notification = builder.build();
        // Kênh incoming_calls tự lặp nhạc chuông tới khi người dùng nghe/từ chối/huỷ
        notification.flags |= Notification.FLAG_INSISTENT;

        try {
            NotificationManagerCompat.from(context)
                    .notify(session.getCallId(), incomingNotificationId(session.getCallId()), notification);
        } catch (SecurityException ignored) {
        }
    }

    public static void cancelIncomingCallNotification(@NonNull Context context, @NonNull String callId) {
        NotificationManagerCompat.from(context).cancel(callId, incomingNotificationId(callId));
    }

    public static boolean canUseFullScreenIntentCompat(@NonNull Context context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            return true;
        }
        NotificationManager nm = context.getSystemService(NotificationManager.class);
        return nm == null || nm.canUseFullScreenIntent();
    }

    @NonNull
    public static Notification buildOngoingCallNotification(@NonNull Context context,
                                                            @NonNull CallSession session,
                                                            @NonNull String myUid,
                                                            @NonNull String subtitle,
                                                            boolean isSecureChat) {
        ensureChannels(context);
        String peerName = isSecureChat
                ? context.getString(R.string.call_incoming_secure_title)
                : (!session.getPeerName(myUid).isEmpty()
                        ? session.getPeerName(myUid)
                        : context.getString(R.string.call_ongoing_notification_title));

        Person peer = new Person.Builder()
                .setName(peerName)
                .setImportant(true)
                .build();

        Intent openInCall = InCallActivity.createResumeIntent(context);
        PendingIntent contentPi = PendingIntent.getActivity(
                context,
                ONGOING_NOTIFICATION_ID,
                openInCall,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );

        Intent hangupIntent = CallActionReceiver.createHangupIntent(context);
        PendingIntent hangupPi = PendingIntent.getBroadcast(
                context,
                ONGOING_NOTIFICATION_ID + 1,
                hangupIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );

        return new NotificationCompat.Builder(context, CHANNEL_ACTIVE_CALLS)
                .setSmallIcon(R.drawable.ic_phone_outline_24)
                .setContentTitle(peerName)
                .setContentText(subtitle)
                .setOngoing(true)
                .setCategory(NotificationCompat.CATEGORY_CALL)
                .setContentIntent(contentPi)
                .setStyle(NotificationCompat.CallStyle.forOngoingCall(peer, hangupPi))
                .build();
    }
}
