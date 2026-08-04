package com.bloomsocial.pinterest.exception;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The error envelope has one job beyond formatting: report the status the caller actually deserves.
 *
 * <p>These exist because the catch-all {@code @ExceptionHandler(Exception.class)} originally
 * swallowed Spring's own routing failures, so a mistyped URL came back as a 500 — which reads as a
 * server crash and sends you debugging the wrong thing entirely.
 */
@SpringBootTest
@TestPropertySource(properties = {
        "pinterest.client-id=",
        "pinterest.client-secret=",
        "app.token-store-path=${java.io.tmpdir}/pinterest-poc-handler-test-accounts.json"
})
class GlobalExceptionHandlerTest {

    private final MockMvc mockMvc;

    @Autowired
    GlobalExceptionHandlerTest(WebApplicationContext context) {
        this.mockMvc = MockMvcBuilders.webAppContextSetup(context).build();
    }

    @Test
    void anUnknownPathIsA404NotA500() throws Exception {
        mockMvc.perform(get("/api/pinterest/does-not-exist"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.provider").value("PINTEREST"))
                .andExpect(jsonPath("$.path").value("/api/pinterest/does-not-exist"));
    }

    @Test
    void theWrongHttpMethodIsA405NotA500() throws Exception {
        // /api/pinterest/pins exists for GET and POST, but not PATCH.
        mockMvc.perform(patch("/api/pinterest/pins"))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(jsonPath("$.status").value(405));
    }

    @Test
    void anUnconfiguredConnectAttemptKeepsItsOwnStatusAndMessage() throws Exception {
        mockMvc.perform(get("/api/auth/pinterest/login-url"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.status").value(503))
                .andExpect(jsonPath("$.reconnectRequired").value(false))
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("not configured")));
    }

    @Test
    void askingForPinsWithNothingConnectedIsA404WithAnActionableMessage() throws Exception {
        mockMvc.perform(get("/api/pinterest/pins"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.message")
                        .value(org.hamcrest.Matchers.containsString("No Pinterest account is connected")));
    }
}
