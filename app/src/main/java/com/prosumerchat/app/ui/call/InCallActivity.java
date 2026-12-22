package com.prosumerchat.app.ui.call;

import android.Manifest;
import android.annotation.SuppressLint;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.MotionEvent;
import android.view.SurfaceView;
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
import com.prosumerchat.app.R;
import com.prosumerchat.app.call.CallService;
import com.prosumerchat.app.call.model.CallMessageCodec;
import com.prosumerchat.app.call.model.CallSession;
import com.prosumerchat.app.call.model.CallStatus;
import com.prosumerchat.app.call.model.CallType;
import com.prosumerchat.app.databinding.ActivityInCallBinding;

import java.util.ArrayList;
import java.util.List;

/**
 * InCallActivity — Màn hình đang gọi (thoại & video OTTER Flat, PiP kéo thả, xoay màn hình không rớt).
 */
public class InCallActivity extends AppCompatActivity {

    private static final String EXTRA_MODE = "extra_mode";
    private static final String MODE_OUTGOING = "OUTGOING";
    private static final String MODE_ANSWER = "ANSWER";
    private static final String MODE_RESUME = "RESUME";
    private static final String EXTRA_SESSION = "extra_session";
    private static final String EXTRA_IS_SECURE = "extra_is_secure";
    private static final String STATE_EXPECTED_CALL_ID = "state_expected_call_id";
    private static final long SERVICE_WAIT_TIMEOUT_MS = 5_000L;

    private ActivityInCallBinding binding;
    private String myUid = "";
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    @Nullable
    private SurfaceView localSurfaceView;
    @Nullable
    private SurfaceView remoteSurfaceView;
    private int boundRemoteUid = 0;
    private boolean localBound = false;
    private boolean finishingWithBanner = false;
    private boolean restoredFromSystem = false;
    private boolean waitingForPermissions = false;
    private boolean waitingServiceStart = false;
    private boolean hadRemoteVideo = false;
    private boolean answerDispatched = false;
    @Nullable
    private CallSession pendingReadyToAnswerSession;
    private boolean pendingReadyToAnswerSecure = false;
    @Nullable
    private String expectedCallId;
    @Nullable
    private String launchMode;

    private final Runnable delayedFinishRunnable = this::finish;
    private final Runnable serviceStartTimeoutRunnable = () -> {
        if (!finishingWithBanner && !waitingForPermissions && !isFinishing()) {
            finishingWithBanner = true;
            binding.tvCallStatus.setText(R.string.call_state_failed);
            binding.tvVideoStatus.setText(R.string.call_state_failed);
            mainHandler.postDelayed(delayedFinishRunnable, 1200L);
        }
    };

    @Nullable
    private CallSession pendingAnswerSession;
    private boolean pendingAnswerSecure = false;

