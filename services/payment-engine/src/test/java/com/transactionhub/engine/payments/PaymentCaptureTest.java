package com.transactionhub.engine.payments;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.transactionhub.engine.common.money.CurrencyCode;
import com.transactionhub.engine.common.money.Money;
import com.transactionhub.engine.gateway.GatewayAuthorization;
import com.transactionhub.engine.merchants.AuthenticatedUser;
import com.transactionhub.engine.merchants.Merchant;
import com.transactionhub.engine.merchants.MerchantRepository;
import com.transactionhub.engine.merchants.UserRole;
import com.transactionhub.engine.support.IntegrationTest;
import jakarta.persistence.EntityManager;
import java.time.Instant;
import java.util.UUID;
import java.util.function.Consumer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.annotation.Transactional;

@IntegrationTest
@Transactional
class PaymentCaptureTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private MerchantRepository merchants;

    @Autowired
    private PaymentIntentService payments;

    @Autowired
    private PaymentIntentRepository paymentIntents;

    @Autowired
    private PaymentExpiryService expiry;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private EntityManager entityManager;

    private UUID merchantId;

    @BeforeEach
    void createMerchant() {
        merchantId = merchants.saveAndFlush(new Merchant("Test Shop", CurrencyCode.CAD)).getId();
    }

    @Test
    void capturesTheWholeAmount() throws Exception {
        UUID id = approvedPayment(CaptureMethod.MANUAL);

        capture(id, null, UserRole.OWNER)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SUCCEEDED"))
                .andExpect(jsonPath("$.amount_captured").value(1500))
                .andExpect(jsonPath("$.amount_capturable").value(0))
                .andExpect(jsonPath("$.captured_at").exists())
                .andExpect(jsonPath("$.expires_at").doesNotExist());
    }

    @Test
    void capturesPartOfTheAmount() throws Exception {
        UUID id = approvedPayment(CaptureMethod.MANUAL);

        capture(id, "{\"amount_to_capture\": 600}", UserRole.OWNER)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.amount").value(1500))
                .andExpect(jsonPath("$.amount_captured").value(600));
    }

    @ParameterizedTest
    @ValueSource(longs = {0, -1, 1501})
    void theCaptureMustFitTheAmount(long amountToCapture) throws Exception {
        UUID id = approvedPayment(CaptureMethod.MANUAL);

        capture(id, "{\"amount_to_capture\": " + amountToCapture + "}", UserRole.OWNER)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.param").value("amount_to_capture"));
        fetch(id).andExpect(jsonPath("$.status").value("REQUIRES_CAPTURE"));
    }

    @Test
    void capturingTwiceIsAConflict() throws Exception {
        UUID id = approvedPayment(CaptureMethod.MANUAL);
        capture(id, null, UserRole.OWNER).andExpect(status().isOk());

        capture(id, null, UserRole.OWNER)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.message").value("This payment is SUCCEEDED and cannot be captured"));
    }

    @Test
    void anUnconfirmedPaymentCannotBeCaptured() throws Exception {
        UUID id = newPayment(CaptureMethod.MANUAL);

        capture(id, null, UserRole.OWNER)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("payment_intent_unexpected_state"));
    }

    @Test
    void aProcessingPaymentCannotBeCaptured() throws Exception {
        UUID id = newPayment(CaptureMethod.MANUAL);
        change(id, payment -> payment.startConfirmation("tok_timeout"));

        capture(id, null, UserRole.OWNER).andExpect(status().isConflict());
        fetch(id).andExpect(jsonPath("$.status").value("PROCESSING"));
    }

    @Test
    void anExpiredHoldCannotBeCaptured() throws Exception {
        UUID id = approvedPayment(CaptureMethod.MANUAL);
        jdbc.update("UPDATE payment_intents SET expires_at = '2020-01-01T00:00:00Z' WHERE id = ?", id);
        expiry.expireDue(Instant.now());
        entityManager.clear();

        capture(id, null, UserRole.OWNER).andExpect(status().isConflict());
    }

    @Test
    void anAutomaticPaymentIsCapturedWhenApproved() throws Exception {
        UUID id = approvedPayment(CaptureMethod.AUTOMATIC);

        fetch(id).andExpect(jsonPath("$.status").value("SUCCEEDED"))
                .andExpect(jsonPath("$.amount_captured").value(1500))
                .andExpect(jsonPath("$.captured_at").exists());
        capture(id, null, UserRole.OWNER).andExpect(status().isConflict());
    }

    @Test
    void theCaptureShowsInTheHistory() throws Exception {
        UUID id = approvedPayment(CaptureMethod.MANUAL);
        capture(id, null, UserRole.OWNER);

        mockMvc.perform(get("/v1/payment-intents/{id}/history", id).with(user(UserRole.VIEWER)))
                .andExpect(jsonPath("$.data.length()").value(4))
                .andExpect(jsonPath("$.data[3].from_status").value("REQUIRES_CAPTURE"))
                .andExpect(jsonPath("$.data[3].to_status").value("SUCCEEDED"));
    }

    @Test
    void anotherMerchantsPaymentIsNotFound() throws Exception {
        UUID id = approvedPayment(CaptureMethod.MANUAL);
        UUID other = merchants.saveAndFlush(new Merchant("Other Shop", CurrencyCode.CAD)).getId();

        mockMvc.perform(post("/v1/payment-intents/{id}/capture", id).with(user(other, UserRole.OWNER)))
                .andExpect(status().isNotFound());
    }

    @ParameterizedTest
    @EnumSource(UserRole.class)
    void viewersCannotCapture(UserRole role) throws Exception {
        capture(approvedPayment(CaptureMethod.MANUAL), null, role)
                .andExpect(status().is(role == UserRole.VIEWER ? 403 : 200));
    }

    @Test
    void theDatabaseNeverCapturesMoreThanTheAmount() {
        UUID id = approvedPayment(CaptureMethod.AUTOMATIC);

        assertThatThrownBy(() -> jdbc.update("UPDATE payment_intents SET amount_captured = amount + 1 WHERE id = ?", id))
                .hasMessageContaining("payment_intents_amount_captured_range");
    }

    @Test
    void theDatabaseRequiresACaptureOnSuccess() {
        UUID id = approvedPayment(CaptureMethod.AUTOMATIC);

        assertThatThrownBy(() -> jdbc.update(
                "UPDATE payment_intents SET amount_captured = NULL, captured_at = NULL WHERE id = ?", id))
                .hasMessageContaining("payment_intents_capture_matches_status");
    }

    private UUID newPayment(CaptureMethod captureMethod) {
        UUID id = payments.create(merchantId, new Money(1500, CurrencyCode.CAD), null, captureMethod).getId();
        entityManager.flush();
        entityManager.clear();
        return id;
    }

    /** Confirmed and approved by the gateway, without calling it. PaymentConfirmationTest covers that part. */
    private UUID approvedPayment(CaptureMethod captureMethod) {
        UUID id = newPayment(captureMethod);
        change(id, payment -> {
            payment.startConfirmation("tok_visa");
            payment.applyAuthorization(new GatewayAuthorization("auth_1", id.toString(), 1500, "CAD",
                    GatewayAuthorization.Status.APPROVED, null, Instant.now()));
        });
        return id;
    }

    private void change(UUID id, Consumer<PaymentIntent> change) {
        PaymentIntent payment = paymentIntents.findById(id).orElseThrow();
        change.accept(payment);
        entityManager.flush();
        entityManager.clear();
    }

    private ResultActions capture(UUID id, String body, UserRole role) throws Exception {
        var request = post("/v1/payment-intents/{id}/capture", id).with(user(role));
        if (body != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(body);
        }
        ResultActions result = mockMvc.perform(request);
        entityManager.clear();
        return result;
    }

    private ResultActions fetch(UUID id) throws Exception {
        return mockMvc.perform(get("/v1/payment-intents/{id}", id).with(user(UserRole.VIEWER)));
    }

    private RequestPostProcessor user(UserRole role) {
        return user(merchantId, role);
    }

    private static RequestPostProcessor user(UUID merchantId, UserRole role) {
        AuthenticatedUser user = new AuthenticatedUser(UUID.randomUUID(), merchantId, "user@example.com", "Test User", role);
        return authentication(UsernamePasswordAuthenticationToken.authenticated(user, null,
                role.permissions().stream().map(p -> new SimpleGrantedAuthority(p.name())).toList()));
    }
}
