package com.transactionhub.engine.payments;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.transactionhub.engine.common.error.ApiException;
import com.transactionhub.engine.common.money.CurrencyCode;
import com.transactionhub.engine.common.money.Money;
import com.transactionhub.engine.gateway.GatewayAuthorization;
import com.transactionhub.engine.gateway.GatewayClient;
import com.transactionhub.engine.ledger.Balances;
import com.transactionhub.engine.ledger.Balances.Balance;
import com.transactionhub.engine.ledger.EntryKind;
import com.transactionhub.engine.ledger.Journal;
import com.transactionhub.engine.merchants.Merchant;
import com.transactionhub.engine.merchants.MerchantRepository;
import com.transactionhub.engine.merchants.UserRole;
import com.transactionhub.engine.support.IntegrationTest;
import com.transactionhub.engine.support.TestUsers;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

// not @Transactional so the journal's balance check at commit really runs
@IntegrationTest
class RefundTest {

    @Autowired
    private PaymentIntentService payments;

    @Autowired
    private RefundService refunds;

    @Autowired
    private Balances balances;

    @Autowired
    private Journal journal;

    @Autowired
    private MerchantRepository merchants;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private GatewayClient gateway;

    private UUID merchantId;

    @BeforeEach
    void setUp() {
        merchantId = merchants.saveAndFlush(
                new Merchant("Refund Shop " + UUID.randomUUID(), CurrencyCode.CAD)).getId();
        when(gateway.authorize(anyString(), anyLong(), anyString(), anyString())).thenAnswer(call ->
                new GatewayAuthorization("auth_" + call.getArgument(0), call.getArgument(0), call.getArgument(1),
                        call.getArgument(2), GatewayAuthorization.Status.APPROVED, null, Instant.now()));
    }

    @Test
    void fullRefundGivesBackEverythingButThePlatformKeepsItsFee() {
        UUID id = pay(2500, CaptureMethod.AUTOMATIC);

        Refund refund = refunds.refund(merchantId, id, null, RefundReason.DUPLICATE);

        assertThat(refund.getAmount()).isEqualTo(2500);
        assertThat(payments.get(merchantId, id).getAmountRefunded()).isEqualTo(2500);
        assertThat(payments.get(merchantId, id).getStatus()).isEqualTo(PaymentIntentStatus.SUCCEEDED);
        assertThat(pending()).isEqualTo(-103);
        assertThat(journal.find(EntryKind.REFUND, refund.getId()).lines())
                .extracting(l -> l.accountType() + " " + l.side() + " " + l.amount())
                .containsExactly("MERCHANT_PENDING DEBIT 2500", "GATEWAY_CLEARING CREDIT 2500");
    }

    @Test
    void partialRefundsAddUpAndTheLastOneTakesWhatIsLeft() {
        UUID id = pay(2500, CaptureMethod.AUTOMATIC);

        refunds.refund(merchantId, id, 1000L, null);
        assertThat(pending()).isEqualTo(1397);
        refunds.refund(merchantId, id, 400L, null);

        assertThat(refunds.refund(merchantId, id, null, null).getAmount()).isEqualTo(1100);
        assertThat(refunds.list(merchantId, id)).extracting(Refund::getAmount).containsExactly(1100L, 400L, 1000L);
    }

    @Test
    void onlyWhatWasCapturedCanBeRefunded() {
        UUID held = pay(4000, CaptureMethod.MANUAL);
        payments.capture(merchantId, held, 1500L);

        assertRefused(held, 1501L, "parameter_invalid");
        assertThat(refunds.refund(merchantId, held, null, null).getAmount()).isEqualTo(1500);
    }

    @ParameterizedTest
    @ValueSource(longs = {0, -5, 1501})
    void refusesAmountsOutsideWhatIsLeft(long amount) {
        UUID id = pay(2500, CaptureMethod.AUTOMATIC);
        refunds.refund(merchantId, id, 1000L, null);

        assertRefused(id, amount, "parameter_invalid");
        assertThat(pending()).isEqualTo(1397);
    }

    @Test
    void nothingLeftToRefundIsAConflict() {
        UUID id = pay(2500, CaptureMethod.AUTOMATIC);
        refunds.refund(merchantId, id, null, null);

        assertRefused(id, null, "payment_already_refunded");
    }

    @Test
    void aPaymentThatWasNeverCapturedCannotBeRefunded() {
        assertRefused(pay(2500, CaptureMethod.MANUAL), null, "payment_intent_unexpected_state");
    }

