package com.rohitvpatil0810.v2data.modules.liveRecording;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.rohitvpatil0810.v2data.modules.cloudflareR2.CloudflareR2Client;
import com.rohitvpatil0810.v2data.modules.fileUpload.entity.StoredFile;
import com.rohitvpatil0810.v2data.modules.fileUpload.repository.StoredFileRepository;
import com.rohitvpatil0810.v2data.modules.notes.entity.Notes;
import com.rohitvpatil0810.v2data.modules.notes.enums.NotesStatus;
import com.rohitvpatil0810.v2data.modules.notes.repository.NotesRepository;
import com.rohitvpatil0810.v2data.modules.users.entity.User;
import com.rohitvpatil0810.v2data.modules.v2DataTranscriber.V2DataTranscriberConfigProperties;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.BinaryMessage;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.AbstractWebSocketHandler;

import java.io.FileOutputStream;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Relays one live recording session: browser PCM frames are recorded to a
 * temporary WAV file and forwarded to the worker's Nova-3 relay; worker
 * transcript events are forwarded back to the browser. On completion the
 * WAV is uploaded to R2 and a completed note is persisted.
 *
 * <p>State is kept per session id in a map because the handler bean is a
 * singleton shared across connections.
 */
@Component
@Slf4j
public class LiveRecordingWebSocketHandler extends AbstractWebSocketHandler {

    private static final int SAMPLE_RATE = 16_000;
    private static final int CHANNELS = 1;
    private static final String LIVE_RECORDINGS_PREFIX = "live-recordings/";

    private final ObjectMapper objectMapper;
    private final CloudflareR2Client r2Client;
    private final StoredFileRepository storedFileRepository;
    private final NotesRepository notesRepository;
    private final V2DataTranscriberConfigProperties transcriberProperties;
    private final HttpClient httpClient = HttpClient.newHttpClient();

    @Value("${LIVE_WORKER_URL:ws://localhost:8787/live}")
    private String liveWorkerUrl;

    private final Map<String, SessionState> sessions = new ConcurrentHashMap<>();

    public LiveRecordingWebSocketHandler(
            ObjectMapper objectMapper,
            CloudflareR2Client r2Client,
            StoredFileRepository storedFileRepository,
            NotesRepository notesRepository,
            V2DataTranscriberConfigProperties transcriberProperties) {
        this.objectMapper = objectMapper;
        this.r2Client = r2Client;
        this.storedFileRepository = storedFileRepository;
        this.notesRepository = notesRepository;
        this.transcriberProperties = transcriberProperties;
    }

    private static final class SessionState {
        final WebSocketSession browserSession;
        final User user;
        final Path tempFile;
        FileOutputStream wavOut;
        long pcmBytes;
        WebSocket workerWs;
        final List<byte[]> pendingFrames = new ArrayList<>();
        final StringBuilder partialWorkerText = new StringBuilder();
        boolean stopRequested;
        boolean cancelled;
        boolean completed;
        boolean cleaned;

        SessionState(WebSocketSession browserSession, User user, Path tempFile, FileOutputStream wavOut) {
            this.browserSession = browserSession;
            this.user = user;
            this.tempFile = tempFile;
            this.wavOut = wavOut;
        }
    }

    @Override
    public void afterConnectionEstablished(WebSocketSession session) throws Exception {
        User user = (User) session.getAttributes().get("user");
        Path tempFile = Files.createTempFile("v2data-live-", ".wav");
        FileOutputStream wavOut = new FileOutputStream(tempFile.toFile());
        wavOut.write(new byte[44]); // Placeholder header, rewritten at finalize time.
        SessionState state = new SessionState(session, user, tempFile, wavOut);
        sessions.put(session.getId(), state);
        log.info("Live recording session {} started for user {}", session.getId(), user.getEmail());

        httpClient.newWebSocketBuilder()
                .header("X-API-Key", transcriberProperties.apiToken())
                .buildAsync(URI.create(liveWorkerUrl), new WorkerListener(state))
                .whenComplete((ws, ex) -> {
                    synchronized (state) {
                        if (ex != null) {
                            log.warn("Live worker connection failed for session {}: {}", session.getId(), ex.getMessage());
                            sendErrorAndClose(state, "Transcription service unavailable");
                            return;
                        }
                        state.workerWs = ws;
                        for (byte[] frame : state.pendingFrames) {
                            ws.sendBinary(ByteBuffer.wrap(frame), true);
                        }
                        state.pendingFrames.clear();
                        if (state.stopRequested) {
                            ws.sendText("{\"type\":\"stop\"}", true);
                        }
                    }
                });
    }

