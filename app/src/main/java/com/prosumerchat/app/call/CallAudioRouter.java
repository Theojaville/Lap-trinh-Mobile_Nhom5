package com.prosumerchat.app.call;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.ToneGenerator;
import android.os.Build;
import android.os.PowerManager;
import android.telephony.TelephonyCallback;
import android.telephony.TelephonyManager;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.RequiresApi;
import androidx.core.content.ContextCompat;

/**
 * CallAudioRouter — Quản lý AudioFocus, AudioManager MODE_IN_COMMUNICATION,
 * cảm biến tiệm cận (tắt màn hình khi áp tai), âm báo chờ (ringback) và ngắt tạm thời khi có cuộc gọi GSM.
 */
public class CallAudioRouter {

    private static final String TAG = "CallAudioRouter";

    public interface GsmInterruptionListener {
        void onGsmInterruptionChanged(boolean interrupted);
    }

    private final Context appContext;
    private final AudioManager audioManager;
    private final PowerManager powerManager;
    @Nullable
    private final TelephonyManager telephonyManager;
    private final android.os.Handler mainHandler = new android.os.Handler(android.os.Looper.getMainLooper());
    @Nullable
    private GsmInterruptionListener gsmListener;

    @Nullable
    private AudioFocusRequest focusRequest;
    @Nullable
    private PowerManager.WakeLock proximityWakeLock;
    @Nullable
    private ToneGenerator ringbackToneGenerator;
    private boolean ringbackRunning = false;
    @Nullable
    private ToneGenerator reconnectToneGenerator;
    private boolean reconnectToneRunning = false;

    private int previousAudioMode = AudioManager.MODE_NORMAL;
    private boolean previousSpeakerState = false;
    private boolean audioConfigured = false;

    @Nullable
    private Object telephonyCallbackObj;

    private final AudioManager.OnAudioFocusChangeListener focusChangeListener = focusChange -> {
        if (focusChange == AudioManager.AUDIOFOCUS_LOSS
                || focusChange == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) {
            if (gsmListener != null) {
                gsmListener.onGsmInterruptionChanged(true);
            }
        } else if (focusChange == AudioManager.AUDIOFOCUS_GAIN) {
            if (gsmListener != null) {
                gsmListener.onGsmInterruptionChanged(false);
            }
        }
    };

    public CallAudioRouter(@NonNull Context context) {
        this.appContext = context.getApplicationContext();
        this.audioManager = (AudioManager) appContext.getSystemService(Context.AUDIO_SERVICE);
        this.powerManager = (PowerManager) appContext.getSystemService(Context.POWER_SERVICE);
        this.telephonyManager = (TelephonyManager) appContext.getSystemService(Context.TELEPHONY_SERVICE);
    }

    public void start(@Nullable GsmInterruptionListener listener, boolean speakerOn) {
        this.gsmListener = listener;
        if (audioManager != null && !audioConfigured) {
            previousAudioMode = audioManager.getMode();
            previousSpeakerState = audioManager.isSpeakerphoneOn();
            requestFocus();
            audioManager.setMode(AudioManager.MODE_IN_COMMUNICATION);
            audioManager.setSpeakerphoneOn(speakerOn);
            audioConfigured = true;
        }
        registerTelephonyMonitor();
    }

    public void setSpeakerphoneOn(boolean on) {
        if (audioManager != null) {
            audioManager.setSpeakerphoneOn(on);
        }
    }

    public void updateProximityLock(boolean enableProximity) {
        if (powerManager == null) {
            return;
        }
        if (enableProximity) {
            if (proximityWakeLock == null) {
                try {
                    if (powerManager.isWakeLockLevelSupported(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK)) {
                        proximityWakeLock = powerManager.newWakeLock(
                                PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK,
                                "OtterCall:ProximityLock"
                        );
                    }
                } catch (Exception e) {
                    Log.w(TAG, "Proximity wakelock unsupported", e);
                }
            }
            if (proximityWakeLock != null && !proximityWakeLock.isHeld()) {
                proximityWakeLock.acquire(60 * 60 * 1000L);
            }
        } else {
            releaseProximityLock();
        }
    }

    private void releaseProximityLock() {
        if (proximityWakeLock != null && proximityWakeLock.isHeld()) {
            try {
                proximityWakeLock.release();
            } catch (Exception ignored) {
            }
        }
    }

    public void startRingbackTone() {
        if (ringbackRunning) {
            return;
        }
        ringbackRunning = true;
        try {
            ringbackToneGenerator = new ToneGenerator(AudioManager.STREAM_VOICE_CALL, 70);
            ringbackToneGenerator.startTone(ToneGenerator.TONE_SUP_RINGTONE);
        } catch (Exception e) {
            Log.w(TAG, "Unable to play ringback tone", e);
        }
    }

