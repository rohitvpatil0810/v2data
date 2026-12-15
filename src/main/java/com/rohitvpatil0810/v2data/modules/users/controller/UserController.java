package com.rohitvpatil0810.v2data.modules.users.controller;

import com.rohitvpatil0810.v2data.common.api.exceptions.UnauthorizedException;
import com.rohitvpatil0810.v2data.common.api.responses.ApiResponse;
import com.rohitvpatil0810.v2data.common.api.responses.SuccessResponse;
import com.rohitvpatil0810.v2data.modules.users.dto.CurrentUserResponse;
import com.rohitvpatil0810.v2data.modules.users.entity.User;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/users")
public class UserController {

    @GetMapping("/me")
    public ApiResponse<CurrentUserResponse> getCurrentUser(@AuthenticationPrincipal User user) throws UnauthorizedException {
        if (user == null) {
            throw new UnauthorizedException("No authenticated user");
        }
        CurrentUserResponse response = CurrentUserResponse.builder()
                .id(user.getId())
                .name(user.getName())
                .email(user.getEmail())
                .isEmailVerified(user.getIsEmailVerified())
                .createdAt(user.getCreatedAt())
                .build();
        return new SuccessResponse<>("Current user fetched successfully", response);
    }
}
