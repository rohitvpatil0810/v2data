package com.rohitvpatil0810.v2data.modules.v2DataTranscriber.service;

import com.rohitvpatil0810.v2data.modules.notes.service.AudioSegmentationService;
import com.rohitvpatil0810.v2data.modules.v2DataTranscriber.V2DataTranscriberConfigProperties;
import com.rohitvpatil0810.v2data.modules.v2DataTranscriber.dto.V2DataTranscriberRequestBody;
import com.rohitvpatil0810.v2data.modules.v2DataTranscriber.dto.V2DataTranscriberResponseBody;
import com.rohitvpatil0810.v2data.modules.v2DataTranscriber.dto.V2DataTranscriberSegmentsRequestBody;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;

import java.util.List;

@Slf4j
@Service
public class V2DataTranscriber {
    private final V2DataTranscriberConfigProperties v2DataTranscriberConfigProperties;

    private final WebClient webClient;

    public V2DataTranscriber(V2DataTranscriberConfigProperties v2DataTranscriberConfigProperties, WebClient webClient) {
        this.v2DataTranscriberConfigProperties = v2DataTranscriberConfigProperties;
        this.webClient = webClient;
    }

    public V2DataTranscriberResponseBody transcribeAndGenerateNotes(String fileURL) {
        log.info("Calling transcriber (legacy whole-file mode)");
        V2DataTranscriberRequestBody v2DataTranscriberRequestBody = V2DataTranscriberRequestBody.builder()
                .audioUrl(fileURL)
                .build();

        return postTranscriptionRequest(v2DataTranscriberRequestBody);
    }

    public V2DataTranscriberResponseBody transcribeSegments(AudioSegmentationService.SegmentationResult segmentation) {
        log.info("Calling transcriber (segmented mode) segments={} sampleRate={} channels={}",
                segmentation.segments().size(), segmentation.sampleRate(), segmentation.channels());
        List<V2DataTranscriberSegmentsRequestBody.SegmentInput> segments = segmentation.segments().stream()
                .map(segment -> V2DataTranscriberSegmentsRequestBody.SegmentInput.builder()
                        .index(segment.index())
                        .url(segment.signedUrl())
                        .startOffsetMs(segment.startOffsetMs())
                        .durationMs(segment.durationMs())
                        .build())
                .toList();

        V2DataTranscriberSegmentsRequestBody requestBody = V2DataTranscriberSegmentsRequestBody.builder()
                .segments(segments)
                .sampleRate(segmentation.sampleRate())
                .channels(segmentation.channels())
                .build();

        return postTranscriptionRequest(requestBody);
    }

    private V2DataTranscriberResponseBody postTranscriptionRequest(Object requestBody) {
        V2DataTranscriberResponseBody response = webClient.post()
                .uri(v2DataTranscriberConfigProperties.apiURL())
                .header("X-API-KEY", v2DataTranscriberConfigProperties.apiToken())
                .bodyValue(requestBody)
                .retrieve()
                .onStatus(
                        status -> status.is4xxClientError() || status.is5xxServerError(),
                        clientResponse -> clientResponse.bodyToMono(String.class)
                                .flatMap(errorBody -> {
                                    log.debug("Transcriber API error: {} {}", clientResponse.statusCode(), errorBody);
                                    return Mono.error(new RuntimeException("Cloudflare Transcriber AI Worker API failed with status " + clientResponse.statusCode()));
                                })
                )
                .bodyToMono(V2DataTranscriberResponseBody.class)
                .block();
        log.info("Transcriber response received titleLength={} transcriptChars={} notesChars={} detectedLanguage={}",
                response == null || response.getTitle() == null ? 0 : response.getTitle().length(),
                response == null || response.getFullTranscript() == null ? 0 : response.getFullTranscript().length(),
                response == null || response.getStructuredNotes() == null ? 0 : response.getStructuredNotes().length(),
                response == null ? null : response.getDetectedLanguage());
        return response;
    }
}