    private final ActivityResultLauncher<String[]> answerPermissionLauncher =
            registerForActivityResult(new ActivityResultContracts.RequestMultiplePermissions(), result -> {
                waitingForPermissions = false;
                if (pendingAnswerSession == null) {
                    return;
                }
                boolean audioOk = ContextCompat.checkSelfPermission(
                        this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;
                if (!audioOk) {
                    Toast.makeText(this, R.string.call_permission_audio_denied, Toast.LENGTH_SHORT).show();
                    finish();
                    return;
                }
                if (pendingAnswerSession.isVideo() && ContextCompat.checkSelfPermission(
                        this, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
                    Toast.makeText(this, R.string.call_permission_camera_fallback_voice, Toast.LENGTH_SHORT).show();
                    pendingAnswerSession.setType(CallType.VOICE);
                }
                waitingServiceStart = true;
                scheduleServiceStartTimeout();
                if (!CallService.answerIncoming(this, pendingAnswerSession, pendingAnswerSecure)) {
                    Toast.makeText(this, R.string.call_error_busy_other_call, Toast.LENGTH_SHORT).show();
                    finish();
                }
                pendingAnswerSession = null;
            });

    @NonNull
    public static Intent createOutgoingIntent(@NonNull Context context,
                                              @NonNull CallSession session,
                                              boolean isSecureChat) {
        Intent intent = new Intent(context, InCallActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
        intent.putExtra(EXTRA_MODE, MODE_OUTGOING);
        intent.putExtra(EXTRA_SESSION, session);
        intent.putExtra(EXTRA_IS_SECURE, isSecureChat);
        return intent;
    }

    @NonNull
    public static Intent createAnswerIntent(@NonNull Context context,
                                            @NonNull CallSession session,
                                            boolean isSecureChat) {
        Intent intent = new Intent(context, InCallActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        intent.putExtra(EXTRA_MODE, MODE_ANSWER);
        intent.putExtra(EXTRA_SESSION, session);
        intent.putExtra(EXTRA_IS_SECURE, isSecureChat);
        return intent;
    }

    @NonNull
    public static Intent createResumeIntent(@NonNull Context context) {
        Intent intent = new Intent(context, InCallActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        intent.putExtra(EXTRA_MODE, MODE_RESUME);
        return intent;
    }

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        configureLockScreenFlags();
        binding = ActivityInCallBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        FirebaseUser user = FirebaseAuth.getInstance().getCurrentUser();
        myUid = user != null ? user.getUid() : "";

        restoredFromSystem = savedInstanceState != null;
        localBound = false;
        boundRemoteUid = 0;
        if (savedInstanceState != null) {
            expectedCallId = savedInstanceState.getString(STATE_EXPECTED_CALL_ID);
        }

        setupControls();
        setupDraggablePip();
        observeCallState();

        if (savedInstanceState == null) {
            handleLaunchIntent(getIntent());
        }
    }

    private void configureLockScreenFlags() {
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true);
            setTurnScreenOn(true);
        } else {
            getWindow().addFlags(
                    WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED
                            | WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
            );
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (pendingReadyToAnswerSession != null && !answerDispatched) {
            answerDispatched = true;
            CallSession s = pendingReadyToAnswerSession;
            boolean sec = pendingReadyToAnswerSecure;
            pendingReadyToAnswerSession = null;
            waitingServiceStart = true;
            scheduleServiceStartTimeout();
            if (!CallService.answerIncoming(this, s, sec)) {
                Toast.makeText(this, R.string.call_error_busy_other_call, Toast.LENGTH_SHORT).show();
                finish();
            }
        }
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        if (expectedCallId != null) {
            outState.putString(STATE_EXPECTED_CALL_ID, expectedCallId);
        }
    }

    @Override
    protected void onNewIntent(@NonNull Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        restoredFromSystem = false;
        finishingWithBanner = false;
        hadRemoteVideo = false;
        mainHandler.removeCallbacks(delayedFinishRunnable);
        mainHandler.removeCallbacks(serviceStartTimeoutRunnable);
        handleLaunchIntent(intent);
    }

    private void handleLaunchIntent(@Nullable Intent intent) {
        if (intent == null) {
            return;
        }
        if ((intent.getFlags() & Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) != 0) {
            launchMode = MODE_RESUME;
            CallSession active = CallService.getCurrentSession();
            if (active == null) {
                finish();
                return;
            }
            expectedCallId = active.getCallId();
            waitingServiceStart = false;
            return;
        }

        launchMode = intent.getStringExtra(EXTRA_MODE);
        if (MODE_ANSWER.equals(launchMode)) {
            CallSession s = (CallSession) intent.getSerializableExtra(EXTRA_SESSION);
            boolean secure = intent.getBooleanExtra(EXTRA_IS_SECURE, false);
            if (s == null) {
                finish();
                return;
            }
            expectedCallId = s.getCallId();
            CallSession active = CallService.getCurrentSession();
            if (active != null && active.getCallId().equals(s.getCallId())) {
                launchMode = MODE_RESUME;
                waitingServiceStart = false;
                return;
            }
            if (secure) {
                getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
            }
            ensurePermissionsAndAnswer(s, secure);
        } else if (MODE_OUTGOING.equals(launchMode)) {
            CallSession s = (CallSession) intent.getSerializableExtra(EXTRA_SESSION);
            expectedCallId = s != null ? s.getCallId() : null;
            CallSession active = CallService.getCurrentSession();
            if (active != null && expectedCallId != null && active.getCallId().equals(expectedCallId)) {
                launchMode = MODE_RESUME;
                waitingServiceStart = false;
                return;
            }
            boolean secure = intent.getBooleanExtra(EXTRA_IS_SECURE, false);
            if (secure) {
                getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
            }
            waitingServiceStart = true;
            scheduleServiceStartTimeout();
        } else {
            expectedCallId = null;
            waitingServiceStart = false;
        }
    }

    private void scheduleServiceStartTimeout() {
        mainHandler.removeCallbacks(serviceStartTimeoutRunnable);
        mainHandler.postDelayed(serviceStartTimeoutRunnable, SERVICE_WAIT_TIMEOUT_MS);
    }

    private void ensurePermissionsAndAnswer(@NonNull CallSession s, boolean secure) {
        List<String> needed = new ArrayList<>();
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
            needed.add(Manifest.permission.RECORD_AUDIO);
        }
        if (s.isVideo() && ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA)
                != PackageManager.PERMISSION_GRANTED) {
            needed.add(Manifest.permission.CAMERA);
        }
        if (needed.isEmpty()) {
            pendingReadyToAnswerSession = s;
            pendingReadyToAnswerSecure = secure;
            answerDispatched = false;
        } else {
            waitingForPermissions = true;
            pendingAnswerSession = s;
            pendingAnswerSecure = secure;
            answerPermissionLauncher.launch(needed.toArray(new String[0]));
        }
    }

    private void setupControls() {
        binding.btnToggleMic.setOnClickListener(v ->
                CallService.sendAction(this, CallService.ACTION_TOGGLE_MIC));
        binding.btnToggleSpeaker.setOnClickListener(v ->
                CallService.sendAction(this, CallService.ACTION_TOGGLE_SPEAKER));
        binding.btnToggleCamera.setOnClickListener(v ->
                CallService.sendAction(this, CallService.ACTION_TOGGLE_CAMERA));
        binding.btnSwitchCamera.setOnClickListener(v ->
                CallService.sendAction(this, CallService.ACTION_SWITCH_CAMERA));
        binding.btnEndCall.setOnClickListener(v ->
                CallService.sendAction(this, CallService.ACTION_END_CALL));
    }

    @SuppressLint("ClickableViewAccessibility")
    private void setupDraggablePip() {
        final float[] dX = {0f};
        final float[] dY = {0f};
        binding.cardLocalPip.setOnTouchListener((v, event) -> {
            View parent = (View) v.getParent();
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    dX[0] = v.getX() - event.getRawX();
                    dY[0] = v.getY() - event.getRawY();
                    return true;
                case MotionEvent.ACTION_MOVE:
                    float newX = Math.max(16f, Math.min(parent.getWidth() - v.getWidth() - 16f, event.getRawX() + dX[0]));
                    float newY = Math.max(48f, Math.min(binding.layoutCallControls.getTop() - v.getHeight() - 16f, event.getRawY() + dY[0]));
                    v.setX(newX);
                    v.setY(newY);
                    return true;
                case MotionEvent.ACTION_UP:
                    float centerX = v.getX() + v.getWidth() / 2f;
                    float snapX = centerX < parent.getWidth() / 2f
                            ? 16f
                            : parent.getWidth() - v.getWidth() - 16f;
                    v.animate().x(snapX).setDuration(150).start();
                    return true;
                default:
                    return false;
            }
        });
    }

