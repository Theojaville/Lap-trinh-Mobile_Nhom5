package com.prosumerchat.app.media.voice;

import static org.junit.Assert.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import android.content.Context;

import org.junit.Test;

import java.util.concurrent.atomic.AtomicInteger;

/** Đổi chat: màn mới đăng ký trước, màn cũ bị huỷ sau; màn mới vẫn phải nhận tiến độ phát. */
public class VoicePlayerListenerTest {

    @Test
    public void closingOldScreenKeepsNewScreenListening() {
        Context context = mock(Context.class);
        when(context.getApplicationContext()).thenReturn(context);
        VoicePlayerManager player = VoicePlayerManager.getInstance(context);
        AtomicInteger oldCalls = new AtomicInteger();
        AtomicInteger newCalls = new AtomicInteger();
        VoicePlayerManager.PlaybackListener oldScreen = (id, playing, pos, dur, speed) -> oldCalls.incrementAndGet();
        VoicePlayerManager.PlaybackListener newScreen = (id, playing, pos, dur, speed) -> newCalls.incrementAndGet();

        player.addListener(oldScreen);
        player.addListener(newScreen);
        player.removeListener(oldScreen);
        int oldBefore = oldCalls.get();
        int newBefore = newCalls.get();

        player.cycleSpeed(); // mọi thay đổi trạng thái đều báo cho listener

        assertEquals(oldBefore, oldCalls.get());
        assertEquals(newBefore + 1, newCalls.get());
        player.removeListener(newScreen);
    }
}
