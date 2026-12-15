package com.rohitvpatil0810.v2data.modules.users.dto;

import lombok.Builder;
import lombok.Data;

import java.time.Instant;

@Data
@Builder
public class CurrentUserResponse {
    private Long id;
    private String name;
    private String email;
    private Boolean isEmailVerified;
    private Instant createdAt;
}