    @Override
    protected void handleBinaryMessage(WebSocketSession session, BinaryMessage message) throws Exception {
        SessionState state = sessions.get(session.getId());
        if (state == null || state.cancelled) {
            return;
        }
        ByteBuffer payload = message.getPayload();
        byte[] frame = new byte[payload.remaining()];
        payload.get(frame);

        synchronized (state) {
            state.wavOut.write(frame);
            state.pcmBytes += frame.length;
            if (state.workerWs != null) {
                state.workerWs.sendBinary(ByteBuffer.wrap(frame), true);
            } else {
                state.pendingFrames.add(frame);
            }
        }
    }

    @Override
    protected void handleTextMessage(WebSocketSession session, TextMessage message) throws Exception {
        SessionState state = sessions.get(session.getId());
        if (state == null) {
            return;
        }
        String type = objectMapper.readTree(message.getPayload()).path("type").asText("");
        if ("stop".equals(type)) {
            synchronized (state) {
                state.stopRequested = true;
                if (state.workerWs != null) {
                    state.workerWs.sendText("{\"type\":\"stop\"}", true);
                }
            }
            log.info("Live recording stop requested for session {}", session.getId());
        } else if ("cancel".equals(type)) {
            state.cancelled = true;
            if (state.workerWs != null) {
                state.workerWs.sendClose(WebSocket.NORMAL_CLOSURE, "cancel");
            }
            cleanup(state);
            session.close(CloseStatus.NORMAL);
        }
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        SessionState state = sessions.get(session.getId());
        if (state != null) {
            cleanup(state);
        }
    }

    private void handleWorkerText(SessionState state, String rawMessage) {
        JsonNode root;
        try {
            root = objectMapper.readTree(rawMessage);
        } catch (IOException e) {
            log.warn("Ignoring malformed worker message for session {}", state.browserSession.getId());
            return;
        }

        String type = root.path("type").asText("");
        switch (type) {
            case "interim", "final" -> sendText(state, rawMessage);
            case "complete" -> finalizeRecording(state, root);
            case "error" -> {
                log.warn("Live worker reported an error for session {}: {}", state.browserSession.getId(),
                        root.path("message").asText(""));
                sendErrorAndClose(state, "Transcription failed");
            }
            default -> log.debug("Ignoring unknown worker message type '{}' for session {}", type, state.browserSession.getId());
        }
    }

    private void finalizeRecording(SessionState state, JsonNode complete) {
        synchronized (state) {
            if (state.completed) {
                return;
            }
            state.completed = true;
        }
        log.info("Finalizing live recording session {} transcriptChars={}",
                state.browserSession.getId(), textOrNull(complete, "fullTranscript") == null ? 0 : textOrNull(complete, "fullTranscript").length());
        try {
            closeWavOut(state);
            try (RandomAccessFile raf = new RandomAccessFile(state.tempFile.toFile(), "rw")) {
                raf.seek(0);
                raf.write(wavHeader((int) state.pcmBytes, SAMPLE_RATE, CHANNELS));
            }

            String storageKey = LIVE_RECORDINGS_PREFIX + UUID.randomUUID() + ".wav";
            r2Client.uploadFile(storageKey, state.tempFile, "audio/wav");
            log.info("Uploaded live recording {} ({} bytes) for session {}", storageKey, state.pcmBytes, state.browserSession.getId());

            StoredFile savedFile = storedFileRepository.save(StoredFile.builder()
                    .originalFilename("live-recording.wav")
                    .storageKey(storageKey)
                    .user(state.user)
                    .build());

            Notes note = Notes.builder()
                    .file(savedFile)
                    .title(textOrNull(complete, "title"))
                    .detectedLanguage(textOrNull(complete, "detectedLanguage"))
                    .transcription(textOrNull(complete, "fullTranscript"))
                    .generatedNotes(textOrNull(complete, "structuredNotes"))
                    .notesStatus(NotesStatus.COMPLETED)
                    .build();
            Notes savedNote = notesRepository.save(note);

            String response = objectMapper.writeValueAsString(java.util.Map.of(
                    "type", "complete",
                    "noteId", savedNote.getId(),
                    "title", savedNote.getTitle() == null ? "" : savedNote.getTitle(),
                    "detectedLanguage", savedNote.getDetectedLanguage() == null ? "" : savedNote.getDetectedLanguage()));
            sendText(state, response);
            log.info("Live recording completed session {} note {} pcmBytes={}",
                    state.browserSession.getId(), savedNote.getId(), state.pcmBytes);
        } catch (Exception ex) {
            log.error("Failed to save live recording for session {}: {}",
                    state.browserSession.getId(), ex.getMessage());
            log.debug("Stack trace for failed live recording save", ex);
            sendErrorAndClose(state, "Transcription failed");
            return;
        }
        cleanup(state);
        closeQuietly(state.browserSession);
    }

