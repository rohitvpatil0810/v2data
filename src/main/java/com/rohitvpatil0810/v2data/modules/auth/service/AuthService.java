package com.rohitvpatil0810.v2data.modules.auth.service;

import com.rohitvpatil0810.v2data.common.api.exceptions.BadTokenException;
import com.rohitvpatil0810.v2data.common.api.exceptions.ForbiddenException;
import com.rohitvpatil0810.v2data.common.api.exceptions.TokenExpiredException;
import com.rohitvpatil0810.v2data.common.security.JwtUtil;
import com.rohitvpatil0810.v2data.common.security.TokenHasher;
import com.rohitvpatil0810.v2data.modules.auth.dto.LiveTicketResponse;
import com.rohitvpatil0810.v2data.modules.auth.dto.LoginRequest;
import com.rohitvpatil0810.v2data.modules.auth.dto.LoginResponse;
import com.rohitvpatil0810.v2data.modules.auth.dto.RefreshTokenRequest;
import com.rohitvpatil0810.v2data.modules.auth.dto.RegistrationRequest;
import com.rohitvpatil0810.v2data.modules.auth.entity.RefreshToken;
import com.rohitvpatil0810.v2data.modules.auth.event.UserRegisteredEvent;
import com.rohitvpatil0810.v2data.modules.auth.repository.RefreshTokenRepository;
import com.rohitvpatil0810.v2data.modules.users.entity.User;
import com.rohitvpatil0810.v2data.modules.users.mapper.UserMapper;
import com.rohitvpatil0810.v2data.modules.users.repository.UserRepository;
import jakarta.transaction.Transactional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;

import java.util.NoSuchElementException;

@Slf4j
@Service
@RequiredArgsConstructor
public class AuthService {

    private final UserRepository userRepository;
    private final UserMapper userMapper;
    private final EmailVerificationService emailVerificationService;
    private final ApplicationEventPublisher eventPublisher;
    private final AuthenticationManager authenticationManager;
    private final JwtUtil jwtUtil;
    private final RefreshTokenRepository refreshTokenRepository;

    @Transactional
    public void registerUser(RegistrationRequest userData) {
        User user = userRepository.findByEmail(userData.getEmail())
                .orElseGet(() -> userMapper.toUserFromRegistrationRequest(userData));

        if (Boolean.TRUE.equals(user.getIsEmailVerified())) {
            return;
        }

        // No password is collected or stored at registration. The clicker sets
        // it after proving mailbox ownership via the verification token
        // (EmailVerificationService.setPasswordAfterVerification).
        user.setName(userData.getName());

        User savedUser = userRepository.save(user);

        // Publish event after saving user
        eventPublisher.publishEvent(new UserRegisteredEvent(savedUser.getId()));
    }

    public LiveTicketResponse generateLiveTicket(User user) {
        return LiveTicketResponse.builder()
                .ticket(jwtUtil.generateLiveTicket(user))
                .expiresInSeconds(120)
                .build();
    }

    public LoginResponse login(LoginRequest loginRequest) {
        Authentication authentication = authenticationManager.authenticate(
                new UsernamePasswordAuthenticationToken(loginRequest.getEmail(), loginRequest.getPassword())
        );

        User user = (User) authentication.getPrincipal();

        String refreshToken = jwtUtil.generateRefreshToken(user);
        String accessToken = jwtUtil.generateAccessToken(user);

        RefreshToken refreshTokenRecord = RefreshToken.builder()
                .hashedRefreshToken(TokenHasher.hashToken(refreshToken))
                .user(user)
                .build();

        refreshTokenRepository.save(refreshTokenRecord);

        return LoginResponse.builder()
                .accessToken(accessToken)
                .refreshToken(refreshToken)
                .build();
    }

    @Transactional
    public LoginResponse refreshToken(RefreshTokenRequest refreshTokenRequest) throws TokenExpiredException, BadTokenException, ForbiddenException {
        try {
            jwtUtil.verifyRefreshToken(refreshTokenRequest.getRefreshToken());

            String hashedRefreshToken = TokenHasher.hashToken(refreshTokenRequest.getRefreshToken());

            RefreshToken refreshToken = refreshTokenRepository.findByHashedRefreshToken(hashedRefreshToken).orElseThrow();

            User user = refreshToken.getUser();

            if (!user.isEnabled()) {
                throw new ForbiddenException("User account is not active");
            }

            String newRefreshToken = jwtUtil.generateRefreshToken(user);
            String newAccessToken = jwtUtil.generateAccessToken(user);

            RefreshToken newRefreshTokenRecord = RefreshToken.builder()
                    .hashedRefreshToken(TokenHasher.hashToken(newRefreshToken))
                    .user(user)
                    .build();

            refreshTokenRepository.delete(refreshToken);
            refreshTokenRepository.save(newRefreshTokenRecord);

            return LoginResponse.builder()
                    .accessToken(newAccessToken)
                    .refreshToken(newRefreshToken)
                    .build();
        } catch (NoSuchElementException e) {
            throw new TokenExpiredException("Refresh token is no longer valid");
        }
    }

    @Transactional
    public void logout(RefreshTokenRequest refreshTokenRequest) {
        String hashedRefreshToken = TokenHasher.hashToken(refreshTokenRequest.getRefreshToken());

        refreshTokenRepository.deleteByHashedRefreshToken(hashedRefreshToken);
    }

}
