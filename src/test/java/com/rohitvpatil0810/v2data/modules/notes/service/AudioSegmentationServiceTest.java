package com.rohitvpatil0810.v2data.modules.notes.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.rohitvpatil0810.v2data.modules.cloudflareR2.CloudflareR2Client;
import com.rohitvpatil0810.v2data.modules.fileUpload.entity.StoredFile;
import com.rohitvpatil0810.v2data.modules.notes.AudioSegmentationProperties;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AudioSegmentationServiceTest {

    @TempDir
    Path tempDir;

    private CloudflareR2Client r2Client;
    private AudioSegmentationService service;
    private Path fixture;
    private final List<String> uploadedKeys = new ArrayList<>();
    private byte[] manifestBytes;

    @BeforeAll
    static void requireFfmpeg() throws IOException, InterruptedException {
        boolean available = false;
        try {
            available = new ProcessBuilder("ffmpeg", "-version").start().waitFor() == 0
                    && new ProcessBuilder("ffprobe", "-version").start().waitFor() == 0;
        } catch (IOException ignored) {
            available = false;
        }
        Assumptions.assumeTrue(available, "ffmpeg/ffprobe not available; segmentation test skipped");
    }

    @BeforeEach
    void setUp() throws IOException, InterruptedException {
        fixture = tempDir.resolve("source.wav");
        int exit = new ProcessBuilder(
                "ffmpeg", "-y",
                "-f", "lavfi", "-i", "sine=frequency=1000:duration=5:sample_rate=44100",
                "-c:a", "pcm_s16le", fixture.toString())
                .redirectError(ProcessBuilder.Redirect.DISCARD)
                .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                .start()
                .waitFor();
        assertEquals(0, exit, "fixture generation failed");

        r2Client = mock(CloudflareR2Client.class);
        doAnswer(invocation -> {
                    Path destination = invocation.getArgument(1);
                    Files.copy(fixture, destination, StandardCopyOption.REPLACE_EXISTING);
                    return null;
                })
                .when(r2Client).downloadFileTo(eq("uploads/original.wav"), any(Path.class));
        doAnswer(invocation -> {
                    String key = invocation.getArgument(0);
                    Path file = invocation.getArgument(1);
                    String contentType = invocation.getArgument(2);
                    uploadedKeys.add(key);
                    if ("application/json".equals(contentType)) {
                        manifestBytes = Files.readAllBytes(file);
                    }
                    return null;
                })
                .when(r2Client).uploadFile(any(String.class), any(Path.class), any(String.class));
        when(r2Client.generateSignedUrl(any(String.class)))
                .thenAnswer(invocation -> "signed://" + invocation.getArgument(0));

        AudioSegmentationProperties properties = new AudioSegmentationProperties(
                false, 2, 16_000, 1, "ffmpeg", "ffprobe",
                "test-segments/", Duration.ofMinutes(2), tempDir);
        service = new AudioSegmentationService(r2Client, new ObjectMapper(), properties);
    }

    private StoredFile sourceFile() {
        return StoredFile.builder()
                .id(9L)
                .originalFilename("original.wav")
                .storageKey("uploads/original.wav")
                .build();
    }

    @Test
    void segmentsAudioIntoOrderedWavSegmentsWithManifest() throws Exception {
        AudioSegmentationService.SegmentationResult result = service.createSegments(sourceFile(), "job-1");

        assertEquals("job-1", result.jobId());
        assertEquals(9L, result.sourceFileId());
        assertEquals(16_000, result.sampleRate());
        assertEquals(1, result.channels());
        assertEquals(3, result.segments().size());
        assertTrue(result.totalDurationMs() >= 4_900 && result.totalDurationMs() <= 5_100,
                "totalDurationMs=" + result.totalDurationMs());

        assertEquals("test-segments/job-1/segment-000.wav", result.segments().get(0).storageKey());
        assertEquals("test-segments/job-1/segment-001.wav", result.segments().get(1).storageKey());
        assertEquals("test-segments/job-1/segment-002.wav", result.segments().get(2).storageKey());
        assertEquals(0, result.segments().get(0).startOffsetMs());
        assertTrue(result.segments().get(1).startOffsetMs() >= 1_900
                && result.segments().get(1).startOffsetMs() <= 2_100);
        assertTrue(result.segments().get(2).durationMs() >= 900 && result.segments().get(2).durationMs() <= 1_100);
        assertTrue(result.segments().get(0).signedUrl().startsWith("signed://test-segments/job-1/"));

        JsonNode manifest = new ObjectMapper().readTree(manifestBytes);
        assertEquals("job-1", manifest.path("jobId").asText());
        assertEquals(3, manifest.path("segments").size());
        assertEquals("test-segments/job-1/segment-000.wav",
                manifest.path("segments").get(0).path("storageKey").asText());
    }

    @Test
    void deleteSegmentsRemovesSegmentsAndManifest() {
        AudioSegmentationService.SegmentationResult result = service.createSegments(sourceFile(), "job-2");

        service.deleteSegments(result);

        verify(r2Client, times(4)).deleteFile(any(String.class));
    }
}
