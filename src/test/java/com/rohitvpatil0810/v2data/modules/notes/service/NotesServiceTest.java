package com.rohitvpatil0810.v2data.modules.notes.service;

import com.rohitvpatil0810.v2data.modules.cloudflareR2.CloudflareR2Client;
import com.rohitvpatil0810.v2data.modules.fileUpload.entity.StoredFile;
import com.rohitvpatil0810.v2data.modules.fileUpload.service.FileUploadService;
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
import org.springframework.context.ApplicationEventPublisher;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class NotesServiceTest {

    @Test
    void generatedTitleIsStoredWhenTranscriptionCompletes() throws Exception {
        NotesRepository notesRepository = mock(NotesRepository.class);
        V2DataTranscriber transcriber = mock(V2DataTranscriber.class);
        NotesService service = new NotesService(
                mock(FileUploadService.class),
                transcriber,
                notesRepository,
                mock(NotesMapper.class),
                mock(ApplicationEventPublisher.class),
                mock(EntityManager.class),
                mock(CloudflareR2Client.class));

        Notes notes = Notes.builder()
                .id(1L)
                .file(StoredFile.builder().id(2L).build())
                .notesStatus(NotesStatus.IN_QUEUE)
                .build();
        when(notesRepository.findById(1L)).thenReturn(Optional.of(notes));
        when(notesRepository.save(any(Notes.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(transcriber.transcribeAndGenerateNotes("https://signed.example/audio.mp3"))
                .thenReturn(V2DataTranscriberResponseBody.builder()
                        .title("Budget review: spend up 12 percent")
                        .structuredNotes("## Decisions\n- Hold January campaign.")
                        .fullTranscript("Marketing spend is up twelve percent.")
                        .build());

        service.generateNotes(new NotesRequestedEvent(1L, 2L, "https://signed.example/audio.mp3"));

        ArgumentCaptor<Notes> captor = ArgumentCaptor.forClass(Notes.class);
        verify(notesRepository, times(2)).save(captor.capture());
        Notes saved = captor.getAllValues().get(1);
        assertEquals("Budget review: spend up 12 percent", saved.getTitle());
        assertEquals("## Decisions\n- Hold January campaign.", saved.getGeneratedNotes());
        assertEquals("Marketing spend is up twelve percent.", saved.getTranscription());
        assertEquals(NotesStatus.COMPLETED, saved.getNotesStatus());
    }
}
