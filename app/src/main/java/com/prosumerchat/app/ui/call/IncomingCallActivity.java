package com.prosumerchat.app.ui.call;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.KeyguardManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.WindowManager;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;

import com.bumptech.glide.Glide;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.firestore.ListenerRegistration;
import com.prosumerchat.app.R;
import com.prosumerchat.app.call.CallSignalingRepository;
import com.prosumerchat.app.call.IncomingCallHandler;
import com.prosumerchat.app.call.model.CallSession;
import com.prosumerchat.app.call.model.CallStatus;
import com.prosumerchat.app.call.model.CallType;
import com.prosumerchat.app.databinding.ActivityIncomingCallBinding;

import java.util.ArrayList;
import java.util.List;

/**
 * IncomingCallActivity — Màn hình cuộc gọi đến toàn màn hình (hiển thị đè trên màn khóa).
 */
public class IncomingCallActivity extends AppCompatActivity {

    private static final String EXTRA_SESSION = "extra_session";
    private static final String EXTRA_IS_SECURE = "extra_is_secure";
    private static final long AUTO_MISSED_DELAY_MS = 35_000L;

    private ActivityIncomingCallBinding binding;
    private CallSession session;
    private boolean isSecureChat = false;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    @Nullable
    private ListenerRegistration callListenerReg;

