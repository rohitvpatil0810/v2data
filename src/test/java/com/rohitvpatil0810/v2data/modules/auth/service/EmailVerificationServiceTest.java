package com.rohitvpatil0810.v2data.modules.auth.service;

import com.rohitvpatil0810.v2data.common.api.exceptions.BadRequestException;
import com.rohitvpatil0810.v2data.common.email.EmailService;
import com.rohitvpatil0810.v2data.common.security.TokenHasher;
import com.rohitvpatil0810.v2data.modules.auth.entity.VerificationToken;
import com.rohitvpatil0810.v2data.modules.auth.repository.VerificationTokenRepository;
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

class EmailVerificationServiceTest {

    private static final String RAW_TOKEN = "raw-verification-token";

    private VerificationTokenRepository tokenRepository;
    private UserRepository userRepository;
    private EmailService emailService;
    private PasswordEncoder passwordEncoder;
    private EmailVerificationService service;
    private User user;

    @BeforeEach
    void setUp() {
        tokenRepository = mock(VerificationTokenRepository.class);
        userRepository = mock(UserRepository.class);
        emailService = mock(EmailService.class);
        passwordEncoder = mock(PasswordEncoder.class);
        service = new EmailVerificationService(
                tokenRepository, emailService, userRepository, passwordEncoder);
        ReflectionTestUtils.setField(service, "frontendBaseUrl", "http://localhost:3000");
        user = User.builder()
                .name("Victim")
                .email("victim@example.com")
                .hashedPassword("pre-registered-hash")
                .isEmailVerified(false)
                .build();
    }

    private VerificationToken tokenCreatedAt(Instant createdAt) {
        return VerificationToken.builder()
                .hashedToken(TokenHasher.hashToken(RAW_TOKEN))
                .user(user)
                .used(false)
                .createdAt(createdAt)
                .build();
    }

    @Test
    void verifyTokenPeekDoesNotConsumeTokenOrVerifyUser() throws Exception {
        VerificationToken token = tokenCreatedAt(Instant.now());
        when(tokenRepository.findByHashedToken(TokenHasher.hashToken(RAW_TOKEN)))
                .thenReturn(Optional.of(token));

        service.verifyToken(RAW_TOKEN);

        assertFalse(token.getUsed());
        assertFalse(user.getIsEmailVerified());
        verify(userRepository, never()).save(any());
        verify(tokenRepository, never()).save(any());
    }

    @Test
    void setPasswordAfterVerificationActivatesAccountWithClickedPassword() throws Exception {
        VerificationToken token = tokenCreatedAt(Instant.now());
        when(tokenRepository.findByHashedToken(TokenHasher.hashToken(RAW_TOKEN)))
                .thenReturn(Optional.of(token));
        when(passwordEncoder.encode("ClickedPass1")).thenReturn("encoded-hash");

        service.setPasswordAfterVerification(RAW_TOKEN, "ClickedPass1");

        assertEquals("encoded-hash", user.getHashedPassword());
        assertTrue(user.getIsEmailVerified());
        assertTrue(token.getUsed());
        verify(userRepository).save(user);
        verify(tokenRepository).deleteByUser(user);
    }

    @Test
    void setPasswordWithExpiredTokenIsRejected() {
        VerificationToken token = tokenCreatedAt(Instant.now().minusSeconds(16 * 60));
        when(tokenRepository.findByHashedToken(TokenHasher.hashToken(RAW_TOKEN)))
                .thenReturn(Optional.of(token));

        assertThrows(BadRequestException.class,
                () -> service.setPasswordAfterVerification(RAW_TOKEN, "ClickedPass1"));
        assertEquals("pre-registered-hash", user.getHashedPassword());
        assertFalse(user.getIsEmailVerified());
        verify(passwordEncoder, never()).encode(any());
    }

    @Test
    void issuingNewTokenInvalidatesPreviousTokensAndLinksToVerifyRoute() {
        when(tokenRepository.save(any(VerificationToken.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        service.sendVerificationEmail(user);

        verify(tokenRepository).deleteByUser(user);
        ArgumentCaptor<VerificationToken> tokenCaptor = ArgumentCaptor.forClass(VerificationToken.class);
        verify(tokenRepository).save(tokenCaptor.capture());
        assertEquals(user, tokenCaptor.getValue().getUser());

        ArgumentCaptor<String> bodyCaptor = ArgumentCaptor.forClass(String.class);
        verify(emailService).sendEmail(eq("victim@example.com"), eq("Verify your email"), bodyCaptor.capture());
        assertTrue(bodyCaptor.getValue().contains("http://localhost:3000/verify?token="));
    }
}
