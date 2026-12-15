package com.rohitvpatil0810.v2data.common.email;

import jakarta.mail.MessagingException;
import jakarta.mail.internet.MimeMessage;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Service;

/**
 * Sends through the SMTP relay configured by spring.mail.* (MAIL_HOST,
 * MAIL_PORT, MAIL_USERNAME, MAIL_PASSWORD). Today that relay is Mailgun
 * (smtp.mailgun.org:587); any SMTP relay works without code changes.
 */
@Service("mailgun")
@RequiredArgsConstructor
@Slf4j
public class MailgunEmailSender implements EmailSender {

    private final JavaMailSender mailSender;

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
            helper.setText(htmlBody, true);
            mailSender.send(message);
            log.debug("Email Sent Successfully with subject {} to {}", subject, to);
        } catch (MessagingException e) {
            log.debug("Failed to send email: ", e);
            throw new RuntimeException("Failed to send email", e);
        }
    }
}
