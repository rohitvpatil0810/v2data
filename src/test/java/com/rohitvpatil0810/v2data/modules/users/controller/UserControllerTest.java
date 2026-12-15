package com.rohitvpatil0810.v2data.modules.users.controller;

import com.rohitvpatil0810.v2data.common.api.exceptions.UnauthorizedException;
import com.rohitvpatil0810.v2data.common.api.responses.ApiResponse;
import com.rohitvpatil0810.v2data.modules.users.dto.CurrentUserResponse;
import com.rohitvpatil0810.v2data.modules.users.entity.User;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class UserControllerTest {

    private final UserController controller = new UserController();

    @Test
    void returnsProfileOfAuthenticatedPrincipal() throws Exception {
        Instant createdAt = Instant.parse("2026-12-15T10:00:00Z");
        User user = User.builder()
                .id(7L)
                .name("Rohit Patil")
                .email("rohit@example.com")
                .hashedPassword("hash")
                .isEmailVerified(true)
                .createdAt(createdAt)
                .build();

        ApiResponse.ResponseBody<?> body =
                (ApiResponse.ResponseBody<?>) controller.getCurrentUser(user).getBody();
        CurrentUserResponse data = (CurrentUserResponse) body.data();

        assertEquals(7L, data.getId());
        assertEquals("Rohit Patil", data.getName());
        assertEquals("rohit@example.com", data.getEmail());
        assertEquals(Boolean.TRUE, data.getIsEmailVerified());
        assertEquals(createdAt, data.getCreatedAt());
    }

    @Test
    void missingPrincipalIsUnauthorized() {
        UnauthorizedException error = assertThrows(UnauthorizedException.class,
                () -> controller.getCurrentUser(null));
        assertTrue(error.getMessage().contains("No authenticated user"));
    }
}
