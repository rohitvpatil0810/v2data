package com.rohitvpatil0810.v2data.common.email;

import jakarta.mail.MessagingException;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.mail.javamail.JavaMailSender;

import java.util.Properties;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class MailgunEmailSenderTest {

    private MimeMessage sendAndCapture(JavaMailSender mailSender, MailgunEmailSender sender) throws MessagingException {
        MimeMessage message = new MimeMessage(Session.getInstance(new Properties()));
        when(mailSender.createMimeMessage()).thenReturn(message);
        sender.sendEmail("user@example.com", "Verify your email", "<p>hi</p>");
        ArgumentCaptor<MimeMessage> captor = ArgumentCaptor.forClass(MimeMessage.class);
        verify(mailSender).send(captor.capture());
        return captor.getValue();
    }

    @Test
    void usesMailUsernameAsFromAddress() throws Exception {
        JavaMailSender mailSender = mock(JavaMailSender.class);
        MailgunEmailSender sender = new MailgunEmailSender(mailSender, "postmaster@mg.example.com");

        MimeMessage sent = sendAndCapture(mailSender, sender);

        assertEquals("postmaster@mg.example.com", sent.getFrom()[0].toString());
    }

    @Test
    void blankUsernameLeavesDefaultFromUnset() throws Exception {
        JavaMailSender mailSender = mock(JavaMailSender.class);
        MailgunEmailSender sender = new MailgunEmailSender(mailSender, "");

        MimeMessage sent = sendAndCapture(mailSender, sender);

        assertNull(sent.getFrom());
    }

    @Test
    void apiKeyStyleUsernameIsSkippedInsteadOfFailing() throws Exception {
        JavaMailSender mailSender = mock(JavaMailSender.class);
        MailgunEmailSender sender = new MailgunEmailSender(mailSender, "api-key-12345");

        MimeMessage sent = sendAndCapture(mailSender, sender);

        assertNull(sent.getFrom());
    }
}
