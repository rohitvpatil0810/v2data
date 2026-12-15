package com.rohitvpatil0810.v2data.common.email;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

import java.util.Locale;

/**
 * Sends through the provider selected by EMAIL_PROVIDER ("mailgun" by
 * default, or "resend"), asynchronously. When EMAIL_FALLBACK_PROVIDER names
 * the other provider, a failure from the primary (for example an exhausted
 * quota) retries the same message through the fallback; if both fail, the
 * primary failure is thrown with the fallback failure suppressed. Unset or
 * "none" disables failover. Callers depend on this class only; provider
 * specifics stay in the senders.
 *
 * <p>Deliberately does not implement {@link EmailSender}: with {@code @Async}
 * present, implementing an interface makes Spring create a JDK dynamic proxy
 * that cannot be injected into fields typed by this concrete class. Keeping
 * the class interface-free lets the async proxy be a subclass proxy instead.
 */
@Service
@Slf4j
public class EmailService {

    private final EmailSender primarySender;
    private final EmailSender fallbackSender;
    private final String configuredProvider;
    private final String configuredFallbackProvider;

    public EmailService(
            @Qualifier("mailgun") EmailSender mailgunSender,
            @Qualifier("resend") EmailSender resendSender,
            @Value("${EMAIL_PROVIDER:mailgun}") String configuredProvider,
            @Value("${EMAIL_FALLBACK_PROVIDER:none}") String configuredFallbackProvider) {
        String normalizedProvider = normalize(configuredProvider);
        this.configuredProvider = normalizedProvider;
        this.primarySender = switch (normalizedProvider) {
            case "mailgun" -> mailgunSender;
            case "resend" -> resendSender;
            default -> throw new IllegalArgumentException(
                    "Unsupported EMAIL_PROVIDER '" + configuredProvider + "'. Supported values: mailgun, resend");
        };

        String normalizedFallback = normalize(configuredFallbackProvider);
        if (normalizedFallback.isEmpty() || normalizedFallback.equals("none")) {
            this.configuredFallbackProvider = "none";
            this.fallbackSender = null;
        } else if (normalizedFallback.equals(normalizedProvider)) {
            throw new IllegalArgumentException(
                    "EMAIL_FALLBACK_PROVIDER must differ from EMAIL_PROVIDER ('" + normalizedProvider + "')");
        } else {
            this.configuredFallbackProvider = normalizedFallback;
            this.fallbackSender = switch (normalizedFallback) {
                case "mailgun" -> mailgunSender;
                case "resend" -> resendSender;
                default -> throw new IllegalArgumentException(
                        "Unsupported EMAIL_FALLBACK_PROVIDER '" + configuredFallbackProvider
                                + "'. Supported values: mailgun, resend, none");
            };
        }
    }

    private static String normalize(String value) {
        return value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
    }

    public String provider() {
        return configuredProvider;
    }

    public String fallbackProvider() {
        return configuredFallbackProvider;
    }

    @Async
    public void sendEmail(String to, String subject, String htmlBody) {
        try {
            primarySender.sendEmail(to, subject, htmlBody);
        } catch (RuntimeException primaryError) {
            if (fallbackSender == null) {
                throw primaryError;
            }
            try {
                fallbackSender.sendEmail(to, subject, htmlBody);
                log.warn("Email delivery failed via {} ({}); delivered via fallback {} to {}",
                        configuredProvider, primaryError.getMessage(), configuredFallbackProvider, to, primaryError);
            } catch (RuntimeException fallbackError) {
                primaryError.addSuppressed(fallbackError);
                throw primaryError;
            }
        }
    }
}