    @Test
    void refundsAtTheSameTimeNeverGiveBackTooMuch() throws Exception {
        UUID id = pay(2500, CaptureMethod.AUTOMATIC);
        var start = new CountDownLatch(1);
        int refused = 0;
        try (var pool = Executors.newFixedThreadPool(5)) {
            List<Future<Refund>> results = new ArrayList<>();
            for (int i = 0; i < 5; i++) {
                results.add(pool.submit(() -> {
                    start.await();
                    return refunds.refund(merchantId, id, 1000L, null);
                }));
            }
            start.countDown();
            for (Future<Refund> result : results) {
                try {
                    result.get();
                } catch (ExecutionException ex) {
                    assertThat(ex.getCause()).isInstanceOf(ApiException.class);
                    refused++;
                }
            }
        }

        assertThat(refused).isEqualTo(3);
        assertThat(payments.get(merchantId, id).getAmountRefunded()).isEqualTo(2000);
        assertThat(pending()).isEqualTo(397);
    }

    @Test
    void databaseRejectsRefundingMoreThanWasCaptured() {
        UUID id = pay(2500, CaptureMethod.AUTOMATIC);

        assertThatThrownBy(() -> jdbc.update("UPDATE payment_intents SET amount_refunded = 2501 WHERE id = ?", id))
                .hasMessageContaining("payment_intents_refunded_within_captured");
    }

    @Test
    void apiRefundsAndShowsItOnThePayment() throws Exception {
        UUID id = pay(2500, CaptureMethod.AUTOMATIC);
        var owner = TestUsers.signedIn(merchantId, UserRole.OWNER);

        mockMvc.perform(post(url(id)).with(owner).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\": 1000, \"reason\": \"REQUESTED_BY_CUSTOMER\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.payment_intent_id").value(id.toString()))
                .andExpect(jsonPath("$.amount").value(1000))
                .andExpect(jsonPath("$.reason").value("REQUESTED_BY_CUSTOMER"));
        mockMvc.perform(get("/v1/payment-intents/" + id).with(owner))
                .andExpect(jsonPath("$.amount_refunded").value(1000));
        // no body means the rest
        mockMvc.perform(post(url(id)).with(owner)).andExpect(jsonPath("$.amount").value(1500));
        mockMvc.perform(get(url(id)).with(owner)).andExpect(jsonPath("$.data.length()").value(2));
    }

    @Test
    void sameIdempotencyKeyRefundsOnce() throws Exception {
        UUID id = pay(2500, CaptureMethod.AUTOMATIC);
        var request = post(url(id)).with(TestUsers.signedIn(merchantId, UserRole.OWNER))
                .header("Idempotency-Key", "refund-1")
                .contentType(MediaType.APPLICATION_JSON).content("{\"amount\": 1000}");

        mockMvc.perform(request).andExpect(status().isCreated());
        mockMvc.perform(request).andExpect(status().isCreated())
                .andExpect(header().string("Idempotent-Replayed", "true"));

        assertThat(payments.get(merchantId, id).getAmountRefunded()).isEqualTo(1000);
    }

    @ParameterizedTest
    @CsvSource({"OWNER, 201", "ADMIN, 201", "DEVELOPER, 403", "VIEWER, 403"})
    void onlyOwnersAndAdminsCanRefund(UserRole role, int expected) throws Exception {
        UUID id = pay(2500, CaptureMethod.AUTOMATIC);

        mockMvc.perform(post(url(id)).with(TestUsers.signedIn(merchantId, role))).andExpect(status().is(expected));
    }

    @Test
    void anotherMerchantsPaymentIsNotFound() throws Exception {
        UUID id = pay(2500, CaptureMethod.AUTOMATIC);
        var stranger = TestUsers.signedIn(UUID.randomUUID(), UserRole.OWNER);

        mockMvc.perform(post(url(id)).with(stranger)).andExpect(status().isNotFound());
        mockMvc.perform(get(url(id)).with(stranger)).andExpect(status().isNotFound());
    }

    private void assertRefused(UUID id, Long amount, String code) {
        assertThatThrownBy(() -> refunds.refund(merchantId, id, amount, null))
                .isInstanceOfSatisfying(ApiException.class, ex -> assertThat(ex.code()).isEqualTo(code));
    }

    private long pending() {
        return balances.forMerchant(merchantId).stream().mapToLong(Balance::pending).sum();
    }

    private static String url(UUID paymentId) {
        return "/v1/payment-intents/" + paymentId + "/refunds";
    }

    private UUID pay(long amount, CaptureMethod captureMethod) {
        UUID id = payments.create(merchantId, new Money(amount, CurrencyCode.CAD), null, captureMethod).getId();
        payments.confirm(merchantId, id, "tok_visa");
        return id;
    }
}
