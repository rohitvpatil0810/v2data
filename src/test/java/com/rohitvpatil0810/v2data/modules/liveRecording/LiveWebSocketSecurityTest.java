package com.rohitvpatil0810.v2data.modules.liveRecording;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Regression test for the live socket handshake reaching the ticket
 * interceptor: without the /ws/live permit rule, Spring Security rejects
 * the header-less browser upgrade with 403 before the interceptor runs.
 */
@SpringBootTest
@AutoConfigureMockMvc
class LiveWebSocketSecurityTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void liveSocketWithoutTicketIsRejectedByTicketInterceptor() throws Exception {
        // Servlet path inside the configured /api context path.
        mockMvc.perform(get("/ws/live")
                        .header("Origin", "http://localhost:3000"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void liveSocketWithInvalidTicketIsRejectedByTicketInterceptor() throws Exception {
        mockMvc.perform(get("/ws/live")
                        .queryParam("ticket", "invalid")
                        .header("Origin", "http://localhost:3000"))
                .andExpect(status().isUnauthorized());
    }
}
