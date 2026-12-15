package com.rohitvpatil0810.v2data.modules.auth.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Builder;
import lombok.Data;

@Data
@Builder
public class VerifySetPasswordRequest {

    @NotBlank(message = "Verification token cannot be empty")
    private String token;

    @Size(min = 6, max = 20, message = "Password must be between 6 and 20 characters")
    @NotBlank(message = "Password cannot be empty")
    private String password;
}
