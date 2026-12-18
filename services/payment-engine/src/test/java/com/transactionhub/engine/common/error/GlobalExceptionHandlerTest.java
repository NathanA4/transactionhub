package com.transactionhub.engine.common.error;

import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.transactionhub.engine.support.IntegrationTest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@IntegrationTest
@WithMockUser
@Import(GlobalExceptionHandlerTest.ProbeController.class)
class GlobalExceptionHandlerTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void validationFailureNamesTheOffendingParameter() throws Exception {
        mockMvc.perform(post("/test/charges").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\": -5, \"currency\": \"usd\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.type").value("invalid_request_error"))
                .andExpect(jsonPath("$.error.code").value("parameter_invalid"))
                .andExpect(jsonPath("$.error.param").value("amount"))
                .andExpect(jsonPath("$.error.request_id").exists());
    }

    @Test
    void malformedJsonIsAClientError() throws Exception {
        mockMvc.perform(post("/test/charges").contentType(MediaType.APPLICATION_JSON).content("{not json"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("invalid_request"));
    }

    @Test
    void domainNotFoundUsesResourceMissingCode() throws Exception {
        mockMvc.perform(get("/test/charges/ch_123"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("resource_missing"))
                .andExpect(jsonPath("$.error.message").value("No such charge: 'ch_123'"));
    }

    @Test
    void unknownRouteReturnsEnvelopeNotHtml() throws Exception {
        mockMvc.perform(get("/v1/does-not-exist"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("resource_missing"));
    }

    @Test
    void unsupportedMethodIs405() throws Exception {
        mockMvc.perform(delete("/test/charges"))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(jsonPath("$.error.code").value("method_not_allowed"));
    }

    @Test
    void permissionFailureIs403NotAServerError() throws Exception {
        mockMvc.perform(get("/test/forbidden"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.type").value("permission_error"))
                .andExpect(jsonPath("$.error.code").value("permission_denied"));
    }

    @Test
    void unexpectedFailureDoesNotLeakInternals() throws Exception {
        mockMvc.perform(get("/test/boom").header("X-Request-Id", "trace-abc-123"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.error.type").value("api_error"))
                .andExpect(jsonPath("$.error.request_id").value("trace-abc-123"))
                .andExpect(header().string("X-Request-Id", "trace-abc-123"))
                .andExpect(content().string(not(containsString("db-password"))));
    }

    record ChargeRequest(@Positive long amount, @NotBlank String currency) {}

    @RestController
    static class ProbeController {

        @PostMapping("/test/charges")
        String create(@Valid @RequestBody ChargeRequest request) {
            return "ok";
        }

        @GetMapping("/test/charges/{id}")
        String get(@PathVariable String id) {
            throw ApiException.notFound("charge", id);
        }

        @GetMapping("/test/forbidden")
        String forbidden() {
            throw new AccessDeniedException("denied");
        }

        @GetMapping("/test/boom")
        String boom() {
            throw new IllegalStateException("connection refused: db-password=hunter2");
        }
    }
}