    private void sendErrorAndClose(SessionState state, String message) {
        try {
            if (state.browserSession.isOpen()) {
                state.browserSession.sendMessage(new TextMessage(
                        objectMapper.writeValueAsString(Map.of("type", "error", "message", message))));
            }
        } catch (IOException ignored) {
            // Browser socket may already be gone.
        }
        cleanup(state);
        closeQuietly(state.browserSession);
    }

    private void sendText(SessionState state, String text) {
        try {
            if (state.browserSession.isOpen()) {
                state.browserSession.sendMessage(new TextMessage(text));
            }
        } catch (IOException e) {
            log.debug("Failed to send to browser session {}: {}", state.browserSession.getId(), e.getMessage());
        }
    }

    private void cleanup(SessionState state) {
        synchronized (state) {
            if (state.cleaned) {
                return;
            }
            state.cleaned = true;
            closeWavOutLocked(state);
            if (state.workerWs != null) {
                try {
                    state.workerWs.sendClose(WebSocket.NORMAL_CLOSURE, "done");
                } catch (Exception ignored) {
                    // Worker socket may already be closed.
                }
            }
            try {
                Files.deleteIfExists(state.tempFile);
            } catch (IOException e) {
                log.warn("Failed to delete live recording temp file {}: {}", state.tempFile, e.getMessage());
            }
            sessions.remove(state.browserSession.getId());
        }
    }

    private void closeWavOut(SessionState state) {
        synchronized (state) {
            closeWavOutLocked(state);
        }
    }

    private void closeWavOutLocked(SessionState state) {
        if (state.wavOut != null) {
            try {
                state.wavOut.close();
            } catch (IOException ignored) {
                // Nothing sensible to do while finalizing/cleaning up.
            }
            state.wavOut = null;
        }
    }

    private static void closeQuietly(WebSocketSession session) {
        try {
            if (session.isOpen()) {
                session.close(CloseStatus.NORMAL);
            }
        } catch (IOException ignored) {
            // Socket may already be closed.
        }
    }

    private static String textOrNull(JsonNode node, String field) {
        JsonNode value = node.path(field);
        return value.isTextual() && !value.asText().isBlank() ? value.asText() : null;
    }

    /** Canonical 44-byte WAV header for 16-bit PCM. */
    static byte[] wavHeader(int pcmBytes, int sampleRate, int channels) {
        ByteBuffer buffer = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN);
        buffer.put(bytes("RIFF"));
        buffer.putInt(36 + pcmBytes);
        buffer.put(bytes("WAVE"));
        buffer.put(bytes("fmt "));
        buffer.putInt(16);
        buffer.putShort((short) 1); // PCM
        buffer.putShort((short) channels);
        buffer.putInt(sampleRate);
        buffer.putInt(sampleRate * channels * 2); // byte rate
        buffer.putShort((short) (channels * 2)); // block align
        buffer.putShort((short) 16); // bits per sample
        buffer.put(bytes("data"));
        buffer.putInt(pcmBytes);
        return buffer.array();
    }

    private static byte[] bytes(String value) {
        return value.getBytes(java.nio.charset.StandardCharsets.US_ASCII);
    }

    /** Bridge from the JDK WebSocket client (worker side) to session handling. */
    private final class WorkerListener implements WebSocket.Listener {
        private final SessionState state;

        WorkerListener(SessionState state) {
            this.state = state;
        }

        @Override
        public void onOpen(WebSocket webSocket) {
            // JDK client sockets are demand-driven: without request(), only
            // the first text message is delivered to onText and every later
            // one (interims, finals, and the worker's final "complete") is
            // held back indefinitely. Ask for all remaining messages.
            webSocket.request(Long.MAX_VALUE);
        }

        @Override
        public CompletionStage<?> onText(WebSocket webSocket, CharSequence data, boolean last) {
            synchronized (state) {
                state.partialWorkerText.append(data);
                if (!last) {
                    return null;
                }
                String message = state.partialWorkerText.toString();
                state.partialWorkerText.setLength(0);
                handleWorkerText(state, message);
                return null;
            }
        }

        @Override
        public void onError(WebSocket webSocket, Throwable error) {
            log.warn("Live worker socket error for session {}: {}", state.browserSession.getId(), error.getMessage());
            if (!state.cancelled && !state.completed) {
                sendErrorAndClose(state, "Transcription service unavailable");
            }
        }

        @Override
        public CompletionStage<?> onClose(WebSocket webSocket, int statusCode, String reason) {
            if (!state.cancelled && !state.completed) {
                log.warn("Live worker socket closed for session {} status={}", state.browserSession.getId(), statusCode);
                sendErrorAndClose(state, "Transcription service disconnected");
            }
            return null;
        }
    }
}
