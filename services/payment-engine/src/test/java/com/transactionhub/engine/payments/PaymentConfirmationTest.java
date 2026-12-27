package com.transactionhub.engine.payments;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.transactionhub.engine.common.money.CurrencyCode;
import com.transactionhub.engine.common.money.Money;
import com.transactionhub.engine.gateway.GatewayAuthorization;
import com.transactionhub.engine.gateway.GatewayClient;
import com.transactionhub.engine.gateway.GatewayException;
import com.transactionhub.engine.merchants.AuthenticatedUser;
import com.transactionhub.engine.merchants.Merchant;
import com.transactionhub.engine.merchants.MerchantRepository;
import com.transactionhub.engine.merchants.UserRole;
import com.transactionhub.engine.support.IntegrationTest;
import jakarta.persistence.EntityManager;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.annotation.Transactional;

/** The gateway is replaced by a mock here. GatewayClientTest covers the real HTTP calls. */
@IntegrationTest
@Transactional
class PaymentConfirmationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private MerchantRepository merchants;

    @Autowired
    private PaymentIntentService payments;

    @Autowired
    private EntityManager entityManager;

    @Autowired
    private JdbcTemplate jdbc;

    @MockitoBean
    private GatewayClient gateway;

    private UUID merchantId;

    @BeforeEach
    void createMerchant() {
        merchantId = merchants.saveAndFlush(new Merchant("Test Shop", CurrencyCode.CAD)).getId();
    }

    @Test
    void anApprovedPaymentSucceedsStraightAway() throws Exception {
        UUID id = newPayment(CaptureMethod.AUTOMATIC);
        gatewayAnswers(GatewayAuthorization.Status.APPROVED, null);

        confirm(id, "tok_visa", UserRole.OWNER)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SUCCEEDED"))
                .andExpect(jsonPath("$.payment_method").value("tok_visa"))
                .andExpect(jsonPath("$.gateway_authorization_id").value("auth_1"))
                .andExpect(jsonPath("$.amount_capturable").value(0))
                .andExpect(jsonPath("$.expires_at").doesNotExist());
    }

    @Test
    void theGatewayGetsThePaymentAsItsReference() throws Exception {
        UUID id = newPayment(CaptureMethod.AUTOMATIC);
        gatewayAnswers(GatewayAuthorization.Status.APPROVED, null);

        confirm(id, "tok_visa", UserRole.OWNER);

        verify(gateway).authorize(id.toString(), 1500, "CAD", "tok_visa");
    }

    @Test
    void aManualPaymentWaitsToBeCaptured() throws Exception {
        UUID id = newPayment(CaptureMethod.MANUAL);
        gatewayAnswers(GatewayAuthorization.Status.APPROVED, null);

        confirm(id, "tok_visa", UserRole.OWNER)
                .andExpect(jsonPath("$.status").value("REQUIRES_CAPTURE"))
                .andExpect(jsonPath("$.capture_method").value("MANUAL"))
                .andExpect(jsonPath("$.amount_capturable").value(1500))
                .andExpect(jsonPath("$.expires_at").exists());
    }

    @Test
    void theHistoryShowsEachStep() throws Exception {
        UUID id = newPayment(CaptureMethod.AUTOMATIC);
        gatewayAnswers(GatewayAuthorization.Status.APPROVED, null);
        confirm(id, "tok_visa", UserRole.OWNER);

        mockMvc.perform(get("/v1/payment-intents/{id}/history", id).with(user(UserRole.VIEWER)))
                .andExpect(jsonPath("$.data.length()").value(3))
                .andExpect(jsonPath("$.data[1].to_status").value("PROCESSING"))
                .andExpect(jsonPath("$.data[2].to_status").value("SUCCEEDED"));
    }

    @Test
    void aDeclineKeepsTheReason() throws Exception {
        UUID id = newPayment(CaptureMethod.AUTOMATIC);
        gatewayAnswers(GatewayAuthorization.Status.DECLINED, "insufficient_funds");

        confirm(id, "tok_insufficient_funds", UserRole.OWNER)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DECLINED"))
                .andExpect(jsonPath("$.decline.code").value("insufficient_funds"));
    }

    @Test
    void aTokenTheGatewayDoesNotKnowIsDeclined() throws Exception {
        UUID id = newPayment(CaptureMethod.AUTOMATIC);
        when(gateway.authorize(anyString(), anyLong(), anyString(), anyString())).thenThrow(new GatewayException(
                GatewayException.Kind.REJECTED, "unknown_test_card", "Unknown test card token", null));

        confirm(id, "tok_nope", UserRole.OWNER)
                .andExpect(jsonPath("$.status").value("DECLINED"))
                .andExpect(jsonPath("$.decline.code").value("invalid_payment_method"))
                .andExpect(jsonPath("$.decline.customer_can_retry").value(false));
    }

    @ParameterizedTest
    @CsvSource(nullValues = "none", value = {
        "card_declined, card_declined, true",
        "insufficient_funds, insufficient_funds, true",
        "expired_card, expired_card, true",
        "none, generic_decline, true",
        "something_new, generic_decline, true"
    })
    void everyGatewayDeclineGetsAClearReason(String gatewayCode, String code, boolean canRetry) throws Exception {
        UUID id = newPayment(CaptureMethod.AUTOMATIC);
        gatewayAnswers(GatewayAuthorization.Status.DECLINED, gatewayCode);

        confirm(id, "tok_declined", UserRole.OWNER)
                .andExpect(jsonPath("$.status").value("DECLINED"))
                .andExpect(jsonPath("$.decline.code").value(code))
                .andExpect(jsonPath("$.decline.message").isNotEmpty())
                .andExpect(jsonPath("$.decline.customer_can_retry").value(canRetry))
                .andExpect(jsonPath("$.amount_captured").doesNotExist());
    }

    @Test
    void anApprovedPaymentHasNoDecline() throws Exception {
        UUID id = newPayment(CaptureMethod.AUTOMATIC);
        gatewayAnswers(GatewayAuthorization.Status.APPROVED, null);

        confirm(id, "tok_visa", UserRole.OWNER).andExpect(jsonPath("$.decline").doesNotExist());
    }

    @Test
    void theDatabaseRequiresAReasonForADecline() throws Exception {
        UUID id = declinedPayment();

        assertThatThrownBy(() -> jdbc.update("UPDATE payment_intents SET decline_code = NULL WHERE id = ?", id))
                .hasMessageContaining("payment_intents_decline_needs_code");
    }

    @Test
    void theDatabaseOnlyTakesOurOwnDeclineCodes() throws Exception {
        UUID id = declinedPayment();

        assertThatThrownBy(() -> jdbc.update("UPDATE payment_intents SET decline_code = 'card_declined' WHERE id = ?", id))
                .hasMessageContaining("payment_intents_decline_code_valid");
    }

    private UUID declinedPayment() throws Exception {
        UUID id = newPayment(CaptureMethod.AUTOMATIC);
        gatewayAnswers(GatewayAuthorization.Status.DECLINED, "card_declined");
        confirm(id, "tok_declined", UserRole.OWNER);
        return id;
    }

    @ParameterizedTest
    @ValueSource(strings = {"4242424242424242", "4242 4242 4242 4242", "visa", "TOK_VISA", ""})
    void anythingButATestTokenIsRefusedBeforeTheGateway(String paymentMethod) throws Exception {
        UUID id = newPayment(CaptureMethod.AUTOMATIC);

        confirm(id, paymentMethod, UserRole.OWNER)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.param").value("payment_method"));
        verify(gateway, never()).authorize(anyString(), anyLong(), anyString(), anyString());
    }

    @Test
    void aMissingPaymentMethodIsRefused() throws Exception {
        UUID id = newPayment(CaptureMethod.AUTOMATIC);

        mockMvc.perform(post("/v1/payment-intents/{id}/confirm", id).with(user(UserRole.OWNER))
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.param").value("payment_method"));
    }

    @Test
    void confirmingTwiceDoesNotAuthorizeTwice() throws Exception {
        UUID id = newPayment(CaptureMethod.AUTOMATIC);
        gatewayAnswers(GatewayAuthorization.Status.APPROVED, null);
        confirm(id, "tok_visa", UserRole.OWNER).andExpect(status().isOk());

        confirm(id, "tok_visa", UserRole.OWNER)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("payment_intent_unexpected_state"));
        verify(gateway, times(1)).authorize(anyString(), anyLong(), anyString(), anyString());
    }

    @Test
    void aTimeoutLeavesThePaymentProcessing() throws Exception {
        UUID id = newPayment(CaptureMethod.AUTOMATIC);
        when(gateway.authorize(anyString(), anyLong(), anyString(), anyString())).thenThrow(
                new GatewayException(GatewayException.Kind.TIMEOUT, null, "Gateway did not answer in time", null));

        confirm(id, "tok_timeout", UserRole.OWNER)
                .andExpect(status().isGatewayTimeout())
                .andExpect(jsonPath("$.error.code").value("gateway_timeout"));
        mockMvc.perform(get("/v1/payment-intents/{id}", id).with(user(UserRole.VIEWER)))
                .andExpect(jsonPath("$.status").value("PROCESSING"));
    }

    @Test
    void aGatewayThatIsDownIsReported() throws Exception {
        UUID id = newPayment(CaptureMethod.AUTOMATIC);
        when(gateway.authorize(anyString(), anyLong(), anyString(), anyString())).thenThrow(
                new GatewayException(GatewayException.Kind.UNAVAILABLE, null, "Gateway could not be reached", null));

        confirm(id, "tok_visa", UserRole.OWNER)
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.error.code").value("gateway_unavailable"));
    }

    @Test
    void aCanceledPaymentCannotBeConfirmed() throws Exception {
        UUID id = newPayment(CaptureMethod.AUTOMATIC);
        payments.cancel(merchantId, id, null);
        entityManager.clear();

        confirm(id, "tok_visa", UserRole.OWNER).andExpect(status().isConflict());
        verify(gateway, never()).authorize(anyString(), anyLong(), anyString(), anyString());
    }

    @Test
    void anotherMerchantsPaymentIsNotFound() throws Exception {
        UUID id = newPayment(CaptureMethod.AUTOMATIC);
        UUID other = merchants.saveAndFlush(new Merchant("Other Shop", CurrencyCode.CAD)).getId();

        mockMvc.perform(post("/v1/payment-intents/{id}/confirm", id).with(user(other, UserRole.OWNER))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"payment_method\": \"tok_visa\"}"))
                .andExpect(status().isNotFound());
    }

    @Test
    void viewersCannotConfirm() throws Exception {
        confirm(newPayment(CaptureMethod.AUTOMATIC), "tok_visa", UserRole.VIEWER).andExpect(status().isForbidden());
    }

    @Test
    void theCaptureMethodIsChosenAtCreation() throws Exception {
        mockMvc.perform(post("/v1/payment-intents").with(user(UserRole.OWNER))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"amount\": 500}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.capture_method").value("AUTOMATIC"));
        mockMvc.perform(post("/v1/payment-intents").with(user(UserRole.OWNER))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"amount\": 500, \"capture_method\": \"MANUAL\"}"))
                .andExpect(jsonPath("$.capture_method").value("MANUAL"));
        mockMvc.perform(post("/v1/payment-intents").with(user(UserRole.OWNER))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"amount\": 500, \"capture_method\": \"LATER\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.param").value("capture_method"));
    }

    private UUID newPayment(CaptureMethod captureMethod) {
        UUID id = payments.create(merchantId, new Money(1500, CurrencyCode.CAD), null, captureMethod).getId();
        entityManager.flush();
        entityManager.clear();
        return id;
    }

    private void gatewayAnswers(GatewayAuthorization.Status status, String declineCode) {
        when(gateway.authorize(anyString(), anyLong(), anyString(), anyString())).thenAnswer(call ->
                new GatewayAuthorization("auth_1", call.getArgument(0), call.getArgument(1), call.getArgument(2),
                        status, declineCode, Instant.now()));
    }

    private ResultActions confirm(UUID id, String paymentMethod, UserRole role) throws Exception {
        ResultActions result = mockMvc.perform(post("/v1/payment-intents/{id}/confirm", id).with(user(role))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"payment_method\": \"" + paymentMethod + "\"}"));
        entityManager.clear();
        return result;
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
