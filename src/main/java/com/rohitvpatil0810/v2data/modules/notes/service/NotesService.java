package com.rohitvpatil0810.v2data.modules.notes.service;

import com.rohitvpatil0810.v2data.common.api.exceptions.BadRequestException;
import com.rohitvpatil0810.v2data.common.api.exceptions.NotFoundException;
import com.rohitvpatil0810.v2data.modules.cloudflareR2.CloudflareR2Client;
import com.rohitvpatil0810.v2data.modules.fileUpload.entity.StoredFile;
import com.rohitvpatil0810.v2data.modules.fileUpload.repository.StoredFileRepository;
import com.rohitvpatil0810.v2data.modules.fileUpload.service.FileUploadService;
import com.rohitvpatil0810.v2data.modules.notes.dto.NotesRequest;
import com.rohitvpatil0810.v2data.modules.notes.dto.NotesRequestResponse;
import com.rohitvpatil0810.v2data.modules.notes.dto.NotesWithFileDTO;
import com.rohitvpatil0810.v2data.modules.notes.entity.Notes;
import com.rohitvpatil0810.v2data.modules.notes.enums.NotesStatus;
import com.rohitvpatil0810.v2data.modules.notes.event.NotesRequestedEvent;
import com.rohitvpatil0810.v2data.modules.notes.AudioSegmentationProperties;
import com.rohitvpatil0810.v2data.modules.notes.mapper.NotesMapper;
import com.rohitvpatil0810.v2data.modules.notes.repository.NotesRepository;
import com.rohitvpatil0810.v2data.modules.users.entity.User;
import com.rohitvpatil0810.v2data.modules.v2DataTranscriber.dto.V2DataTranscriberResponseBody;
import com.rohitvpatil0810.v2data.modules.v2DataTranscriber.service.V2DataTranscriber;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class NotesService {

    private final FileUploadService fileUploadService;
    private final V2DataTranscriber v2DataTranscriber;
    private final NotesRepository notesRepository;
    private final NotesMapper notesMapper;
    private final ApplicationEventPublisher eventPublisher;
    private final EntityManager entityManager;
    private final CloudflareR2Client cloudflareR2Client;
    private final AudioSegmentationService audioSegmentationService;
    private final AudioSegmentationProperties audioSegmentationProperties;
    private final StoredFileRepository storedFileRepository;

    @Transactional
    public NotesRequestResponse queueNotesRequest(NotesRequest notesRequest) throws NotFoundException, BadRequestException {
        try {
            // This will throw File not found exception if the fileId is not associated with authenticated user
            String fileUrl = fileUploadService.getSignedUrl(notesRequest.getFileId()).getSignedURL();

            Notes notes = Notes.builder()
                    .file(StoredFile.builder().id(notesRequest.getFileId()).build())
                    .notesStatus(NotesStatus.IN_QUEUE)
                    .notes(notesRequest.getNotes())
                    .build();

            Notes savedNotes = notesRepository.save(notes);
            entityManager.refresh(savedNotes);
            eventPublisher.publishEvent(new NotesRequestedEvent(savedNotes.getId(), notesRequest.getFileId(), fileUrl));

            return notesMapper.toNotesRequestResponse(savedNotes);
        } catch (DataIntegrityViolationException ex) {
            throw new RuntimeException(new BadRequestException("File already being processed."));
        }
    }

    /**
     * Re-queues a failed note for processing without creating a new row:
     * clears the previous attempt's results, resets the status, and
     * republishes the processing event against the same note and file.
     */
    @Transactional
    public NotesRequestResponse retryNotes(Long notesId) throws NotFoundException, BadRequestException {
        Notes notes = getNoteByNotesId(notesId);

        if (notes.getNotesStatus() != NotesStatus.FAILED) {
            throw new BadRequestException("Only failed notes can be retried");
        }

        Long fileId = notes.getFile().getId();
        String fileUrl = fileUploadService.getSignedUrl(fileId).getSignedURL();

        notes.setTitle(null);
        notes.setDetectedLanguage(null);
        notes.setTranscription(null);
        notes.setGeneratedNotes(null);
        notes.setNotesStatus(NotesStatus.IN_QUEUE);
        notes.setUpdatedAt(Instant.now());

        Notes savedNotes = notesRepository.save(notes);
        log.info("Retrying failed notes request {} for file {}", notesId, fileId);
        eventPublisher.publishEvent(new NotesRequestedEvent(savedNotes.getId(), fileId, fileUrl));

        return notesMapper.toNotesRequestResponse(savedNotes);
    }

    public void generateNotes(NotesRequestedEvent notesRequestedEvent) throws NotFoundException {
        Notes notes = notesRepository.findById(notesRequestedEvent.getId()).orElseThrow(
                () -> new NotFoundException("Notes Request cannot be located.")
        );

        notes.setNotesStatus(NotesStatus.PROCESSING);
        notes.setUpdatedAt(Instant.now());
        notesRepository.save(notes);
        log.info("Processing notes request {} (segmentationEnabled={})",
                notes.getId(), audioSegmentationProperties.enabled());
        try {
            V2DataTranscriberResponseBody responseBody = transcribe(notes, notesRequestedEvent);
            log.info("Transcription completed for note {} titleLength={} transcriptChars={} notesChars={} detectedLanguage={}",
                    notes.getId(),
                    responseBody.getTitle() == null ? 0 : responseBody.getTitle().length(),
                    responseBody.getFullTranscript() == null ? 0 : responseBody.getFullTranscript().length(),
                    responseBody.getStructuredNotes() == null ? 0 : responseBody.getStructuredNotes().length(),
                    responseBody.getDetectedLanguage());

            notes.setTitle(responseBody.getTitle());
            notes.setDetectedLanguage(responseBody.getDetectedLanguage());
            notes.setGeneratedNotes(responseBody.getStructuredNotes());
            notes.setTranscription(responseBody.getFullTranscript());
            notes.setNotesStatus(NotesStatus.COMPLETED);
            notes.setUpdatedAt(Instant.now());

            notesRepository.save(notes);
        } catch (RuntimeException ex) {
            log.error("Notes generation failed for note {}: {}", notes.getId(), ex.getMessage());
            log.debug("Stack trace for failed note {}", notes.getId(), ex);
            notes.setNotesStatus(NotesStatus.FAILED);
            notesRepository.save(notes);
        }
    }

    /**
     * Transcribes through segmented Nova-3 streaming when segmentation is
     * enabled, falling back to the direct whole-file path when segmentation
     * or the segmented transcription itself fails (for example a Nova-3
     * rate-limit or quota error at connect time). Temporary segments are
     * always deleted once the worker has consumed them.
     */
    private V2DataTranscriberResponseBody transcribe(Notes notes, NotesRequestedEvent notesRequestedEvent) {
        if (!Boolean.TRUE.equals(audioSegmentationProperties.enabled())) {
            return v2DataTranscriber.transcribeAndGenerateNotes(notesRequestedEvent.getFileUrl());
        }

        // notes.getFile() is a lazy proxy and this method runs outside a
        // Hibernate session, so load the stored file explicitly (the
        // repository call runs in its own transaction and initializes the
        // scalar fields segmentation needs).
        Long sourceFileId = notes.getFile().getId();
        StoredFile sourceFile = storedFileRepository.findById(sourceFileId)
                .orElseThrow(() -> new IllegalStateException("Stored file not found for segmentation: " + sourceFileId));

        AudioSegmentationService.SegmentationResult segmentation = null;
        try {
            String jobId = "note-" + notes.getId() + "-" + UUID.randomUUID();
            segmentation = audioSegmentationService.createSegments(sourceFile.getId(), sourceFile.getStorageKey(), jobId);
            log.info("Segmented note {} into {} segments ({}ms) jobId={}",
                    notes.getId(), segmentation.segments().size(), segmentation.totalDurationMs(), jobId);
            try {
                return v2DataTranscriber.transcribeSegments(segmentation);
            } catch (RuntimeException ex) {
                log.warn("Segmented transcription failed for note {} ({}); falling back to direct transcription",
                        notes.getId(), ex.getMessage());
                return v2DataTranscriber.transcribeAndGenerateNotes(notesRequestedEvent.getFileUrl());
            }
        } catch (AudioSegmentationService.AudioSegmentationException ex) {
            log.warn("Audio segmentation failed for note {} ({}); falling back to direct transcription",
                    notes.getId(), ex.getMessage());
            return v2DataTranscriber.transcribeAndGenerateNotes(notesRequestedEvent.getFileUrl());
        } finally {
            if (segmentation != null) {
                audioSegmentationService.deleteSegments(segmentation);
            }
        }
    }

    public Page<NotesWithFileDTO> getNotesByUser(Pageable pageable) {
        User user = (User) SecurityContextHolder.getContext().getAuthentication().getPrincipal();
        return notesRepository.findNotesByUserId(user.getId(), pageable);
    }

    public NotesRequestResponse getNotesRequestStatus(Long notesId) throws NotFoundException {
        Notes notes = getNoteByNotesId(notesId);
        return notesMapper.toNotesRequestResponse(notes);
    }

    public NotesWithFileDTO getNotesByNotesId(Long notesId) throws NotFoundException {
        Notes notes = getNoteByNotesId(notesId);

        return notesMapper.toNotesWithFileDTO(notes);
    }

    public void deleteNotesByNoteId(Long noteId) throws NotFoundException {
        // throw error if notes does not belong to user logged in
        Notes notes = getNoteByNotesId(noteId);
        StoredFile storedFile = notes.getFile();

        cloudflareR2Client.deleteFile(storedFile.getStorageKey());

        // also deletes file associated in notes table
        notesRepository.delete(notes);
    }

    private Notes getNoteByNotesId(Long notesId) throws NotFoundException {
        Notes notes = notesRepository.findById(notesId).orElseThrow(
                () -> new NotFoundException("Notes not found")
        );

        User user = (User) SecurityContextHolder.getContext().getAuthentication().getPrincipal();
        if (!user.getId().equals(notes.getFile().getUser().getId())) {
            throw new NotFoundException("Notes not found");
        }

        return notes;
    }
}
