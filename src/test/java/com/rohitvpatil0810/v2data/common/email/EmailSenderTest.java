package com.rohitvpatil0810.v2data.common.email;

import com.resend.services.emails.model.CreateEmailOptions;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EmailSenderTest {

    private static final class FakeSender implements EmailSender {
        private final String name;
        private int calls;
        private RuntimeException failure;

        FakeSender(String name) {
            this.name = name;
        }

        FakeSender failingWith(String message) {
            this.failure = new RuntimeException(message);
            return this;
        }

        @Override
        public String provider() {
            return name;
        }

        @Override
        public void sendEmail(String to, String subject, String htmlBody) {
            calls++;
            if (failure != null) {
                throw failure;
            }
        }
    }

    @Test
    void mailgunIsTheDefaultProvider() {
        FakeSender mailgun = new FakeSender("mailgun");
        FakeSender resend = new FakeSender("resend");

        EmailService service = new EmailService(mailgun, resend, "mailgun", "none");
        service.sendEmail("user@example.com", "Verify your email", "<p>hi</p>");

        assertEquals(1, mailgun.calls);
        assertEquals(0, resend.calls);
        assertEquals("mailgun", service.provider());
        assertEquals("none", service.fallbackProvider());
    }

    @Test
    void resendIsSelectedByEnvironmentVariableValue() {
        FakeSender mailgun = new FakeSender("mailgun");
        FakeSender resend = new FakeSender("resend");

        EmailService service = new EmailService(mailgun, resend, " RESEND ", "none");
        service.sendEmail("user@example.com", "Verify your email", "<p>hi</p>");

        assertEquals(0, mailgun.calls);
        assertEquals(1, resend.calls);
        assertEquals("resend", service.provider());
    }

    @Test
    void unknownProviderFailsFast() {
        FakeSender mailgun = new FakeSender("mailgun");
        FakeSender resend = new FakeSender("resend");

        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> new EmailService(mailgun, resend, "ses", "none"));
        assertTrue(error.getMessage().contains("EMAIL_PROVIDER"));
    }

    @Test
    void primaryFailureFailsOverToFallbackProvider() {
        FakeSender mailgun = new FakeSender("mailgun").failingWith("quota exhausted");
        FakeSender resend = new FakeSender("resend");

        EmailService service = new EmailService(mailgun, resend, "mailgun", "resend");
        service.sendEmail("user@example.com", "Verify your email", "<p>hi</p>");

        assertEquals(1, mailgun.calls);
        assertEquals(1, resend.calls);
        assertEquals("resend", service.fallbackProvider());
    }

    @Test
    void bothProvidersFailingThrowsPrimaryWithFallbackSuppressed() {
        FakeSender mailgun = new FakeSender("mailgun").failingWith("quota exhausted");
        FakeSender resend = new FakeSender("resend").failingWith("api unreachable");

        EmailService service = new EmailService(mailgun, resend, "mailgun", "resend");
        RuntimeException thrown = assertThrows(RuntimeException.class,
                () -> service.sendEmail("user@example.com", "Verify your email", "<p>hi</p>"));

        assertEquals("quota exhausted", thrown.getMessage());
        assertEquals(1, thrown.getSuppressed().length);
        assertEquals("api unreachable", thrown.getSuppressed()[0].getMessage());
    }

    @Test
    void withoutFallbackProviderPrimaryFailurePropagates() {
        FakeSender mailgun = new FakeSender("mailgun").failingWith("quota exhausted");
        FakeSender resend = new FakeSender("resend");

        EmailService service = new EmailService(mailgun, resend, "mailgun", "none");
        RuntimeException thrown = assertThrows(RuntimeException.class,
                () -> service.sendEmail("user@example.com", "Verify your email", "<p>hi</p>"));

        assertEquals("quota exhausted", thrown.getMessage());
        assertEquals(0, thrown.getSuppressed().length);
        assertEquals(0, resend.calls);
    }

    @Test
    void fallbackEqualToPrimaryFailsFast() {
        FakeSender mailgun = new FakeSender("mailgun");
        FakeSender resend = new FakeSender("resend");

        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> new EmailService(mailgun, resend, "mailgun", "mailgun"));
        assertTrue(error.getMessage().contains("EMAIL_FALLBACK_PROVIDER"));
    }

    @Test
    void unknownFallbackProviderFailsFast() {
        FakeSender mailgun = new FakeSender("mailgun");
        FakeSender resend = new FakeSender("resend");

        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> new EmailService(mailgun, resend, "mailgun", "ses"));
        assertTrue(error.getMessage().contains("EMAIL_FALLBACK_PROVIDER"));
    }

    @Test
    void resendOptionsContainFromToSubjectAndHtml() {
        ResendEmailSender sender = new ResendEmailSender("test-key", "noreply@example.com");

        CreateEmailOptions options = sender.buildOptions(
                "user@example.com", "Verify \"your\" email", "<p>Open <a href=\"x\">link</a></p>");

        assertEquals("noreply@example.com", options.getFrom());
        assertEquals(List.of("user@example.com"), options.getTo());
        assertEquals("Verify \"your\" email", options.getSubject());
        assertEquals("<p>Open <a href=\"x\">link</a></p>", options.getHtml());
    }

    @Test
    void resendWithoutConfigurationFailsBeforeAnyApiCall() {
        ResendEmailSender sender = new ResendEmailSender("", "");

        IllegalStateException error = assertThrows(IllegalStateException.class,
                () -> sender.sendEmail("user@example.com", "Verify your email", "<p>hi</p>"));
        assertTrue(error.getMessage().contains("RESEND_API_KEY"));
    }
}
