package com.rohitvpatil0810.v2data.modules.liveRecording;

import org.junit.jupiter.api.Test;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;

class LiveRecordingWebSocketHandlerTest {

    @Test
    void wavHeaderDescribesPcmPayload() {
        byte[] header = LiveRecordingWebSocketHandler.wavHeader(32_000, 16_000, 1);
        ByteBuffer buffer = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN);

        assertEquals(44, header.length);
        assertEquals("RIFF", new String(header, 0, 4, StandardCharsets.US_ASCII));
        assertEquals(36 + 32_000, buffer.getInt(4));
        assertEquals("WAVE", new String(header, 8, 4, StandardCharsets.US_ASCII));
        assertEquals(1, buffer.getShort(20)); // PCM
        assertEquals(1, buffer.getShort(22)); // channels
        assertEquals(16_000, buffer.getInt(24));
        assertEquals(32_000, buffer.getInt(28)); // byte rate
        assertEquals(2, buffer.getShort(32)); // block align
        assertEquals(16, buffer.getShort(34)); // bits per sample
        assertEquals("data", new String(header, 36, 4, StandardCharsets.US_ASCII));
        assertEquals(32_000, buffer.getInt(40));
    }
}
