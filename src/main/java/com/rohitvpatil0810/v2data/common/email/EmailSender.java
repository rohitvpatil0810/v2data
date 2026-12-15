package com.rohitvpatil0810.v2data.common.email;

/**
 * A transactional email provider. Implementations are selected by the
 * EMAIL_PROVIDER environment variable in {@link EmailService}:
 * "mailgun" (SMTP relay, default) or "resend" (HTTPS API).
 */
public interface EmailSender {

    String provider();

    void sendEmail(String to, String subject, String htmlBody);
}
