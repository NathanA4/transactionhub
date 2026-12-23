package com.transactionhub.gateway;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

@SpringBootTest(properties = {
    "simulator.processing-delay=0ms", "simulator.slow-delay=300ms", "simulator.timeout-delay=1500ms"})
@AutoConfigureMockMvc
class AuthorizationTest {

    @Autowired
    private MockMvc mockMvc;

    @ParameterizedTest
    @CsvSource(nullValues = "none", value = {
        "tok_visa,               APPROVED, none",
        "tok_mastercard,         APPROVED, none",
        "tok_declined,           DECLINED, card_declined",
        "tok_insufficient_funds, DECLINED, insufficient_funds",
        "tok_expired_card,       DECLINED, expired_card"
    })
    void eachTestCardGivesItsResult(String card, String result, String declineCode) throws Exception {
        authorize(newReference(), 1000, card)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.authorization.status").value(result))
                .andExpect(jsonPath("$.authorization.decline_code").value(declineCode))
                .andExpect(jsonPath("$.gateway").value("Simulated Gateway"));
    }

    @Test
    void retryingWithTheSameReferenceReturnsTheFirstAnswer() throws Exception {
        String reference = newReference();
        String first = JsonPath.read(authorize(reference, 1000, "tok_visa").andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString(), "$.authorization.id");

        authorize(reference, 1000, "tok_visa")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.authorization.id").value(first));
    }

    @Test
    void reusingAReferenceForADifferentPaymentIsRefused() throws Exception {
        String reference = newReference();
        authorize(reference, 1000, "tok_visa");

        authorize(reference, 9999, "tok_visa")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("reference_reused"));
    }

    @Test
    void aTimedOutAuthorizationCanBeLookedUpBeforeTheAnswerArrives() throws Exception {
        String reference = newReference();
        CompletableFuture<Integer> slowAnswer = CompletableFuture.supplyAsync(() -> {
            try {
                return authorize(reference, 1000, "tok_timeout").andReturn().getResponse().getStatus();
            } catch (Exception ex) {
                throw new IllegalStateException(ex);
            }
        });

        String status = waitForLookup(reference);

        assertThat(status).isEqualTo("APPROVED");
        assertThat(slowAnswer).isNotDone();
        assertThat(slowAnswer.get()).isEqualTo(201);
    }

    @Test
    void theSlowCardTakesLongerButIsApproved() throws Exception {
        long start = System.nanoTime();

        authorize(newReference(), 1000, "tok_slow").andExpect(jsonPath("$.authorization.status").value("APPROVED"));

        assertThat(Duration.ofNanos(System.nanoTime() - start)).isGreaterThanOrEqualTo(Duration.ofMillis(300));
    }

    @ParameterizedTest
    @ValueSource(strings = {"4242424242424242", "4242 4242 4242 4242", "5555-5555-5555-4444"})
    void refusesAnythingThatLooksLikeARealCardNumber(String cardNumber) throws Exception {
        authorize(newReference(), 1000, cardNumber)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("real_card_number"));
    }

    @Test
    void refusesAnUnknownTestCard() throws Exception {
        authorize(newReference(), 1000, "tok_unknown")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("unknown_test_card"));
    }

    @Test
    void unknownReferenceIsNotFound() throws Exception {
        mockMvc.perform(get("/v1/authorizations/{reference}", newReference()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("authorization_not_found"));
    }

    @Test
    void rejectsInvalidRequests() throws Exception {
        mockMvc.perform(post("/v1/authorizations").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reference\": \"r1\", \"amount\": 0, \"currency\": \"CAD\", \"card_token\": \"tok_visa\"}"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post("/v1/authorizations").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reference\": \"r2\", \"amount\": 100, \"currency\": \"cad\", \"card_token\": \"tok_visa\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void healthEndpointReportsUp() throws Exception {
        mockMvc.perform(get("/actuator/health")).andExpect(jsonPath("$.status").value("UP"));
    }

    private String waitForLookup(String reference) throws Exception {
        for (int attempt = 0; attempt < 50; attempt++) {
            var response = mockMvc.perform(get("/v1/authorizations/{reference}", reference)).andReturn().getResponse();
            if (response.getStatus() == 200) {
                return JsonPath.read(response.getContentAsString(), "$.authorization.status");
            }
            Thread.sleep(20);
        }
        throw new AssertionError("Authorization was never recorded");
    }

    private ResultActions authorize(String reference, long amount, String cardToken) throws Exception {
        return mockMvc.perform(post("/v1/authorizations").contentType(MediaType.APPLICATION_JSON).content("""
                {"reference": "%s", "amount": %d, "currency": "CAD", "card_token": "%s"}
                """.formatted(reference, amount, cardToken)));
    }

    private static String newReference() {
        return "pi_" + UUID.randomUUID();
    }
}
