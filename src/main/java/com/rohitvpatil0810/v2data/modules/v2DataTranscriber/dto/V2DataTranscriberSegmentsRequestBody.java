package com.rohitvpatil0810.v2data.modules.v2DataTranscriber.dto;

import lombok.Builder;
import lombok.Data;

import java.util.List;

/**
 * Request for the segment-streaming transcription path. The worker pumps
 * each segment's PCM audio into Nova-3 over one WebSocket session, in
 * index order.
 */
@Data
@Builder
public class V2DataTranscriberSegmentsRequestBody {

    @Data
    @Builder
    public static class SegmentInput {
        private int index;
        private String url;
        private long startOffsetMs;
        private long durationMs;
    }

    private List<SegmentInput> segments;
    private int sampleRate;
    private int channels;
}
