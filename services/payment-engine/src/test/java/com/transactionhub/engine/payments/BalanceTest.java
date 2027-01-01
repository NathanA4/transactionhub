package com.transactionhub.engine.payments;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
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
import com.transactionhub.engine.ledger.LedgerAccounts;
import com.transactionhub.engine.merchants.Merchant;
import com.transactionhub.engine.merchants.MerchantRepository;
import com.transactionhub.engine.merchants.UserRole;
import com.transactionhub.engine.support.IntegrationTest;
import com.transactionhub.engine.support.TestUsers;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

// not @Transactional so the journal's balance check at commit really runs
@IntegrationTest
class BalanceTest {

    @Autowired
    private PaymentIntentService payments;

    @Autowired
    private Balances balances;

    @Autowired
    private Journal journal;

    @Autowired
    private CaptureBookings bookings;

    @Autowired
    private PaymentIntentRepository paymentIntents;

    @Autowired
    private MerchantRepository merchants;

    @Autowired
    private LedgerAccounts ledgerAccounts;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private GatewayClient gateway;

    private UUID merchantId;

    @BeforeEach
    void setUp() {
        merchantId = newMerchant();
        // what sign-up does
        ledgerAccounts.openMerchantAccounts(merchantId, CurrencyCode.CAD);
        gatewayAnswers(GatewayAuthorization.Status.APPROVED, null);
    }

    @Test
    void automaticCaptureLandsInPendingMinusTheFee() {
        UUID id = pay(2500, CaptureMethod.AUTOMATIC);

        // 2.9% of 2500 is 72.5, so 73, plus 30
        assertThat(paymentIntents.findById(id).orElseThrow().getFee()).isEqualTo(103);
        assertThat(balances.forMerchant(merchantId)).containsExactly(new Balance(CurrencyCode.CAD, 2397, 0));
    }

    @Test
    void severalCapturesAddUp() {
        pay(2500, CaptureMethod.AUTOMATIC);
        pay(1000, CaptureMethod.AUTOMATIC);
        UUID held = pay(4000, CaptureMethod.MANUAL);
        payments.capture(merchantId, held, null);

        assertThat(balances.forMerchant(merchantId)).containsExactly(new Balance(CurrencyCode.CAD, 7192, 0));
    }

    @Test
    void partialCaptureBooksOnlyWhatWasTaken() {
        UUID held = pay(4000, CaptureMethod.MANUAL);
        assertThat(balances.forMerchant(merchantId)).containsExactly(new Balance(CurrencyCode.CAD, 0, 0));

        payments.capture(merchantId, held, 1500L);

        assertThat(balances.forMerchant(merchantId)).containsExactly(new Balance(CurrencyCode.CAD, 1426, 0));
    }

    @Test
    void declinedAndCanceledPaymentsBookNothing() {
        gatewayAnswers(GatewayAuthorization.Status.DECLINED, "card_declined");
        pay(2500, CaptureMethod.AUTOMATIC);
        UUID canceled = payments.create(merchantId, new Money(900, CurrencyCode.CAD), null).getId();
        payments.cancel(merchantId, canceled, CancellationReason.REQUESTED_BY_CUSTOMER);

        assertThat(balances.forMerchant(merchantId)).containsExactly(new Balance(CurrencyCode.CAD, 0, 0));
        assertThat(entriesFor(canceled)).isZero();
    }

    @Test
    void aCaptureIsBookedOnceEvenIfAskedAgain() {
        UUID held = pay(4000, CaptureMethod.MANUAL);
        payments.capture(merchantId, held, null);

        assertThatThrownBy(() -> payments.capture(merchantId, held, null)).isInstanceOf(ApiException.class);
        bookings.bookIfCaptured(paymentIntents.findById(held).orElseThrow());

        // one for the capture, one for the fee
        assertThat(entriesFor(held)).isEqualTo(2);
        assertThat(balances.forMerchant(merchantId)).containsExactly(new Balance(CurrencyCode.CAD, 3854, 0));
    }

