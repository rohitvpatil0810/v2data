package com.rohitvpatil0810.v2data.modules.auth.service;

import com.rohitvpatil0810.v2data.common.api.exceptions.BadRequestException;
import com.rohitvpatil0810.v2data.common.email.EmailService;
import com.rohitvpatil0810.v2data.common.security.TokenGenerator;
import com.rohitvpatil0810.v2data.common.security.TokenHasher;
import com.rohitvpatil0810.v2data.modules.auth.entity.PasswordResetToken;
import com.rohitvpatil0810.v2data.modules.auth.repository.PasswordResetTokenRepository;
import com.rohitvpatil0810.v2data.modules.auth.repository.RefreshTokenRepository;
import com.rohitvpatil0810.v2data.modules.users.entity.User;
import com.rohitvpatil0810.v2data.modules.users.repository.UserRepository;
import jakarta.transaction.Transactional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.NoSuchElementException;
import java.util.Optional;

/**
 * Password reset for verified accounts. Requesting a reset always behaves
 * the same from the outside (the caller sends one generic response), but a
 * token is only created and emailed when the account exists and its email
 * is verified. Tokens are single-use, expire after 60 minutes, and a new
 * request invalidates earlier ones. Completing a reset revokes every
 * refresh token, signing the user out everywhere else.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class PasswordResetService {

    private static final long RESET_TOKEN_EXPIRATION_SECONDS = 60 * 60;

    private final PasswordResetTokenRepository passwordResetTokenRepository;
    private final UserRepository userRepository;
    private final RefreshTokenRepository refreshTokenRepository;
    private final EmailService emailService;
    private final PasswordEncoder passwordEncoder;

    @Value("${app.frontend-base-url}")
    private String frontendBaseUrl;

    @Transactional
    public void requestPasswordReset(String email) {
        Optional<User> user = userRepository.findByEmail(email)
                .filter(candidate -> Boolean.TRUE.equals(candidate.getIsEmailVerified()));
        if (user.isEmpty()) {
            log.debug("Password reset requested for unknown or unverified email");
            return;
        }

        User account = user.get();
        passwordResetTokenRepository.deleteByUser(account);

        String rawToken = TokenGenerator.generateRawToken();
        PasswordResetToken token = PasswordResetToken.builder()
                .hashedToken(TokenHasher.hashToken(rawToken))
                .user(account)
                .build();
        passwordResetTokenRepository.save(token);

        String resetLink = frontendBaseUrl + "/reset-password?token=" + rawToken;
        String body = "<p>Click the link to reset your password:</p>" +
                "<a href=\"" + resetLink + "\">Reset Password</a>" +
                "<p>This link expires in 60 minutes. If you did not request this, you can ignore this email.</p>";
        emailService.sendEmail(account.getEmail(), "Reset your password", body);
        log.info("Password reset email queued for {}", account.getEmail());
    }

    /** Validates a reset token without consuming it (peek for the form). */
    public void validateResetToken(String rawToken) throws BadRequestException {
        getValidToken(rawToken);
    }

    @Transactional
    public void setPasswordAfterReset(String rawToken, String rawPassword) throws BadRequestException {
        PasswordResetToken token = getValidToken(rawToken);

        User user = token.getUser();
        user.setHashedPassword(passwordEncoder.encode(rawPassword));
        userRepository.save(user);

        token.setUsed(true);
        passwordResetTokenRepository.save(token);
        passwordResetTokenRepository.deleteByUser(user);
        refreshTokenRepository.deleteAllByUser(user);
        log.info("Password reset completed for {}", user.getEmail());
    }

    private PasswordResetToken getValidToken(String rawToken) throws BadRequestException {
        try {
            String hashedToken = TokenHasher.hashToken(rawToken);
            PasswordResetToken token = passwordResetTokenRepository.findByHashedToken(hashedToken).orElseThrow();

            if (token.getCreatedAt().plusSeconds(RESET_TOKEN_EXPIRATION_SECONDS).isBefore(Instant.now())
                    || Boolean.TRUE.equals(token.getUsed())) {
                throw new BadRequestException("Password reset link expired");
            }
            return token;
        } catch (NoSuchElementException e) {
            throw new BadRequestException("Password reset failed");
        }
    }
}
