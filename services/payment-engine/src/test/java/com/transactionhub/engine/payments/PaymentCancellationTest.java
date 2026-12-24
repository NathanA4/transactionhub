package com.transactionhub.engine.payments;

import static org.hamcrest.Matchers.nullValue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.transactionhub.engine.common.money.CurrencyCode;
import com.transactionhub.engine.common.money.Money;
import com.transactionhub.engine.merchants.AuthenticatedUser;
import com.transactionhub.engine.merchants.Merchant;
import com.transactionhub.engine.merchants.MerchantRepository;
import com.transactionhub.engine.merchants.UserRole;
import com.transactionhub.engine.support.IntegrationTest;
import jakarta.persistence.EntityManager;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.annotation.Transactional;

@IntegrationTest
@Transactional
class PaymentCancellationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private MerchantRepository merchants;

    @Autowired
    private PaymentIntentService service;

    @Autowired
    private PaymentIntentRepository paymentIntents;

    @Autowired
    private EntityManager entityManager;

    private UUID merchantId;

    @BeforeEach
    void createMerchant() {
        merchantId = merchants.saveAndFlush(new Merchant("Test Shop", CurrencyCode.CAD)).getId();
    }

    @Test
    void cancelsAPaymentWithAReason() throws Exception {
        UUID id = newPayment();

        cancel(id, "{\"cancellation_reason\": \"DUPLICATE\"}", UserRole.OWNER)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELED"))
                .andExpect(jsonPath("$.cancellation_reason").value("DUPLICATE"))
                .andExpect(jsonPath("$.canceled_at").exists());
    }

    @Test
    void theReasonIsOptional() throws Exception {
        cancel(newPayment(), null, UserRole.OWNER)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELED"))
                .andExpect(jsonPath("$.cancellation_reason").value(nullValue()));
    }

    @Test
    void theCancellationShowsInTheHistory() throws Exception {
        UUID id = newPayment();
        cancel(id, null, UserRole.OWNER);

        mockMvc.perform(get("/v1/payment-intents/{id}/history", id).with(user(UserRole.VIEWER)))
                .andExpect(jsonPath("$.data.length()").value(2))
                .andExpect(jsonPath("$.data[1].to_status").value("CANCELED"));
    }

    @Test
    void cancelingTwiceIsAConflict() throws Exception {
        UUID id = newPayment();
        cancel(id, null, UserRole.OWNER).andExpect(status().isOk());

        cancel(id, null, UserRole.OWNER)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("payment_intent_unexpected_state"));
    }

    @Test
    void aSucceededPaymentCannotBeCanceled() throws Exception {
        UUID id = newPayment();
        move(id, PaymentIntentStatus.PROCESSING, PaymentIntentStatus.SUCCEEDED);

        cancel(id, null, UserRole.OWNER)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.message").value("This payment is SUCCEEDED and cannot become CANCELED"));
    }

    @Test
    void anApprovedButUncollectedPaymentCanBeCanceled() throws Exception {
        UUID id = newPayment();
        move(id, PaymentIntentStatus.PROCESSING, PaymentIntentStatus.REQUIRES_CAPTURE);

        cancel(id, "{\"cancellation_reason\": \"ABANDONED\"}", UserRole.OWNER).andExpect(status().isOk());
    }

    @Test
    void anUnknownReasonIsRejected() throws Exception {
        cancel(newPayment(), "{\"cancellation_reason\": \"BORED\"}", UserRole.OWNER)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.param").value("cancellation_reason"));
    }

    @Test
    void anotherMerchantsPaymentIsNotFound() throws Exception {
        UUID id = newPayment();
        UUID other = merchants.saveAndFlush(new Merchant("Other Shop", CurrencyCode.CAD)).getId();

        mockMvc.perform(post("/v1/payment-intents/{id}/cancel", id).with(user(other, UserRole.OWNER)))
                .andExpect(status().isNotFound());
    }

    @ParameterizedTest
    @EnumSource(UserRole.class)
    void viewersCannotCancel(UserRole role) throws Exception {
        cancel(newPayment(), null, role).andExpect(status().is(role == UserRole.VIEWER ? 403 : 200));
    }

    private UUID newPayment() {
        UUID id = service.create(merchantId, new Money(1000, CurrencyCode.CAD), null).getId();
        entityManager.flush();
        entityManager.clear();
        return id;
    }

    private void move(UUID id, PaymentIntentStatus... steps) {
        PaymentIntent payment = paymentIntents.findById(id).orElseThrow();
        for (PaymentIntentStatus step : steps) {
            payment.transitionTo(step);
        }
        entityManager.flush();
        entityManager.clear();
    }

    private ResultActions cancel(UUID id, String body, UserRole role) throws Exception {
        var request = post("/v1/payment-intents/{id}/cancel", id).with(user(role));
        if (body != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(body);
        }
        ResultActions result = mockMvc.perform(request);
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