    private final BroadcastReceiver dismissReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (intent == null || session == null) {
                return;
            }
            String targetId = intent.getStringExtra(IncomingCallHandler.EXTRA_CALL_ID);
            if (session.getCallId().equals(targetId)) {
                finish();
            }
        }
    };

    private final Runnable autoMissedRunnable = () -> {
        if (session == null || isFinishing()) {
            return;
        }
        FirebaseUser user = FirebaseAuth.getInstance().getCurrentUser();
        String uid = user != null ? user.getUid() : "";
        CallSignalingRepository.getInstance().updateCallStatus(
                session.getCallId(),
                CallStatus.RINGING,
                CallStatus.MISSED,
                uid,
                0L,
                null
        );
        IncomingCallHandler.dismissIncomingCall(this, session.getCallId());
        finish();
    };

    private final ActivityResultLauncher<String[]> permissionLauncher =
            registerForActivityResult(new ActivityResultContracts.RequestMultiplePermissions(), result -> {
                boolean audioGranted = ContextCompat.checkSelfPermission(
                        this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;
                if (!audioGranted) {
                    setActionButtonsEnabled(true);
                    Toast.makeText(this, R.string.call_permission_audio_denied, Toast.LENGTH_SHORT).show();
                    return;
                }
                if (session.isVideo() && ContextCompat.checkSelfPermission(
                        this, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
                    Toast.makeText(this, R.string.call_permission_camera_fallback_voice, Toast.LENGTH_SHORT).show();
                    session.setType(CallType.VOICE);
                }
                launchAnswer();
            });

    @NonNull
    public static Intent createIntent(@NonNull Context context,
                                      @NonNull CallSession session,
                                      boolean isSecureChat) {
        Intent intent = new Intent(context, IncomingCallActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        intent.putExtra(EXTRA_SESSION, session);
        intent.putExtra(EXTRA_IS_SECURE, isSecureChat);
        return intent;
    }

    @SuppressLint("UnspecifiedRegisterReceiverFlag")
    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        configureLockScreenFlags();

        session = (CallSession) getIntent().getSerializableExtra(EXTRA_SESSION);
        isSecureChat = getIntent().getBooleanExtra(EXTRA_IS_SECURE, false);
        if (session == null) {
            finish();
            return;
        }
        if (isSecureChat) {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        }

        binding = ActivityIncomingCallBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        bindCallerInfo();

        binding.btnDeclineCall.setOnClickListener(v -> declineCall());
        binding.btnAnswerCall.setOnClickListener(v -> requestPermissionsAndAnswer());

        IntentFilter filter = new IntentFilter(IncomingCallHandler.ACTION_DISMISS_INCOMING);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(dismissReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(dismissReceiver, filter);
        }

        long elapsed = Math.max(0L, System.currentTimeMillis() - session.getCreatedAtMs());
        long remaining = Math.max(2_000L, AUTO_MISSED_DELAY_MS - elapsed);
        mainHandler.postDelayed(autoMissedRunnable, remaining);

        callListenerReg = CallSignalingRepository.getInstance().listenCall(
                session.getCallId(),
                new CallSignalingRepository.CallListener() {
                    @Override
                    public void onCallChanged(@NonNull CallSession updated) {
                        if (!CallStatus.RINGING.equals(updated.getStatus())) {
                            IncomingCallHandler.dismissIncomingCall(IncomingCallActivity.this, updated.getCallId());
                            finish();
                        }
                    }

                    @Override
                    public void onError(@NonNull Exception e) {
                    }
                }
        );
    }

    private void configureLockScreenFlags() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true);
            setTurnScreenOn(true);
        } else {
            getWindow().addFlags(
                    WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED
                            | WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
            );
        }
    }

    private void bindCallerInfo() {
        String name = isSecureChat
                ? getString(R.string.call_incoming_secure_title)
                : (!session.getCallerName().isEmpty() ? session.getCallerName() : getString(R.string.app_name));
        binding.tvIncomingName.setText(name);
        binding.tvIncomingSubtitle.setText(
                session.isVideo() ? R.string.call_incoming_video_subtitle : R.string.call_incoming_voice_subtitle
        );

        String avatarUrl = isSecureChat ? null : session.getCallerAvatarUrl();
        if (avatarUrl != null && !avatarUrl.trim().isEmpty()) {
            binding.tvIncomingInitials.setVisibility(View.GONE);
            binding.ivIncomingAvatar.setVisibility(View.VISIBLE);
            Glide.with(this).load(avatarUrl).circleCrop().into(binding.ivIncomingAvatar);
        } else {
            binding.ivIncomingAvatar.setVisibility(View.GONE);
            binding.tvIncomingInitials.setVisibility(View.VISIBLE);
            binding.tvIncomingInitials.setText(buildInitials(name));
        }
    }

    private void setActionButtonsEnabled(boolean enabled) {
        if (binding != null) {
            binding.btnAnswerCall.setEnabled(enabled);
            binding.btnDeclineCall.setEnabled(enabled);
        }
    }

    private void requestPermissionsAndAnswer() {
        setActionButtonsEnabled(false);
        List<String> needed = new ArrayList<>();
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
            needed.add(Manifest.permission.RECORD_AUDIO);
        }
        if (session.isVideo() && ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA)
                != PackageManager.PERMISSION_GRANTED) {
            needed.add(Manifest.permission.CAMERA);
        }
        if (needed.isEmpty()) {
            launchAnswer();
        } else {
            permissionLauncher.launch(needed.toArray(new String[0]));
        }
    }

    private void launchAnswer() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            KeyguardManager km = (KeyguardManager) getSystemService(Context.KEYGUARD_SERVICE);
            if (km != null && km.isKeyguardLocked()) {
                km.requestDismissKeyguard(this, null);
            }
        }
        IncomingCallHandler.dismissIncomingCall(this, session.getCallId());
        startActivity(InCallActivity.createAnswerIntent(this, session, isSecureChat));
        finish();
    }

    private void declineCall() {
        setActionButtonsEnabled(false);
        IncomingCallHandler.dismissIncomingCall(this, session.getCallId());
        FirebaseUser user = FirebaseAuth.getInstance().getCurrentUser();
        String uid = user != null ? user.getUid() : "";
        CallSignalingRepository.getInstance().updateCallStatus(
                session.getCallId(),
                CallStatus.RINGING,
                CallStatus.DECLINED,
                uid,
                0L,
                null
        );
        finish();
    }

    @NonNull
    private static String buildInitials(@NonNull String name) {
        String trimmed = name.trim();
        if (trimmed.isEmpty()) {
            return "?";
        }
        String[] parts = trimmed.split("\\s+");
        if (parts.length == 1) {
            return parts[0].substring(0, Math.min(2, parts[0].length())).toUpperCase();
        }
        return (parts[0].substring(0, 1) + parts[parts.length - 1].substring(0, 1)).toUpperCase();
    }

    @Override
    protected void onDestroy() {
        mainHandler.removeCallbacksAndMessages(null);
        if (callListenerReg != null) {
            callListenerReg.remove();
            callListenerReg = null;
        }
        try {
            unregisterReceiver(dismissReceiver);
        } catch (IllegalArgumentException ignored) {
        }
        super.onDestroy();
    }
}
