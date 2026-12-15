package com.rohitvpatil0810.v2data.modules.notes.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.rohitvpatil0810.v2data.modules.cloudflareR2.CloudflareR2Client;
import com.rohitvpatil0810.v2data.modules.notes.AudioSegmentationProperties;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.TimeUnit;

/**
 * Transcodes an uploaded audio file into ordered 16kHz mono WAV segments
 * stored temporarily in R2, plus a JSON manifest describing them. This is
 * the preprocessing step for streaming transcription: segment files are
 * complete, decodable audio units that can be streamed to the model one by
 * one (and deleted as they are consumed) instead of loading the whole
 * original file anywhere.
 *
 * <p>Not yet wired into note processing; the transcription switch reads the
 * returned segment list. Local working files are always removed, and on
 * failure any segments already uploaded are deleted best-effort.
 */
@Service
@Slf4j
public class AudioSegmentationService {

    public record Segment(int index, String storageKey, String signedUrl, long startOffsetMs, long durationMs) {
    }

    public record SegmentationResult(
            String jobId,
            Long sourceFileId,
            String sourceStorageKey,
            long totalDurationMs,
            int sampleRate,
            int channels,
            List<Segment> segments,
            String manifestStorageKey,
            String manifestSignedUrl) {
    }

    public static class AudioSegmentationException extends RuntimeException {
        public AudioSegmentationException(String message) {
            super(message);
        }

        public AudioSegmentationException(String message, Throwable cause) {
            super(message, cause);
        }
    }

    private final CloudflareR2Client r2Client;
    private final ObjectMapper objectMapper;
    private final AudioSegmentationProperties properties;

    public AudioSegmentationService(
            CloudflareR2Client r2Client,
            ObjectMapper objectMapper,
            AudioSegmentationProperties properties) {
        this.r2Client = r2Client;
        this.objectMapper = objectMapper;
        this.properties = properties;
    }

    /**
     * @param sourceFileId  id of the stored original (for the manifest)
     * @param sourceStorageKey R2 key of the original upload
     * @param jobId         unique processing job id, used in the temp prefix
     */
    public SegmentationResult createSegments(Long sourceFileId, String sourceStorageKey, String jobId) {
        Objects.requireNonNull(sourceFileId, "sourceFileId");
        Objects.requireNonNull(sourceStorageKey, "sourceStorageKey");
        if (jobId == null || !jobId.matches("[A-Za-z0-9_-]+")) {
            throw new IllegalArgumentException("jobId must match [A-Za-z0-9_-]+");
        }

        List<String> uploadedKeys = new ArrayList<>();
        Path workDir = null;
        try {
            Files.createDirectories(properties.workDirectory());
            workDir = Files.createTempDirectory(properties.workDirectory(), "v2data-segments-");
            Path input = workDir.resolve("input.audio");
            log.info("Segmenting file {} (sourceFileId={}, jobId={})", sourceStorageKey, sourceFileId, jobId);
            r2Client.downloadFileTo(sourceStorageKey, input);
            log.info("Downloaded source audio bytes={} jobId={}", Files.size(input), jobId);

            Path segmentsDir = Files.createDirectory(workDir.resolve("segments"));
            runProcess(List.of(
                    properties.ffmpegBinary(),
                    "-y",
                    "-i", input.toString(),
                    "-vn",
                    "-ac", String.valueOf(properties.channels()),
                    "-ar", String.valueOf(properties.sampleRate()),
                    "-c:a", "pcm_s16le",
                    "-f", "segment",
                    "-segment_time", String.valueOf(properties.segmentDurationSeconds()),
                    "-reset_timestamps", "1",
                    segmentsDir.resolve("segment-%03d.wav").toString()
            ), workDir, "ffmpeg.log");

            List<Path> segmentFiles;
            try (var stream = Files.list(segmentsDir)) {
                segmentFiles = stream
                        .filter(path -> path.getFileName().toString().endsWith(".wav"))
                        .sorted(Comparator.comparing(path -> path.getFileName().toString()))
                        .toList();
            }
            if (segmentFiles.isEmpty()) {
                throw new AudioSegmentationException("ffmpeg produced no audio segments for file " + sourceFileId);
            }

            List<Segment> segments = new ArrayList<>();
            long startOffsetMs = 0;
            for (int index = 0; index < segmentFiles.size(); index++) {
                Path segmentFile = segmentFiles.get(index);
                long durationMs = probeDurationMs(segmentFile, workDir, "probe-" + index + ".json");
                String key = properties.tempPrefix() + jobId + "/segment-%03d.wav".formatted(index);
                uploadedKeys.add(key);
                r2Client.uploadFile(key, segmentFile, "audio/wav");
                segments.add(new Segment(
                        index,
                        key,
                        r2Client.generateSignedUrl(key),
                        startOffsetMs,
                        durationMs));
                startOffsetMs += durationMs;
            }

            log.info("ffmpeg segmentation done jobId={} segments={} totalDurationMs={}",
                    jobId, segments.size(), startOffsetMs);

            String manifestKey = properties.tempPrefix() + jobId + "/manifest.json";
            Path manifestFile = workDir.resolve("manifest.json");
            Map<String, Object> manifest = new LinkedHashMap<>();
            manifest.put("jobId", jobId);
            manifest.put("sourceFileId", sourceFileId);
            manifest.put("sourceStorageKey", sourceStorageKey);
            manifest.put("totalDurationMs", startOffsetMs);
            manifest.put("sampleRate", properties.sampleRate());
            manifest.put("channels", properties.channels());
            manifest.put("segments", segments);
            Files.write(manifestFile, objectMapper.writeValueAsBytes(manifest));
            uploadedKeys.add(manifestKey);
            r2Client.uploadFile(manifestKey, manifestFile, "application/json");

            return new SegmentationResult(
                    jobId,
                    sourceFileId,
                    sourceStorageKey,
                    startOffsetMs,
                    properties.sampleRate(),
                    properties.channels(),
                    List.copyOf(segments),
                    manifestKey,
                    r2Client.generateSignedUrl(manifestKey));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            deleteUploadedQuietly(uploadedKeys);
            throw new AudioSegmentationException("Audio segmentation interrupted", e);
        } catch (IOException | RuntimeException e) {
            deleteUploadedQuietly(uploadedKeys);
            if (e instanceof AudioSegmentationException segmentationException) {
                throw segmentationException;
            }
            throw new AudioSegmentationException("Failed to segment audio for file " + sourceFileId, e);
        } finally {
            deleteRecursivelyQuietly(workDir);
        }
    }

