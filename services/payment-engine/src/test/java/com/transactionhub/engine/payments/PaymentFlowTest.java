package com.transactionhub.engine.payments;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.transactionhub.engine.gateway.GatewayAuthorization;
import com.transactionhub.engine.gateway.GatewayClient;
import com.transactionhub.engine.gateway.GatewayException;
import com.transactionhub.engine.support.IntegrationTest;
import jakarta.persistence.EntityManager;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

/**
 * Whole payments from start to finish, through the API with a real sign-in. Only the gateway is faked, and it
 * answers by test card the same way the simulator does. Each other test class covers one step in detail.
 */
@IntegrationTest
@Transactional
class PaymentFlowTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private PaymentExpiryService expiry;

    @Autowired
    private PaymentRecoveryService recovery;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private EntityManager entityManager;

    @MockitoBean
    private GatewayClient gateway;

    private String token;

    /** What the gateway has decided so far, by reference, so a lookup after a timeout finds it. */
    private final Map<String, GatewayAuthorization> decided = new HashMap<>();

    @BeforeEach
    void signIn() throws Exception {
        String email = "owner-" + UUID.randomUUID() + "@example.com";
        mockMvc.perform(post("/v1/merchants").contentType(MediaType.APPLICATION_JSON).content("""
                {"business_name": "Northstar Coffee", "default_currency": "CAD", "full_name": "Test Owner",
                 "email": "%s", "password": "sandbox-password-1"}
                """.formatted(email))).andExpect(status().isCreated());
        String login = mockMvc.perform(post("/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\": \"" + email + "\", \"password\": \"sandbox-password-1\"}"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        token = JsonPath.read(login, "$.token");

        when(gateway.authorize(anyString(), anyLong(), anyString(), anyString())).thenAnswer(call -> {
            String reference = call.getArgument(0);
            String card = call.getArgument(3);
            GatewayAuthorization answer = new GatewayAuthorization("auth_" + reference, reference,
                    call.getArgument(1), call.getArgument(2),
                    card.equals("tok_declined") ? GatewayAuthorization.Status.DECLINED
                            : GatewayAuthorization.Status.APPROVED,
                    card.equals("tok_declined") ? "card_declined" : null, Instant.now());
            decided.put(reference, answer);
            if (card.equals("tok_timeout")) {
                // Decided, but the answer never makes it back in time.
                throw new GatewayException(GatewayException.Kind.TIMEOUT, null, "Gateway did not answer in time", null);
            }
            return answer;
        });
        when(gateway.find(anyString())).thenAnswer(call -> Optional.ofNullable(decided.get(call.getArgument(0))));
    }

    @Test
    void payStraightAway() throws Exception {
        String id = payStraightAwayFlow();

        fetch(id).andExpect(jsonPath("$.amount_captured").value(2550));
        mockMvc.perform(get("/v1/payment-intents").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(jsonPath("$.data[0].id").value(id));
    }

    @Test
    void holdThenCapturePart() throws Exception {
        String id = holdThenCaptureFlow();

        fetch(id).andExpect(jsonPath("$.amount").value(2550))
                .andExpect(jsonPath("$.amount_captured").value(2000));
    }

    @Test
    void holdThenCancel() throws Exception {
        String id = holdThenCancelFlow();

        fetch(id).andExpect(jsonPath("$.cancellation_reason").value("ABANDONED"));
        call("capture", id, null).andExpect(status().isConflict());
    }

    @Test
    void declinedIsFinal() throws Exception {
        String id = declinedFlow();

        call("confirm", id, "{\"payment_method\": \"tok_visa\"}").andExpect(status().isConflict());
        call("cancel", id, null).andExpect(status().isConflict());
        call("capture", id, null).andExpect(status().isConflict());
    }

    @Test
    void cancelBeforePaying() throws Exception {
        String id = cancelBeforePayingFlow();

        call("confirm", id, "{\"payment_method\": \"tok_visa\"}").andExpect(status().isConflict());
    }

    @Test
    void neverConfirmedExpires() throws Exception {
        String id = neverConfirmedFlow();

        call("confirm", id, "{\"payment_method\": \"tok_visa\"}").andExpect(status().isConflict());
    }

    @Test
    void neverCapturedExpires() throws Exception {
        String id = neverCapturedFlow();

        call("capture", id, null).andExpect(status().isConflict());
    }

    @Test
    void timeoutThenRecovered() throws Exception {
        String id = timeoutThenRecoveredFlow();

        fetch(id).andExpect(jsonPath("$.gateway_authorization_id").value("auth_" + id));
    }

    /** Between them, the flows above take every move the state machine allows, and no other. */
    @Test
    void theFlowsCoverTheWholeStateMachine() throws Exception {
        List<String> ids = List.of(payStraightAwayFlow(), holdThenCaptureFlow(), holdThenCancelFlow(),
                declinedFlow(), cancelBeforePayingFlow(), neverConfirmedFlow(), neverCapturedFlow(),
                timeoutThenRecoveredFlow());

        Set<String> taken = new HashSet<>();
        for (String id : ids) {
            String history = mockMvc.perform(get("/v1/payment-intents/{id}/history", id)
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                    .andReturn().getResponse().getContentAsString();
            List<String> from = JsonPath.read(history, "$.data[1:].from_status");
            List<String> to = JsonPath.read(history, "$.data[1:].to_status");
            for (int i = 0; i < from.size(); i++) {
                taken.add(from.get(i) + " -> " + to.get(i));
            }
        }

        Set<String> allowed = new HashSet<>();
        for (PaymentIntentStatus status : PaymentIntentStatus.values()) {
            status.allowedNext().forEach(next -> allowed.add(status + " -> " + next));
        }
        assertThat(taken).isEqualTo(allowed);
    }

    private String payStraightAwayFlow() throws Exception {
        String id = create("AUTOMATIC");
        call("confirm", id, "{\"payment_method\": \"tok_visa\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SUCCEEDED"));
        return id;
    }

    private String holdThenCaptureFlow() throws Exception {
        String id = create("MANUAL");
        call("confirm", id, "{\"payment_method\": \"tok_mastercard\"}")
                .andExpect(jsonPath("$.status").value("REQUIRES_CAPTURE"))
                .andExpect(jsonPath("$.amount_capturable").value(2550));
        call("capture", id, "{\"amount_to_capture\": 2000}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SUCCEEDED"));
        return id;
    }

    private String holdThenCancelFlow() throws Exception {
        String id = create("MANUAL");
        call("confirm", id, "{\"payment_method\": \"tok_visa\"}").andExpect(jsonPath("$.status").value("REQUIRES_CAPTURE"));
        call("cancel", id, "{\"cancellation_reason\": \"ABANDONED\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELED"));
        return id;
    }

    private String declinedFlow() throws Exception {
        String id = create("AUTOMATIC");
        call("confirm", id, "{\"payment_method\": \"tok_declined\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DECLINED"))
                .andExpect(jsonPath("$.decline.code").value("card_declined"));
        return id;
    }

    private String cancelBeforePayingFlow() throws Exception {
        String id = create("AUTOMATIC");
        call("cancel", id, null).andExpect(jsonPath("$.status").value("CANCELED"));
        return id;
    }

    private String neverConfirmedFlow() throws Exception {
        String id = create("AUTOMATIC");
        expireNow(id);
        fetch(id).andExpect(jsonPath("$.status").value("EXPIRED"));
        return id;
    }

    private String neverCapturedFlow() throws Exception {
        String id = create("MANUAL");
        call("confirm", id, "{\"payment_method\": \"tok_visa\"}").andExpect(jsonPath("$.status").value("REQUIRES_CAPTURE"));
        expireNow(id);
        fetch(id).andExpect(jsonPath("$.status").value("EXPIRED"));
        return id;
    }

    private String timeoutThenRecoveredFlow() throws Exception {
        String id = create("AUTOMATIC");
        call("confirm", id, "{\"payment_method\": \"tok_timeout\"}").andExpect(status().isGatewayTimeout());
        fetch(id).andExpect(jsonPath("$.status").value("PROCESSING"));
        call("cancel", id, null).andExpect(status().isConflict());

        recovery.recover(UUID.fromString(id), Instant.now().plus(Duration.ofMinutes(2)));

        fetch(id).andExpect(jsonPath("$.status").value("SUCCEEDED"));
        return id;
    }

    private String create(String captureMethod) throws Exception {
        String body = mockMvc.perform(post("/v1/payment-intents").header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\": 2550, \"capture_method\": \"" + captureMethod + "\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("REQUIRES_CONFIRMATION"))
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.id");
    }

    private ResultActions call(String action, String id, String body) throws Exception {
        var request = post("/v1/payment-intents/{id}/" + action, id)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token);
        if (body != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(body);
        }
        return mockMvc.perform(request);
    }

    private ResultActions fetch(String id) throws Exception {
        return mockMvc.perform(get("/v1/payment-intents/{id}", id).header(HttpHeaders.AUTHORIZATION, "Bearer " + token));
    }

    private void expireNow(String id) {
        // Each request shares this test's transaction, so write out what is pending before going around Hibernate.
        entityManager.flush();
        jdbc.update("UPDATE payment_intents SET expires_at = '2020-01-01T00:00:00Z' WHERE id = ?", UUID.fromString(id));
        // Then drop the copy Hibernate still holds, which has the old deadline.
        entityManager.clear();
        expiry.expireDue(Instant.now());
    }
}
