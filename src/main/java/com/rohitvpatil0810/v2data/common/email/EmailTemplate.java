package com.rohitvpatil0810.v2data.common.email;

/**
 * Branded transactional email layout shared by verification and password
 * reset messages. Uses table layout and inline styles with the v2data
 * palette tokens (paper/white surfaces, primary buttons, muted secondary
 * text) so it renders consistently across email clients without external
 * assets. Wordmark is styled text: the "2" uses signal-deep so it passes
 * text contrast on white like every other text pairing in the skill.
 */
public final class EmailTemplate {

    private EmailTemplate() {
    }

    public static String verificationEmail(String verificationLink) {
        return build(
                "Verify your email",
                "Confirm this email address to finish creating your v2data account. "
                        + "Then you will choose your password and sign in.",
                "Verify email",
                verificationLink,
                "This link expires in 15 minutes and works once.",
                "If you did not request this, you can ignore this email. Please do not reply.");
    }

    public static String passwordResetEmail(String resetLink) {
        return build(
                "Reset your password",
                "Choose a new password for your v2data account using the link below. "
                        + "You will be signed out everywhere else.",
                "Reset password",
                resetLink,
                "This link expires in 60 minutes and works once.",
                "If you did not request a password reset, you can ignore this email and your password will not change. Please do not reply.");
    }

    private static String build(String heading, String intro, String buttonLabel,
                                  String link, String expiryNote, String ignoreNote) {
        String escapedLink = escapeHtml(link);
        return """
                <!DOCTYPE html>
                <html>
                <head><meta charset="UTF-8"></head>
                <body style="margin:0;padding:0;background-color:#F5F2EB;font-family:Arial,Helvetica,sans-serif;">
                <table role="presentation" width="100%" cellpadding="0" cellspacing="0" style="background-color:#F5F2EB;padding:32px 16px;">
                <tr><td align="center">
                <table role="presentation" cellpadding="0" cellspacing="0" style="width:100%;max-width:560px;background-color:#FFFFFF;border:1px solid #DBD8CB;border-radius:8px;">
                <tr><td style="padding:36px 40px 0 40px;">
                <span style="font-size:22px;font-weight:bold;color:#2C4F5E;">v<span style="color:#75551B;">2</span>data</span>
                </td></tr>
                <tr><td style="padding:24px 40px 0 40px;">
                <h1 style="margin:0;font-size:24px;line-height:1.3;font-weight:bold;color:#1E262B;">__HEADING__</h1>
                <p style="margin:14px 0 0 0;font-size:16px;line-height:1.65;color:#59655F;">__INTRO__</p>
                </td></tr>
                <tr><td style="padding:28px 40px 0 40px;">
                <table role="presentation" cellpadding="0" cellspacing="0"><tr><td style="border-radius:6px;background-color:#2C4F5E;">
                <a href="__LINK__" style="display:inline-block;padding:14px 28px;font-size:16px;font-weight:bold;color:#FFFFFF;text-decoration:none;">__BUTTON__</a>
                </td></tr></table>
                </td></tr>
                <tr><td style="padding:24px 40px 0 40px;">
                <p style="margin:0;font-size:14px;line-height:1.6;color:#59655F;">__EXPIRY__ If the button does not work, copy and paste this link into your browser:</p>
                <p style="margin:8px 0 0 0;font-size:14px;line-height:1.6;word-break:break-all;"><a href="__LINK__" style="color:#2C4F5E;">__LINK_TEXT__</a></p>
                </td></tr>
                <tr><td style="padding:24px 40px 36px 40px;">
                <p style="margin:0;font-size:14px;line-height:1.6;color:#59655F;">__IGNORE__</p>
                </td></tr>
                </table>
                <p style="margin:16px 0 0 0;font-size:12px;line-height:1.5;color:#59655F;">v2data &middot; Voice to structured notes</p>
                </td></tr>
                </table>
                </body>
                </html>
                """
                .replace("__HEADING__", escapeHtml(heading))
                .replace("__INTRO__", escapeHtml(intro))
                .replace("__BUTTON__", escapeHtml(buttonLabel))
                .replace("__EXPIRY__", escapeHtml(expiryNote))
                .replace("__IGNORE__", escapeHtml(ignoreNote))
                .replace("__LINK_TEXT__", escapedLink)
                .replace("__LINK__", escapedLink);
    }

    private static String escapeHtml(String value) {
        return value
                .replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;")
                .replace("'", "&#39;");
    }
}