    public void stopRingbackTone() {
        ringbackRunning = false;
        if (ringbackToneGenerator != null) {
            try {
                ringbackToneGenerator.stopTone();
                ringbackToneGenerator.release();
            } catch (Exception ignored) {
            }
            ringbackToneGenerator = null;
        }
    }

    private final Runnable reconnectBeepLoop = new Runnable() {
        @Override
        public void run() {
            if (!reconnectToneRunning) {
                return;
            }
            try {
                if (reconnectToneGenerator == null) {
                    reconnectToneGenerator = new ToneGenerator(AudioManager.STREAM_VOICE_CALL, 45);
                }
                reconnectToneGenerator.startTone(ToneGenerator.TONE_PROP_BEEP, 200);
            } catch (Exception e) {
                Log.w(TAG, "Unable to play reconnect tone", e);
            }
            mainHandler.postDelayed(this, com.prosumerchat.app.call.policy.CallStatePolicy.RECONNECT_BEEP_INTERVAL_MS);
        }
    };

    public void startReconnectTone() {
        if (reconnectToneRunning) {
            return;
        }
        reconnectToneRunning = true;
        mainHandler.removeCallbacks(reconnectBeepLoop);
        mainHandler.post(reconnectBeepLoop);
    }

    public void stopReconnectTone() {
        reconnectToneRunning = false;
        mainHandler.removeCallbacks(reconnectBeepLoop);
        if (reconnectToneGenerator != null) {
            try {
                reconnectToneGenerator.stopTone();
                reconnectToneGenerator.release();
            } catch (Exception ignored) {
            }
            reconnectToneGenerator = null;
        }
    }

    public void stop() {
        stopRingbackTone();
        stopReconnectTone();
        releaseProximityLock();
        unregisterTelephonyMonitor();
        if (audioManager != null && audioConfigured) {
            try {
                audioManager.setSpeakerphoneOn(previousSpeakerState);
                audioManager.setMode(previousAudioMode);
                abandonFocus();
            } catch (Exception ignored) {
            }
            audioConfigured = false;
        }
        gsmListener = null;
    }

    private void requestFocus() {
        if (audioManager == null) {
            return;
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            AudioAttributes attrs = new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build();
            focusRequest = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                    .setAudioAttributes(attrs)
                    .setOnAudioFocusChangeListener(focusChangeListener)
                    .build();
            audioManager.requestAudioFocus(focusRequest);
        } else {
            audioManager.requestAudioFocus(
                    focusChangeListener,
                    AudioManager.STREAM_VOICE_CALL,
                    AudioManager.AUDIOFOCUS_GAIN_TRANSIENT
            );
        }
    }

    private void abandonFocus() {
        if (audioManager == null) {
            return;
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && focusRequest != null) {
            audioManager.abandonAudioFocusRequest(focusRequest);
            focusRequest = null;
        } else {
            audioManager.abandonAudioFocus(focusChangeListener);
        }
    }

    private void registerTelephonyMonitor() {
        if (telephonyManager == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            return;
        }
        if (ContextCompat.checkSelfPermission(appContext, Manifest.permission.READ_PHONE_STATE)
                != PackageManager.PERMISSION_GRANTED) {
            return;
        }
        try {
            CallStateCb cb = new CallStateCb();
            telephonyManager.registerTelephonyCallback(appContext.getMainExecutor(), cb);
            telephonyCallbackObj = cb;
        } catch (SecurityException e) {
            Log.w(TAG, "READ_PHONE_STATE not available, relying on AudioFocus", e);
        }
    }

    private void unregisterTelephonyMonitor() {
        if (telephonyManager == null || telephonyCallbackObj == null
                || Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            return;
        }
        try {
            telephonyManager.unregisterTelephonyCallback((TelephonyCallback) telephonyCallbackObj);
        } catch (Exception ignored) {
        }
        telephonyCallbackObj = null;
    }

    @RequiresApi(api = Build.VERSION_CODES.S)
    private class CallStateCb extends TelephonyCallback implements TelephonyCallback.CallStateListener {
        @Override
        public void onCallStateChanged(int state) {
            if (gsmListener == null) {
                return;
            }
            boolean gsmActive = state == TelephonyManager.CALL_STATE_OFFHOOK
                    || state == TelephonyManager.CALL_STATE_RINGING;
            gsmListener.onGsmInterruptionChanged(gsmActive);
        }
    }
}
