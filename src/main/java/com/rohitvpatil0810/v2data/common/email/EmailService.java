package com.rohitvpatil0810.v2data.common.email;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

import java.util.Locale;

/**
 * Selects the active {@link EmailSender} by the EMAIL_PROVIDER environment
 * variable ("mailgun" by default, or "resend") and sends asynchronously.
 * Callers depend on this class only; provider specifics stay in the senders.
 */
@Service
public class EmailService implements EmailSender {

    private final EmailSender primarySender;
    private final String configuredProvider;

    public EmailService(
            @Qualifier("mailgun") EmailSender mailgunSender,
            @Qualifier("resend") EmailSender resendSender,
            @Value("${EMAIL_PROVIDER:mailgun}") String configuredProvider) {
        String normalized = configuredProvider == null ? "" : configuredProvider.trim().toLowerCase(Locale.ROOT);
        this.configuredProvider = normalized;
        this.primarySender = switch (normalized) {
            case "mailgun" -> mailgunSender;
            case "resend" -> resendSender;
            default -> throw new IllegalArgumentException(
                    "Unsupported EMAIL_PROVIDER '" + configuredProvider + "'. Supported values: mailgun, resend");
        };
    }

    @Override
    public String provider() {
        return configuredProvider;
    }

    @Override
    @Async
    public void sendEmail(String to, String subject, String htmlBody) {
        primarySender.sendEmail(to, subject, htmlBody);
    }
}
