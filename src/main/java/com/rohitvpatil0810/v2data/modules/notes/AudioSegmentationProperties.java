package com.rohitvpatil0810.v2data.modules.notes;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.nio.file.Path;
import java.time.Duration;

/**
 * Settings for transcoding uploaded audio into ordered WAV segments before
 * transcription. Bound from the {@code audio-segmentation} prefix when
 * present in configuration; every component falls back to the defaults
 * below so the service is usable with no configuration at all.
 */
@ConfigurationProperties("audio-segmentation")
public record AudioSegmentationProperties(
        Boolean enabled,
        Integer segmentDurationSeconds,
        Integer sampleRate,
        Integer channels,
        String ffmpegBinary,
        String ffprobeBinary,
        String tempPrefix,
        Duration processTimeout,
        Path workDirectory) {

    public AudioSegmentationProperties {
        if (enabled == null) {
            enabled = false;
        }
        if (segmentDurationSeconds == null || segmentDurationSeconds <= 0) {
            segmentDurationSeconds = 30;
        }
        if (sampleRate == null || sampleRate <= 0) {
            sampleRate = 16_000;
        }
        if (channels == null || channels <= 0) {
            channels = 1;
        }
        if (ffmpegBinary == null || ffmpegBinary.isBlank()) {
            ffmpegBinary = "ffmpeg";
        }
        if (ffprobeBinary == null || ffprobeBinary.isBlank()) {
            ffprobeBinary = "ffprobe";
        }
        if (tempPrefix == null || tempPrefix.isBlank()) {
            tempPrefix = "transcription-segments/";
        } else if (!tempPrefix.endsWith("/")) {
            tempPrefix = tempPrefix + "/";
        }
        if (processTimeout == null || processTimeout.isNegative() || processTimeout.isZero()) {
            processTimeout = Duration.ofMinutes(10);
        }
        if (workDirectory == null) {
            workDirectory = Path.of(System.getProperty("java.io.tmpdir"));
        }
    }
}
