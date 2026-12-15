package com.rohitvpatil0810.v2data.modules.cloudflareR2;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.PutObjectResponse;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class CloudflareR2ClientTest {

    @TempDir
    Path tempDir;

    private S3Client s3Client;
    private CloudflareR2Client client;

    @BeforeEach
    void setUp() {
        CloudflareR2ConfigProperties config = new CloudflareR2ConfigProperties(
                "test-account", "test-access", "test-secret", "test-token", "test-bucket");
        client = new CloudflareR2Client(config);
        s3Client = mock(S3Client.class);
        ReflectionTestUtils.setField(client, "s3Client", s3Client);
        when(s3Client.putObject(any(PutObjectRequest.class), any(RequestBody.class)))
                .thenReturn(PutObjectResponse.builder().build());
    }

    @Test
    void pathUploadBodyCanBeReadRepeatedlyForSdkRetries() throws Exception {
        Path segment = tempDir.resolve("segment-000.wav");
        byte[] content = "segment-audio-bytes".getBytes(StandardCharsets.UTF_8);
        Files.write(segment, content);

        client.uploadFile("transcription-segments/job-1/segment-000.wav", segment, "audio/wav");

        ArgumentCaptor<RequestBody> bodyCaptor = ArgumentCaptor.forClass(RequestBody.class);
        ArgumentCaptor<PutObjectRequest> requestCaptor = ArgumentCaptor.forClass(PutObjectRequest.class);
        verify(s3Client).putObject(requestCaptor.capture(), bodyCaptor.capture());
        assertEquals("transcription-segments/job-1/segment-000.wav", requestCaptor.getValue().key());
        assertEquals("audio/wav", requestCaptor.getValue().contentType());

        RequestBody body = bodyCaptor.getValue();
        assertArrayEquals(content, body.contentStreamProvider().newStream().readAllBytes());
        assertArrayEquals(content, body.contentStreamProvider().newStream().readAllBytes());
    }

    @Test
    void fileUploadBodyCanBeReadRepeatedlyForSdkRetries() throws Exception {
        Path file = tempDir.resolve("original.wav");
        byte[] content = "original-audio".getBytes(StandardCharsets.UTF_8);
        Files.write(file, content);

        client.uploadFile(file.toFile());

        ArgumentCaptor<RequestBody> bodyCaptor = ArgumentCaptor.forClass(RequestBody.class);
        verify(s3Client).putObject(any(PutObjectRequest.class), bodyCaptor.capture());
        RequestBody body = bodyCaptor.getValue();
        assertArrayEquals(content, body.contentStreamProvider().newStream().readAllBytes());
        assertArrayEquals(content, body.contentStreamProvider().newStream().readAllBytes());
    }
}
