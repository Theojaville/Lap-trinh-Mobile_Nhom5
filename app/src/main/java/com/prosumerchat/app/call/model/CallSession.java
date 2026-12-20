package com.prosumerchat.app.call.model;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.io.Serializable;

/**
 * CallSession — Mô hình thuần Java đại diện một phiên cuộc gọi 1-1 (/calls/{callId}).
 */
public class CallSession implements Serializable {

    public static final int AGORA_UID_CALLER = 1;
    public static final int AGORA_UID_CALLEE = 2;

    @NonNull
    private String callId = "";
    @NonNull
    private String channelName = "";
    @NonNull
    private String chatId = "";
    @NonNull
    private String callerId = "";
    @NonNull
    private String calleeId = "";
    @NonNull
    private String callerName = "";
    @Nullable
    private String callerAvatarUrl;
    @NonNull
    private String calleeName = "";
    @Nullable
    private String calleeAvatarUrl;
    private int callerAgoraUid = AGORA_UID_CALLER;
    private int calleeAgoraUid = AGORA_UID_CALLEE;
    @NonNull
    private String type = CallType.VOICE;
    @NonNull
    private String status = CallStatus.RINGING;
    @Nullable
    private String fromStatus;
    private long createdAtMs;
    private long answeredAtMs;
    private long endedAtMs;
    @Nullable
    private String endedBy;
    private long durationSec;

    public CallSession() {
    }

    @NonNull
    public static String buildChannelName(@NonNull String callId) {
        return "call_" + callId;
    }

    public boolean isCaller(@Nullable String uid) {
        return uid != null && uid.equals(callerId);
    }

    public boolean isCallee(@Nullable String uid) {
        return uid != null && uid.equals(calleeId);
    }

    public boolean isVideo() {
        return CallType.VIDEO.equals(type);
    }

    @NonNull
    public String getPeerUid(@Nullable String myUid) {
        return isCaller(myUid) ? calleeId : callerId;
    }

    @NonNull
    public String getPeerName(@Nullable String myUid) {
        return isCaller(myUid) ? calleeName : callerName;
    }

    @Nullable
    public String getPeerAvatarUrl(@Nullable String myUid) {
        return isCaller(myUid) ? calleeAvatarUrl : callerAvatarUrl;
    }

    public int getMyAgoraUid(@Nullable String myUid) {
        return isCaller(myUid) ? callerAgoraUid : calleeAgoraUid;
    }

    public int getRemoteAgoraUid(@Nullable String myUid) {
        return isCaller(myUid) ? calleeAgoraUid : callerAgoraUid;
    }

    @NonNull
    public String getCallId() {
        return callId;
    }

    public void setCallId(@NonNull String callId) {
        this.callId = callId;
    }

    @NonNull
    public String getChannelName() {
        return channelName;
    }

    public void setChannelName(@NonNull String channelName) {
        this.channelName = channelName;
    }

    @NonNull
    public String getChatId() {
        return chatId;
    }

    public void setChatId(@NonNull String chatId) {
        this.chatId = chatId;
    }

    @NonNull
    public String getCallerId() {
        return callerId;
    }

    public void setCallerId(@NonNull String callerId) {
        this.callerId = callerId;
    }

    @NonNull
    public String getCalleeId() {
        return calleeId;
    }

    public void setCalleeId(@NonNull String calleeId) {
        this.calleeId = calleeId;
    }

    @NonNull
    public String getCallerName() {
        return callerName;
    }

    public void setCallerName(@NonNull String callerName) {
        this.callerName = callerName;
    }

    @Nullable
    public String getCallerAvatarUrl() {
        return callerAvatarUrl;
    }

    public void setCallerAvatarUrl(@Nullable String callerAvatarUrl) {
        this.callerAvatarUrl = callerAvatarUrl;
    }

    @NonNull
    public String getCalleeName() {
        return calleeName;
    }

    public void setCalleeName(@NonNull String calleeName) {
        this.calleeName = calleeName;
    }

    @Nullable
    public String getCalleeAvatarUrl() {
        return calleeAvatarUrl;
    }

    public void setCalleeAvatarUrl(@Nullable String calleeAvatarUrl) {
        this.calleeAvatarUrl = calleeAvatarUrl;
    }

    public int getCallerAgoraUid() {
        return callerAgoraUid;
    }

    public void setCallerAgoraUid(int callerAgoraUid) {
        this.callerAgoraUid = callerAgoraUid;
    }

    public int getCalleeAgoraUid() {
        return calleeAgoraUid;
    }

    public void setCalleeAgoraUid(int calleeAgoraUid) {
        this.calleeAgoraUid = calleeAgoraUid;
    }

    @NonNull
    public String getType() {
        return type;
    }

    public void setType(@NonNull String type) {
        this.type = CallType.normalize(type);
    }

    @NonNull
    public String getStatus() {
        return status;
    }

    public void setStatus(@NonNull String status) {
        this.status = status;
    }

    @Nullable
    public String getFromStatus() {
        return fromStatus;
    }

    public void setFromStatus(@Nullable String fromStatus) {
        this.fromStatus = fromStatus;
    }

    public long getCreatedAtMs() {
        return createdAtMs;
    }

    public void setCreatedAtMs(long createdAtMs) {
        this.createdAtMs = createdAtMs;
    }

    public long getAnsweredAtMs() {
        return answeredAtMs;
    }

    public void setAnsweredAtMs(long answeredAtMs) {
        this.answeredAtMs = answeredAtMs;
    }

    public long getEndedAtMs() {
        return endedAtMs;
    }

    public void setEndedAtMs(long endedAtMs) {
        this.endedAtMs = endedAtMs;
    }

    @Nullable
    public String getEndedBy() {
        return endedBy;
    }

    public void setEndedBy(@Nullable String endedBy) {
        this.endedBy = endedBy;
    }

    public long getDurationSec() {
        return durationSec;
    }

    public void setDurationSec(long durationSec) {
        this.durationSec = Math.max(0L, durationSec);
    }
}