    private void observeCallState() {
        CallService.getUiStateLiveData().observe(this, state -> {
            if (state == null) {
                return;
            }
            if (state.session != null
                    && expectedCallId != null
                    && !expectedCallId.equals(state.session.getCallId())) {
                return;
            }
            if (state.isSecureChat) {
                getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
            }
            if (!state.active) {
                if (state.session != null && state.terminalBannerText != null && !finishingWithBanner) {
                    waitingServiceStart = false;
                    mainHandler.removeCallbacks(serviceStartTimeoutRunnable);
                    finishingWithBanner = true;
                    binding.tvCallStatus.setText(state.terminalBannerText);
                    binding.tvVideoStatus.setText(state.terminalBannerText);
                    mainHandler.postDelayed(delayedFinishRunnable, 1200L);
                    return;
                }
                if (state.session == null) {
                    boolean canWaitForService = !restoredFromSystem
                            && (MODE_OUTGOING.equals(launchMode) || MODE_ANSWER.equals(launchMode))
                            && (waitingForPermissions || waitingServiceStart);
                    if (canWaitForService) {
                        return;
                    }
                    if (!finishingWithBanner) {
                        finish();
                    }
                } else if (!finishingWithBanner && !waitingForPermissions) {
                    finish();
                }
                return;
            }
            if (state.session == null) {
                return;
            }
            waitingServiceStart = false;
            mainHandler.removeCallbacks(serviceStartTimeoutRunnable);
            renderActiveState(state);
        });
    }