    @Test
    void eachCurrencyHasItsOwnBalance() {
        UUID yen = payments.create(merchantId, new Money(500, CurrencyCode.JPY), null).getId();
        payments.confirm(merchantId, yen, "tok_visa");
        pay(2500, CaptureMethod.AUTOMATIC);

        assertThat(balances.forMerchant(merchantId)).containsExactly(
                new Balance(CurrencyCode.CAD, 2397, 0), new Balance(CurrencyCode.JPY, 445, 0));
    }

    @Test
    void theFeeMovesFromTheMerchantToThePlatform() {
        UUID id = pay(2500, CaptureMethod.AUTOMATIC);

        assertThat(journal.find(EntryKind.PLATFORM_FEE, id).lines())
                .extracting(l -> l.accountType() + " " + l.side() + " " + l.amount())
                .containsExactly("MERCHANT_PENDING DEBIT 103", "PLATFORM_FEES CREDIT 103");
    }

    @Test
    void aTinyPaymentNeverLeavesTheMerchantOwing() {
        pay(10, CaptureMethod.AUTOMATIC);

        assertThat(balances.forMerchant(merchantId)).containsExactly(new Balance(CurrencyCode.CAD, 0, 0));
    }

    @Test
    void paymentShowsItsFeeOnceCaptured() throws Exception {
        UUID held = pay(4000, CaptureMethod.MANUAL);
        var user = TestUsers.signedIn(merchantId, UserRole.VIEWER);
        mockMvc.perform(get("/v1/payment-intents/" + held).with(user)).andExpect(jsonPath("$.fee").value(nullValue()));

        payments.capture(merchantId, held, 1500L);

        // based on the 1500 taken, not the 4000 held
        mockMvc.perform(get("/v1/payment-intents/" + held).with(user)).andExpect(jsonPath("$.fee").value(74));
    }

    @Test
    void databaseRejectsAFeeBiggerThanTheCapture() {
        UUID id = pay(2500, CaptureMethod.AUTOMATIC);

        assertThatThrownBy(() -> jdbc.update("UPDATE payment_intents SET fee = 2501 WHERE id = ?", id))
                .hasMessageContaining("payment_intents_fee_within_captured");
    }

    @Test
    void apiShowsOnlyYourOwnBalances() throws Exception {
        pay(2500, CaptureMethod.AUTOMATIC);
        UUID someoneElse = newMerchant();

        mockMvc.perform(get("/v1/ledger/balances").with(TestUsers.signedIn(merchantId, UserRole.VIEWER)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].currency").value("CAD"))
                .andExpect(jsonPath("$.data[0].pending").value(2397))
                .andExpect(jsonPath("$.data[0].available").value(0));

        mockMvc.perform(get("/v1/ledger/balances").with(TestUsers.signedIn(someoneElse, UserRole.VIEWER)))
                .andExpect(jsonPath("$.data.length()").value(0));
    }

    private UUID pay(long amount, CaptureMethod captureMethod) {
        UUID id = payments.create(merchantId, new Money(amount, CurrencyCode.CAD), null, captureMethod).getId();
        payments.confirm(merchantId, id, "tok_visa");
        return id;
    }

    private void gatewayAnswers(GatewayAuthorization.Status status, String declineCode) {
        when(gateway.authorize(anyString(), anyLong(), anyString(), anyString())).thenAnswer(call ->
                new GatewayAuthorization("auth_" + call.getArgument(0), call.getArgument(0), call.getArgument(1),
                        call.getArgument(2), status, declineCode, Instant.now()));
    }

    private long entriesFor(UUID paymentId) {
        return jdbc.queryForObject("SELECT count(*) FROM journal_entries WHERE reference_id = ?", Long.class, paymentId);
    }

    private UUID newMerchant() {
        return merchants.saveAndFlush(new Merchant("Balance Shop " + UUID.randomUUID(), CurrencyCode.CAD)).getId();
    }
}
