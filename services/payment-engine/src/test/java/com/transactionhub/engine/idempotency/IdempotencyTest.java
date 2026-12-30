package com.transactionhub.engine.idempotency;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.transactionhub.engine.common.money.CurrencyCode;
import com.transactionhub.engine.gateway.GatewayAuthorization;
import com.transactionhub.engine.gateway.GatewayClient;
import com.transactionhub.engine.gateway.GatewayException;
import com.transactionhub.engine.merchants.Merchant;
import com.transactionhub.engine.merchants.MerchantRepository;
import com.transactionhub.engine.merchants.UserRole;
import com.transactionhub.engine.support.IntegrationTest;
import com.transactionhub.engine.support.TestUsers;
import jakarta.persistence.EntityManager;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

@IntegrationTest
@Transactional
class IdempotencyTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private MerchantRepository merchants;

    @Autowired
    private IdempotencyKeys keys;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private EntityManager entityManager;

    @MockitoBean
    private GatewayClient gateway;

    private UUID merchantId;

    @BeforeEach
    void createMerchant() {
        merchantId = merchants.saveAndFlush(new Merchant("Test Shop", CurrencyCode.CAD)).getId();
    }

    @Test
    void aRetryGetsTheFirstResponseBack() throws Exception {
        String first = create("order-1", "{\"amount\": 2550}").andExpect(status().isCreated())
                .andExpect(header().doesNotExist(IdempotencyFilter.REPLAYED_HEADER))
                .andReturn().getResponse().getContentAsString();

        String second = create("order-1", "{\"amount\": 2550}").andExpect(status().isCreated())
                .andExpect(header().string(IdempotencyFilter.REPLAYED_HEADER, "true"))
                .andReturn().getResponse().getContentAsString();

        assertThat(second).isEqualTo(first);
        assertThat(payments()).isEqualTo(1);
    }

    @Test
    void theSameKeyForADifferentAmountIsRefused() throws Exception {
        create("order-1", "{\"amount\": 2550}");

        create("order-1", "{\"amount\": 9900}")
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.error.type").value("idempotency_error"))
                .andExpect(jsonPath("$.error.code").value("idempotency_key_reused"));
        assertThat(payments()).isEqualTo(1);
    }

    @Test
    void theSameKeyOnAnotherEndpointIsRefused() throws Exception {
        String id = JsonPath.read(create("order-1", "{\"amount\": 2550}").andReturn().getResponse()
                .getContentAsString(), "$.id");

        mockMvc.perform(post("/v1/payment-intents/{id}/cancel", id)
                        .with(TestUsers.signedIn(merchantId, UserRole.OWNER))
                        .header(IdempotencyFilter.HEADER, "order-1"))
                .andExpect(status().isUnprocessableContent());
    }

    @Test
    void spacingAndFieldOrderDoNotMatter() throws Exception {
        create("order-1", "{\"amount\": 2550, \"description\": \"Coffee\"}");

        create("order-1", "{\"description\":\"Coffee\",\n  \"amount\":2550}")
                .andExpect(status().isCreated())
                .andExpect(header().string(IdempotencyFilter.REPLAYED_HEADER, "true"));
    }

    @Test
    void differentKeysAreDifferentPayments() throws Exception {
        create("order-1", "{\"amount\": 2550}");
        create("order-2", "{\"amount\": 2550}");

        assertThat(payments()).isEqualTo(2);
    }

    @Test
    void noKeyMeansNoProtection() throws Exception {
        create(null, "{\"amount\": 2550}");
        create(null, "{\"amount\": 2550}");

        assertThat(payments()).isEqualTo(2);
    }

    @Test
    void keysBelongToOneMerchant() throws Exception {
        UUID other = merchants.saveAndFlush(new Merchant("Other Shop", CurrencyCode.CAD)).getId();
        create("order-1", "{\"amount\": 2550}");

        mockMvc.perform(post("/v1/payment-intents").with(TestUsers.signedIn(other, UserRole.OWNER))
                        .header(IdempotencyFilter.HEADER, "order-1")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"amount\": 2550}"))
                .andExpect(header().doesNotExist(IdempotencyFilter.REPLAYED_HEADER));
        assertThat(payments()).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM payment_intents WHERE merchant_id = ?", Integer.class,
                other)).isEqualTo(1);
    }

    @Test
    void aRejectedRequestIsReplayedToo() throws Exception {
        create("order-1", "{\"amount\": 0}").andExpect(status().isBadRequest());

        create("order-1", "{\"amount\": 0}")
                .andExpect(status().isBadRequest())
                .andExpect(header().string(IdempotencyFilter.REPLAYED_HEADER, "true"));
        assertThat(payments()).isZero();
    }

    @Test
    void aKeyStillRunningIsAConflict() throws Exception {
        String fingerprint = RequestFingerprint.of("POST", "/v1/payment-intents", "{\"amount\": 2550}".getBytes());
        assertThat(keys.claim(merchantId, "order-1", "POST", "/v1/payment-intents", fingerprint))
                .isInstanceOf(IdempotencyKeys.Claimed.class);

        create("order-1", "{\"amount\": 2550}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.type").value("idempotency_error"))
                .andExpect(jsonPath("$.error.code").value("idempotency_key_in_use"));
    }

    @Test
    void anExpiredKeyCanBeUsedAgain() throws Exception {
        create("order-1", "{\"amount\": 2550}");
        jdbc.update("UPDATE idempotency_keys SET expires_at = now() - INTERVAL '1 minute'");

        create("order-1", "{\"amount\": 2550}").andExpect(header().doesNotExist(IdempotencyFilter.REPLAYED_HEADER));
        assertThat(payments()).isEqualTo(2);
    }

    @Test
    void expiredKeysAreCleanedUp() throws Exception {
        create("order-1", "{\"amount\": 2550}");
        create("order-2", "{\"amount\": 2550}");
        jdbc.update("UPDATE idempotency_keys SET expires_at = now() - INTERVAL '1 minute' WHERE idempotency_key = 'order-1'");

        assertThat(keys.deleteExpired()).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM idempotency_keys WHERE merchant_id = ?", Integer.class,
                merchantId)).isEqualTo(1);
    }

    @ParameterizedTest
    @ValueSource(strings = {"has space", "tab\there", "ünïcode"})
    void aBadKeyIsRefused(String key) throws Exception {
        create(key, "{\"amount\": 2550}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("idempotency_key_invalid"));
        assertThat(payments()).isZero();
    }

    @Test
    void aKeyLongerThan255IsRefused() throws Exception {
        create("k".repeat(256), "{\"amount\": 2550}").andExpect(status().isBadRequest());
    }

    @Test
    void aConfirmRetryDoesNotChargeTwice() throws Exception {
        when(gateway.authorize(anyString(), anyLong(), anyString(), anyString())).thenAnswer(call ->
                new GatewayAuthorization("auth_1", call.getArgument(0), call.getArgument(1), call.getArgument(2),
                        GatewayAuthorization.Status.APPROVED, null, Instant.now()));
        String id = newPaymentId();

        confirm(id, "confirm-1").andExpect(jsonPath("$.status").value("SUCCEEDED"));
        confirm(id, "confirm-1")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SUCCEEDED"))
                .andExpect(header().string(IdempotencyFilter.REPLAYED_HEADER, "true"));

        verify(gateway, times(1)).authorize(anyString(), anyLong(), anyString(), anyString());
    }

    @Test
    void aServerErrorIsNotSaved() throws Exception {
        when(gateway.authorize(anyString(), anyLong(), anyString(), anyString())).thenThrow(
                new GatewayException(GatewayException.Kind.UNAVAILABLE, null, "Gateway could not be reached", null));
        String id = newPaymentId();

        confirm(id, "confirm-1").andExpect(status().isServiceUnavailable());

        assertThat(jdbc.queryForObject("SELECT count(*) FROM idempotency_keys WHERE idempotency_key = 'confirm-1'",
                Integer.class)).isZero();
    }

    @Test
    void signInIsNotAffected() throws Exception {
        mockMvc.perform(post("/v1/auth/login").header(IdempotencyFilter.HEADER, "login-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\": \"nobody@example.com\", \"password\": \"wrong-password\"}"))
                .andExpect(status().isUnauthorized());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM idempotency_keys WHERE idempotency_key = 'login-1'",
                Integer.class)).isZero();
    }

    private String newPaymentId() throws Exception {
        return JsonPath.read(create(null, "{\"amount\": 2550}").andReturn().getResponse().getContentAsString(), "$.id");
    }

    private ResultActions create(String key, String body) throws Exception {
        var request = post("/v1/payment-intents").with(TestUsers.signedIn(merchantId, UserRole.OWNER))
                .contentType(MediaType.APPLICATION_JSON).content(body);
        if (key != null) {
            request.header(IdempotencyFilter.HEADER, key);
        }
        return mockMvc.perform(request);
    }

    private ResultActions confirm(String id, String key) throws Exception {
        return mockMvc.perform(post("/v1/payment-intents/{id}/confirm", id)
                .with(TestUsers.signedIn(merchantId, UserRole.OWNER))
                .header(IdempotencyFilter.HEADER, key)
                .contentType(MediaType.APPLICATION_JSON).content("{\"payment_method\": \"tok_visa\"}"));
    }

    private int payments() {
        entityManager.flush();
        return jdbc.queryForObject("SELECT count(*) FROM payment_intents WHERE merchant_id = ?", Integer.class, merchantId);
    }
}