    private void renderActiveState(@NonNull CallService.CallUiState state) {
        CallSession session = state.session;
        String peerName = state.isSecureChat
                ? getString(R.string.call_incoming_secure_title)
                : session.getPeerName(myUid);
        String peerAvatar = state.isSecureChat ? null : session.getPeerAvatarUrl(myUid);

        binding.tvCallPeerName.setText(peerName);
        binding.tvVideoPeerName.setText(peerName);

        if (peerAvatar != null && !peerAvatar.trim().isEmpty()) {
            binding.tvCallInitials.setVisibility(View.GONE);
            binding.ivCallAvatar.setVisibility(View.VISIBLE);
            Glide.with(this).load(peerAvatar).circleCrop().into(binding.ivCallAvatar);
        } else {
            binding.ivCallAvatar.setVisibility(View.GONE);
            binding.tvCallInitials.setVisibility(View.VISIBLE);
            binding.tvCallInitials.setText(buildInitials(peerName));
        }

        String statusText;
        if (state.pausedByGsm) {
            statusText = getString(R.string.call_state_paused_gsm);
        } else if (state.reconnecting) {
            statusText = getString(R.string.call_state_reconnecting_countdown, state.reconnectRemainingSeconds);
        } else if (CallStatus.ACCEPTED.equals(session.getStatus())) {
            statusText = CallMessageCodec.formatDurationClock(state.elapsedSeconds);
        } else if (session.isCaller(myUid)) {
            statusText = getString(R.string.call_state_ringing);
        } else {
            statusText = getString(R.string.call_state_connecting);
        }
        binding.tvCallStatus.setText(statusText);
        binding.tvVideoStatus.setText(statusText);

        // Toggle icons & active colors
        binding.btnToggleMic.setImageResource(state.micMuted ? R.drawable.ic_mic_off_24 : R.drawable.ic_mic);
        binding.btnToggleMic.setAlpha(state.micMuted ? 0.55f : 1.0f);
        binding.btnToggleSpeaker.setAlpha(state.speakerOn ? 1.0f : 0.65f);
        binding.btnToggleCamera.setImageResource(state.localVideoEnabled ? R.drawable.ic_videocam_outline : R.drawable.ic_videocam_off_24);
        binding.btnToggleCamera.setAlpha(state.localVideoEnabled ? 1.0f : 0.55f);
        binding.layoutBtnSwitchCamera.setVisibility(state.localVideoEnabled ? View.VISIBLE : View.GONE);

        // Video vs Voice layout: giữ khung hình cuối nếu đang mất mạng chờ kết nối lại (reconnecting)
        if (state.remoteVideoExplicitlyMuted) {
            hadRemoteVideo = false;
        } else if (state.remoteVideoActive) {
            hadRemoteVideo = true;
        }
        boolean showRemoteVideo = state.remoteVideoActive || (state.reconnecting && hadRemoteVideo);
        if (showRemoteVideo) {
            binding.containerRemoteVideo.setVisibility(View.VISIBLE);
            binding.containerRemoteVideo.setAlpha(state.reconnecting ? 0.55f : 1.0f);
            binding.layoutVideoTopOverlay.setVisibility(View.VISIBLE);
            binding.layoutVoiceCenter.setVisibility(View.GONE);
            ensureRemoteSurface(session.getRemoteAgoraUid(myUid));
        } else {
            binding.containerRemoteVideo.setVisibility(View.GONE);
            binding.layoutVideoTopOverlay.setVisibility(View.GONE);
            binding.layoutVoiceCenter.setVisibility(View.VISIBLE);
        }

        if (state.localVideoEnabled) {
            binding.cardLocalPip.setVisibility(View.VISIBLE);
            ensureLocalSurface();
        } else {
            binding.cardLocalPip.setVisibility(View.GONE);
            localBound = false;
        }
    }

    private void ensureLocalSurface() {
        if (localSurfaceView == null) {
            localSurfaceView = new SurfaceView(this);
            localSurfaceView.setZOrderMediaOverlay(true);
            binding.containerLocalVideo.removeAllViews();
            binding.containerLocalVideo.addView(localSurfaceView);
            localBound = false;
        }
        if (!localBound) {
            localBound = CallService.bindLocalVideo(localSurfaceView);
        }
    }

    private void ensureRemoteSurface(int remoteUid) {
        if (remoteSurfaceView == null) {
            remoteSurfaceView = new SurfaceView(this);
            binding.containerRemoteVideo.removeAllViews();
            binding.containerRemoteVideo.addView(remoteSurfaceView);
            boundRemoteUid = 0;
        }
        if (boundRemoteUid != remoteUid) {
            if (CallService.bindRemoteVideo(remoteSurfaceView, remoteUid)) {
                boundRemoteUid = remoteUid;
            }
        }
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
        super.onDestroy();
    }
}
