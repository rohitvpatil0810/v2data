package com.rohitvpatil0810.v2data.modules.auth.dto;

import lombok.Builder;
import lombok.Data;

@Data
@Builder
public class LiveTicketResponse {
    private String ticket;
    private long expiresInSeconds;
}
