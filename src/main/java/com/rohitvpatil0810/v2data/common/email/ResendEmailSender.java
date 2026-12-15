package com.rohitvpatil0810.v2data.common.email;

import com.resend.Resend;
import com.resend.core.exception.ResendException;
import com.resend.services.emails.model.CreateEmailOptions;
import com.resend.services.emails.model.CreateEmailResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * Sends through the Resend HTTPS API using the official Resend Java SDK
 * (com.resend:resend-java). Requires RESEND_API_KEY and RESEND_FROM (an
 * address on a domain verified in Resend) in the environment. The SDK
 * client is created lazily so Mailgun mode never needs Resend settings.
 */
@Service("resend")
@Slf4j
public class ResendEmailSender implements EmailSender {

    private final String apiKey;
    private final String from;
    private Resend resendClient;

    public ResendEmailSender(
            @Value("${RESEND_API_KEY:}") String apiKey,
            @Value("${RESEND_FROM:}") String from) {
        this.apiKey = apiKey;
        this.from = from;
    }

    @Override
    public String provider() {
        return "resend";
    }

    @Override
    public void sendEmail(String to, String subject, String htmlBody) {
        if (apiKey == null || apiKey.isBlank() || from == null || from.isBlank()) {
            throw new IllegalStateException(
                    "Resend is selected (EMAIL_PROVIDER=resend) but RESEND_API_KEY or RESEND_FROM is not set");
        }

        try {
            CreateEmailResponse response = resend().emails().send(buildOptions(to, subject, htmlBody));
            log.debug("Email sent via Resend (id {}) with subject {} to {}", response.getId(), subject, to);
        } catch (ResendException e) {
            throw new RuntimeException("Failed to send email via Resend", e);
        }
    }

    CreateEmailOptions buildOptions(String to, String subject, String htmlBody) {
        return CreateEmailOptions.builder()
                .from(from)
                .to(to)
                .subject(subject)
                .html(htmlBody)
                .build();
    }

    private synchronized Resend resend() {
        if (resendClient == null) {
            resendClient = new Resend(apiKey);
        }
        return resendClient;
    }
}
