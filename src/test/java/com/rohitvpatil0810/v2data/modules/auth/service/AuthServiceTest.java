package com.rohitvpatil0810.v2data.modules.auth.service;

import com.rohitvpatil0810.v2data.common.security.JwtUtil;
import com.rohitvpatil0810.v2data.modules.auth.dto.RegistrationRequest;
import com.rohitvpatil0810.v2data.modules.auth.event.UserRegisteredEvent;
import com.rohitvpatil0810.v2data.modules.auth.repository.RefreshTokenRepository;
import com.rohitvpatil0810.v2data.modules.users.entity.User;
import com.rohitvpatil0810.v2data.modules.users.mapper.UserMapper;
import com.rohitvpatil0810.v2data.modules.users.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.authentication.AuthenticationManager;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AuthServiceTest {

    private UserRepository userRepository;
    private UserMapper userMapper;
    private ApplicationEventPublisher eventPublisher;
    private AuthService authService;

    @BeforeEach
    void setUp() {
        userRepository = mock(UserRepository.class);
        userMapper = mock(UserMapper.class);
        eventPublisher = mock(ApplicationEventPublisher.class);
        authService = new AuthService(
                userRepository,
                userMapper,
                mock(EmailVerificationService.class),
                eventPublisher,
                mock(AuthenticationManager.class),
                mock(JwtUtil.class),
                mock(RefreshTokenRepository.class));
        when(userRepository.save(any(User.class))).thenAnswer(invocation -> invocation.getArgument(0));
    }

    private RegistrationRequest request(String name, String email) {
        return RegistrationRequest.builder().name(name).email(email).build();
    }

    @Test
    void newRegistrationStoresNoPassword() {
        User mapped = User.builder().name("New User").email("new@example.com").build();
        when(userRepository.findByEmail("new@example.com")).thenReturn(Optional.empty());
        when(userMapper.toUserFromRegistrationRequest(any())).thenReturn(mapped);

        authService.registerUser(request("New User", "new@example.com"));

        assertNull(mapped.getHashedPassword());
        verify(userRepository).save(mapped);
        verify(eventPublisher).publishEvent(any(UserRegisteredEvent.class));
    }

    @Test
    void reRegisteringUnverifiedUserUpdatesNameOnlyAndKeepsPasswordUntouched() {
        User existing = User.builder()
                .name("Old Name")
                .email("pending@example.com")
                .hashedPassword("existing-hash")
                .isEmailVerified(false)
                .build();
        when(userRepository.findByEmail("pending@example.com")).thenReturn(Optional.of(existing));

        authService.registerUser(request("New Name", "pending@example.com"));

        assertEquals("New Name", existing.getName());
        assertEquals("existing-hash", existing.getHashedPassword());
        verify(eventPublisher).publishEvent(any(UserRegisteredEvent.class));
    }

    @Test
    void registeringVerifiedEmailIsANoOp() {
        User existing = User.builder()
                .name("Verified User")
                .email("verified@example.com")
                .hashedPassword("existing-hash")
                .isEmailVerified(true)
                .build();
        when(userRepository.findByEmail("verified@example.com")).thenReturn(Optional.of(existing));

        authService.registerUser(request("Other Name", "verified@example.com"));

        assertEquals("Verified User", existing.getName());
        verify(userRepository, never()).save(any());
        verify(eventPublisher, never()).publishEvent(any());
    }
}
