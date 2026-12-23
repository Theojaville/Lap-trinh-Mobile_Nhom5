package com.prosumerchat.app.media.voice;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class WaveformSeekTest {

    @Test
    public void progressFraction_clampsAndHandlesUnknownDuration() {
        assertEquals(0f, WaveformCodec.progressFraction(500L, 0L), 0.0001f);
        assertEquals(0f, WaveformCodec.progressFraction(-5L, 1000L), 0.0001f);
        assertEquals(0.25f, WaveformCodec.progressFraction(250L, 1000L), 0.0001f);
        assertEquals(1f, WaveformCodec.progressFraction(2000L, 1000L), 0.0001f);
    }

    @Test
    public void touchFraction_ignoresPadding() {
        assertEquals(0f, WaveformCodec.touchFraction(5f, 10, 210, 10), 0.0001f);
        assertEquals(0.5f, WaveformCodec.touchFraction(105f, 10, 210, 10), 0.0001f);
        assertEquals(1f, WaveformCodec.touchFraction(400f, 10, 210, 10), 0.0001f);
        assertEquals(0f, WaveformCodec.touchFraction(5f, 0, 0, 0), 0.0001f);
    }

    @Test
    public void seekTargetMs_staysBeforeEnd() {
        assertEquals(0L, WaveformCodec.seekTargetMs(0.5f, 0L));
        assertEquals(5_000L, WaveformCodec.seekTargetMs(0.5f, 10_000L));
        assertEquals(9_750L, WaveformCodec.seekTargetMs(1f, 10_000L));
        assertEquals(0L, WaveformCodec.seekTargetMs(-1f, 10_000L));
    }
}
