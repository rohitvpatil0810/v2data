package com.rohitvpatil0810.v2data.common.email;

import jakarta.mail.MessagingException;
import jakarta.mail.internet.MimeMessage;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Service;

/**
 * Sends through the SMTP relay configured by spring.mail.* (MAIL_HOST,
 * MAIL_PORT, MAIL_USERNAME, MAIL_PASSWORD). Today that relay is Mailgun
 * (smtp.mailgun.org:587); any SMTP relay works without code changes.
 *
 * The From address is the MAIL_USERNAME value when it looks like an email
 * address (the normal Mailgun SMTP login form, for example
 * postmaster@mg.example.com). API-key style usernames are skipped so the
 * relay default sender applies instead of failing address validation.
 */
@Service("mailgun")
@Slf4j
public class MailgunEmailSender implements EmailSender {

    private final JavaMailSender mailSender;
    private final String fromAddress;

    public MailgunEmailSender(
            JavaMailSender mailSender,
            @Value("${spring.mail.username:}") String fromAddress) {
        this.mailSender = mailSender;
        this.fromAddress = fromAddress;
    }

    @Override
    public String provider() {
        return "mailgun";
    }

    @Override
    public void sendEmail(String to, String subject, String htmlBody) {
        try {
            MimeMessage message = mailSender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(message, true, "UTF-8");

            helper.setTo(to);
            helper.setSubject(subject);
            if (isEmailLike(fromAddress)) {
                helper.setFrom(fromAddress);
            } else if (fromAddress != null && !fromAddress.isBlank()) {
                log.warn("MAIL_USERNAME '{}' is not an email address; sending with the relay default From", fromAddress);
            }
            helper.setText(htmlBody, true);
            mailSender.send(message);
            log.debug("Email Sent Successfully with subject {} to {}", subject, to);
        } catch (MessagingException e) {
            log.debug("Failed to send email: ", e);
            throw new RuntimeException("Failed to send email", e);
        }
    }

    private static boolean isEmailLike(String value) {
        return value != null && !value.isBlank() && value.contains("@") && !value.contains(" ");
    }
}
