package com.rohitvpatil0810.v2data.modules.auth.service;

import com.rohitvpatil0810.v2data.common.api.exceptions.BadRequestException;
import com.rohitvpatil0810.v2data.common.email.EmailService;
import com.rohitvpatil0810.v2data.common.security.TokenHasher;
import com.rohitvpatil0810.v2data.modules.auth.entity.PasswordResetToken;
import com.rohitvpatil0810.v2data.modules.auth.repository.PasswordResetTokenRepository;
import com.rohitvpatil0810.v2data.modules.auth.repository.RefreshTokenRepository;
import com.rohitvpatil0810.v2data.modules.users.entity.User;
import com.rohitvpatil0810.v2data.modules.users.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Instant;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PasswordResetServiceTest {

    private static final String RAW_TOKEN = "raw-reset-token";

    private PasswordResetTokenRepository resetTokenRepository;
    private UserRepository userRepository;
    private RefreshTokenRepository refreshTokenRepository;
    private EmailService emailService;
    private PasswordEncoder passwordEncoder;
    private PasswordResetService service;
    private User user;

    @BeforeEach
    void setUp() {
        resetTokenRepository = mock(PasswordResetTokenRepository.class);
        userRepository = mock(UserRepository.class);
        refreshTokenRepository = mock(RefreshTokenRepository.class);
        emailService = mock(EmailService.class);
        passwordEncoder = mock(PasswordEncoder.class);
        service = new PasswordResetService(
                resetTokenRepository, userRepository, refreshTokenRepository, emailService, passwordEncoder);
        ReflectionTestUtils.setField(service, "frontendBaseUrl", "http://localhost:3000");
        user = User.builder()
                .name("Verified User")
                .email("user@example.com")
                .hashedPassword("old-hash")
                .isEmailVerified(true)
                .build();
    }

    private PasswordResetToken tokenCreatedAt(Instant createdAt) {
        return PasswordResetToken.builder()
                .hashedToken(TokenHasher.hashToken(RAW_TOKEN))
                .user(user)
                .used(false)
                .createdAt(createdAt)
                .build();
    }

    @Test
    void requestForVerifiedUserInvalidatesPreviousTokensAndEmailsLink() {
        when(userRepository.findByEmail("user@example.com")).thenReturn(Optional.of(user));
        when(resetTokenRepository.save(any(PasswordResetToken.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        service.requestPasswordReset("user@example.com");

        verify(resetTokenRepository).deleteByUser(user);
        ArgumentCaptor<PasswordResetToken> tokenCaptor = ArgumentCaptor.forClass(PasswordResetToken.class);
        verify(resetTokenRepository).save(tokenCaptor.capture());
        assertEquals(user, tokenCaptor.getValue().getUser());

        ArgumentCaptor<String> bodyCaptor = ArgumentCaptor.forClass(String.class);
        verify(emailService).sendEmail(eq("user@example.com"), eq("Reset your password"), bodyCaptor.capture());
        assertTrue(bodyCaptor.getValue().contains("http://localhost:3000/reset-password?token="));
    }

    @Test
    void requestForUnknownEmailSendsNothing() {
        when(userRepository.findByEmail("nobody@example.com")).thenReturn(Optional.empty());

        service.requestPasswordReset("nobody@example.com");

        verify(resetTokenRepository, never()).save(any());
        verify(emailService, never()).sendEmail(any(), any(), any());
    }

    @Test
    void requestForUnverifiedUserSendsNothing() {
        user.setIsEmailVerified(false);
        when(userRepository.findByEmail("user@example.com")).thenReturn(Optional.of(user));

        service.requestPasswordReset("user@example.com");

        verify(resetTokenRepository, never()).save(any());
        verify(emailService, never()).sendEmail(any(), any(), any());
    }

    @Test
    void validatePeekDoesNotConsumeToken() throws Exception {
        PasswordResetToken token = tokenCreatedAt(Instant.now());
        when(resetTokenRepository.findByHashedToken(TokenHasher.hashToken(RAW_TOKEN)))
                .thenReturn(Optional.of(token));

        service.validateResetToken(RAW_TOKEN);

        assertFalse(token.getUsed());
        verify(resetTokenRepository, never()).save(any());
    }

    @Test
    void setPasswordUpdatesHashConsumesTokenAndRevokesSessions() throws Exception {
        PasswordResetToken token = tokenCreatedAt(Instant.now());
        when(resetTokenRepository.findByHashedToken(TokenHasher.hashToken(RAW_TOKEN)))
                .thenReturn(Optional.of(token));
        when(passwordEncoder.encode("NewPass1")).thenReturn("new-hash");

        service.setPasswordAfterReset(RAW_TOKEN, "NewPass1");

        assertEquals("new-hash", user.getHashedPassword());
        assertTrue(token.getUsed());
        verify(userRepository).save(user);
        verify(resetTokenRepository).deleteByUser(user);
        verify(refreshTokenRepository).deleteAllByUser(user);
    }

    @Test
    void expiredTokenIsRejected() {
        PasswordResetToken token = tokenCreatedAt(Instant.now().minusSeconds(61 * 60));
        when(resetTokenRepository.findByHashedToken(TokenHasher.hashToken(RAW_TOKEN)))
                .thenReturn(Optional.of(token));

        assertThrows(BadRequestException.class, () -> service.validateResetToken(RAW_TOKEN));
        assertEquals("old-hash", user.getHashedPassword());
    }
}
