package com.rohitvpatil0810.v2data.modules.notes.service;

import com.rohitvpatil0810.v2data.common.api.exceptions.BadRequestException;
import com.rohitvpatil0810.v2data.modules.cloudflareR2.CloudflareR2Client;
import com.rohitvpatil0810.v2data.modules.fileUpload.dto.FileSignedUrlResponse;
import com.rohitvpatil0810.v2data.modules.fileUpload.entity.StoredFile;
import com.rohitvpatil0810.v2data.modules.fileUpload.repository.StoredFileRepository;
import com.rohitvpatil0810.v2data.modules.fileUpload.service.FileUploadService;
import com.rohitvpatil0810.v2data.modules.notes.AudioSegmentationProperties;
import com.rohitvpatil0810.v2data.modules.notes.entity.Notes;
import com.rohitvpatil0810.v2data.modules.notes.enums.NotesStatus;
import com.rohitvpatil0810.v2data.modules.notes.event.NotesRequestedEvent;
import com.rohitvpatil0810.v2data.modules.notes.mapper.NotesMapper;
import com.rohitvpatil0810.v2data.modules.notes.repository.NotesRepository;
import com.rohitvpatil0810.v2data.modules.v2DataTranscriber.dto.V2DataTranscriberResponseBody;
import com.rohitvpatil0810.v2data.modules.v2DataTranscriber.service.V2DataTranscriber;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import com.rohitvpatil0810.v2data.modules.users.entity.User;
import org.junit.jupiter.api.AfterEach;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.time.Duration;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class NotesServiceTest {

    private NotesRepository notesRepository;
    private V2DataTranscriber transcriber;
    private AudioSegmentationService segmentationService;
    private StoredFileRepository storedFileRepository;
    private FileUploadService fileUploadService;
    private ApplicationEventPublisher eventPublisher;

    private NotesService service(boolean segmentationEnabled) {
        notesRepository = mock(NotesRepository.class);
        transcriber = mock(V2DataTranscriber.class);
        segmentationService = mock(AudioSegmentationService.class);
        storedFileRepository = mock(StoredFileRepository.class);
        fileUploadService = mock(FileUploadService.class);
        eventPublisher = mock(ApplicationEventPublisher.class);
        AudioSegmentationProperties properties = new AudioSegmentationProperties(
                segmentationEnabled, 30, 16_000, 1, "ffmpeg", "ffprobe",
                "transcription-segments/", Duration.ofMinutes(10), null);
        return new NotesService(
                fileUploadService,
                transcriber,
                notesRepository,
                mock(NotesMapper.class),
                eventPublisher,
                mock(EntityManager.class),
                mock(CloudflareR2Client.class),
                segmentationService,
                properties,
                storedFileRepository);
    }

    private Notes notes() {
        return Notes.builder()
                .id(1L)
                .file(StoredFile.builder().id(2L).build())
                .notesStatus(NotesStatus.IN_QUEUE)
                .build();
    }

    private NotesRequestedEvent event() {
        return new NotesRequestedEvent(1L, 2L, "https://signed.example/audio.mp3");
    }

    private V2DataTranscriberResponseBody workerResponse() {
        return V2DataTranscriberResponseBody.builder()
                .title("Budget review: spend up 12 percent")
                .structuredNotes("## Decisions\n- Hold January campaign.")
                .fullTranscript("Marketing spend is up twelve percent.")
                .detectedLanguage("en")
                .build();
    }

    private void stubNotes(Notes notes) {
        when(notesRepository.findById(1L)).thenReturn(Optional.of(notes));
        when(notesRepository.save(any(Notes.class))).thenAnswer(invocation -> invocation.getArgument(0));
    }

    private Notes lastSaved() {
        ArgumentCaptor<Notes> captor = ArgumentCaptor.forClass(Notes.class);
        verify(notesRepository, times(2)).save(captor.capture());
        return captor.getAllValues().get(1);
    }

    @Test
    void generatedTitleIsStoredWhenTranscriptionCompletes() throws Exception {
        NotesService service = service(false);
        Notes notes = notes();
        stubNotes(notes);
        when(transcriber.transcribeAndGenerateNotes("https://signed.example/audio.mp3"))
                .thenReturn(workerResponse());

        service.generateNotes(event());

        Notes saved = lastSaved();
        assertEquals("Budget review: spend up 12 percent", saved.getTitle());
        assertEquals("en", saved.getDetectedLanguage());
        assertEquals("## Decisions\n- Hold January campaign.", saved.getGeneratedNotes());
        assertEquals("Marketing spend is up twelve percent.", saved.getTranscription());
        assertEquals(NotesStatus.COMPLETED, saved.getNotesStatus());
        verify(segmentationService, never()).createSegments(any(), any(), any());
    }

    @Test
    void enabledSegmentationStreamsSegmentsAndCleansThemUp() throws Exception {
        NotesService service = service(true);
        Notes notes = notes();
        stubNotes(notes);

        AudioSegmentationService.SegmentationResult segmentation = new AudioSegmentationService.SegmentationResult(
                "job-1", 2L, "uploads/audio.mp3", 30_000, 16_000, 1,
                List.of(new AudioSegmentationService.Segment(0, "seg/key.wav", "signed://seg/key.wav", 0, 30_000)),
                "seg/manifest.json", "signed://seg/manifest.json");
        when(storedFileRepository.findById(2L)).thenReturn(Optional.of(
                StoredFile.builder().id(2L).storageKey("uploads/audio.mp3").build()));
        when(segmentationService.createSegments(eq(2L), eq("uploads/audio.mp3"), any(String.class)))
                .thenReturn(segmentation);
        when(transcriber.transcribeSegments(segmentation)).thenReturn(workerResponse());

        service.generateNotes(event());

        Notes saved = lastSaved();
        assertEquals(NotesStatus.COMPLETED, saved.getNotesStatus());
        assertEquals("en", saved.getDetectedLanguage());
        verify(segmentationService).deleteSegments(segmentation);
        verify(transcriber, never()).transcribeAndGenerateNotes(any());
    }

    @Test
    void segmentationFailureFallsBackToDirectTranscription() throws Exception {
        NotesService service = service(true);
        Notes notes = notes();
        stubNotes(notes);
        when(storedFileRepository.findById(2L)).thenReturn(Optional.of(
                StoredFile.builder().id(2L).storageKey("uploads/audio.mp3").build()));
        when(segmentationService.createSegments(any(), any(String.class), any(String.class)))
                .thenThrow(new AudioSegmentationService.AudioSegmentationException("ffmpeg failed"));
        when(transcriber.transcribeAndGenerateNotes("https://signed.example/audio.mp3"))
                .thenReturn(workerResponse());

        service.generateNotes(event());

        Notes saved = lastSaved();
        assertEquals(NotesStatus.COMPLETED, saved.getNotesStatus());
        assertEquals("Budget review: spend up 12 percent", saved.getTitle());
        verify(segmentationService, never()).deleteSegments(any());
    }

    @Test
    void segmentedTranscriptionFailureFallsBackToDirectTranscription() throws Exception {
        NotesService service = service(true);
        Notes notes = notes();
        stubNotes(notes);
        when(storedFileRepository.findById(2L)).thenReturn(Optional.of(
                StoredFile.builder().id(2L).storageKey("uploads/audio.mp3").build()));

        AudioSegmentationService.SegmentationResult segmentation = new AudioSegmentationService.SegmentationResult(
                "job-1", 2L, "uploads/audio.mp3", 30_000, 16_000, 1,
                List.of(new AudioSegmentationService.Segment(0, "seg/key.wav", "signed://seg/key.wav", 0, 30_000)),
                "seg/manifest.json", "signed://seg/manifest.json");
        when(segmentationService.createSegments(eq(2L), eq("uploads/audio.mp3"), any(String.class)))
                .thenReturn(segmentation);
        when(transcriber.transcribeSegments(segmentation))
                .thenThrow(new RuntimeException("Cloudflare Transcriber AI Worker API failed with status 500"));
        when(transcriber.transcribeAndGenerateNotes("https://signed.example/audio.mp3"))
                .thenReturn(workerResponse());

        service.generateNotes(event());

        Notes saved = lastSaved();
        assertEquals(NotesStatus.COMPLETED, saved.getNotesStatus());
        assertEquals("Budget review: spend up 12 percent", saved.getTitle());
        verify(segmentationService).deleteSegments(segmentation);
    }

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    private void authenticateAsOwner() {
        User owner = User.builder().id(7L).email("owner@example.com").build();
        var context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(new UsernamePasswordAuthenticationToken(owner, null));
        SecurityContextHolder.setContext(context);
    }

    private Notes failedNotes() {
        return Notes.builder()
                .id(1L)
                .file(StoredFile.builder().id(2L)
                        .user(User.builder().id(7L).email("owner@example.com").build())
                        .build())
                .notesStatus(NotesStatus.FAILED)
                .title("old title")
                .detectedLanguage("en")
                .transcription("old transcript")
                .generatedNotes("old notes")
                .build();
    }

    @Test
    void retryFailedNoteResetsResultsAndRequeuesProcessing() throws Exception {
        NotesService service = service(true);
        authenticateAsOwner();
        Notes notes = failedNotes();
        stubNotes(notes);
        when(fileUploadService.getSignedUrl(2L)).thenReturn(
                FileSignedUrlResponse.builder().signedURL("https://signed.example/audio.mp3").build());

        service.retryNotes(1L);

        assertNull(notes.getTitle());
        assertNull(notes.getDetectedLanguage());
        assertNull(notes.getTranscription());
        assertNull(notes.getGeneratedNotes());
        assertEquals(NotesStatus.IN_QUEUE, notes.getNotesStatus());
        verify(notesRepository).save(notes);

        ArgumentCaptor<NotesRequestedEvent> eventCaptor = ArgumentCaptor.forClass(NotesRequestedEvent.class);
        verify(eventPublisher).publishEvent(eventCaptor.capture());
        assertEquals(1L, eventCaptor.getValue().getId());
        assertEquals(2L, eventCaptor.getValue().getFileId());
        assertEquals("https://signed.example/audio.mp3", eventCaptor.getValue().getFileUrl());
    }

    @Test
    void retryNonFailedNoteIsRejected() {
        NotesService service = service(true);
        authenticateAsOwner();
        Notes notes = failedNotes();
        notes.setNotesStatus(NotesStatus.COMPLETED);
        stubNotes(notes);

        assertThrows(BadRequestException.class, () -> service.retryNotes(1L));
        verify(notesRepository, never()).save(any());
        verify(eventPublisher, never()).publishEvent(any(NotesRequestedEvent.class));
    }
}