    /** Best-effort removal of temporary segment and manifest objects. */
    public void deleteSegments(SegmentationResult result) {
        if (result == null) {
            return;
        }
        List<String> keys = new ArrayList<>();
        result.segments().forEach(segment -> keys.add(segment.storageKey()));
        keys.add(result.manifestStorageKey());
        log.info("Deleting {} temporary segment objects for job {}", keys.size(), result.jobId());
        deleteUploadedQuietly(keys);
    }

    private long probeDurationMs(Path mediaFile, Path workDir, String outputFileName) throws IOException, InterruptedException {
        Path output = workDir.resolve(outputFileName);
        runProcess(List.of(
                properties.ffprobeBinary(),
                "-v", "error",
                "-show_entries", "format=duration",
                "-of", "json",
                mediaFile.toString()
        ), workDir, output.getFileName().toString());
        double seconds = objectMapper.readTree(output.toFile()).path("format").path("duration").asDouble(0);
        return Math.round(seconds * 1000);
    }

    private void runProcess(List<String> command, Path workDir, String outputFileName) throws IOException, InterruptedException {
        Path outputFile = workDir.resolve(outputFileName);
        int exitCode;
        Files.deleteIfExists(outputFile);
        Process process = new ProcessBuilder(command)
                .directory(workDir.toFile())
                .redirectErrorStream(true)
                .redirectOutput(outputFile.toFile())
                .start();
        boolean finished = process.waitFor(properties.processTimeout().toMillis(), TimeUnit.MILLISECONDS);
        if (!finished) {
            process.destroyForcibly();
            throw new AudioSegmentationException(
                    "Process timed out after " + properties.processTimeout() + ": " + command.get(0));
        }
        exitCode = process.exitValue();
        if (exitCode != 0) {
            String logTail = "";
            try {
                String log = Files.readString(outputFile);
                logTail = log.length() > 2000 ? log.substring(log.length() - 2000) : log;
            } catch (IOException ignored) {
                // The exit code alone is enough to report the failure.
            }
            throw new AudioSegmentationException(
                    "Process failed with exit code " + exitCode + ": " + command.get(0) + ". " + logTail);
        }
    }

    private void deleteUploadedQuietly(List<String> keys) {
        for (String key : keys) {
            try {
                r2Client.deleteFile(key);
            } catch (RuntimeException e) {
                log.warn("Failed to delete temporary segment object {}", key, e);
            }
        }
    }

    private void deleteRecursivelyQuietly(Path directory) {
        if (directory == null) {
            return;
        }
        try (var stream = Files.walk(directory)) {
            stream.sorted(Comparator.reverseOrder()).forEach(path -> {
                try {
                    Files.deleteIfExists(path);
                } catch (IOException e) {
                    log.warn("Failed to delete temporary segmentation file {}", path, e);
                }
            });
        } catch (IOException e) {
            log.warn("Failed to clean temporary segmentation directory {}", directory, e);
        }
    }
}
