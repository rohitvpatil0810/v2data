package com.rohitvpatil0810.v2data.common.email;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EmailTemplateTest {

    @Test
    void verificationEmailContainsVerifyActionAndExpiry() {
        String html = EmailTemplate.verificationEmail("http://localhost:3000/verify?token=abc");

        assertTrue(html.contains("Verify your email"));
        assertTrue(html.contains("href=\"http://localhost:3000/verify?token=abc\""));
        assertTrue(html.contains(">Verify email</a>"));
        assertTrue(html.contains("expires in 15 minutes"));
        assertTrue(html.contains("Please do not reply"));
    }

    @Test
    void passwordResetEmailContainsResetActionAndExpiry() {
        String html = EmailTemplate.passwordResetEmail("http://localhost:3000/reset-password?token=abc");

        assertTrue(html.contains("Reset your password"));
        assertTrue(html.contains("href=\"http://localhost:3000/reset-password?token=abc\""));
        assertTrue(html.contains(">Reset password</a>"));
        assertTrue(html.contains("expires in 60 minutes"));
        assertTrue(html.contains("signed out everywhere else"));
    }

    @Test
    void linkIsHtmlEscaped() {
        String html = EmailTemplate.verificationEmail("http://localhost:3000/verify?token=a&b=\"x\"");

        assertTrue(html.contains("token=a&amp;b=&quot;x&quot;"));
        assertFalse(html.contains("token=a&b=\"x\""));
    }
}
