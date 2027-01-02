package com.transactionhub.engine.payments;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

import com.transactionhub.engine.common.money.CurrencyCode;
import com.transactionhub.engine.common.money.Money;
import com.transactionhub.engine.gateway.GatewayAuthorization;
import com.transactionhub.engine.gateway.GatewayClient;
import com.transactionhub.engine.ledger.Balances;
import com.transactionhub.engine.ledger.Balances.Balance;
import com.transactionhub.engine.merchants.Merchant;
import com.transactionhub.engine.merchants.MerchantRepository;
import com.transactionhub.engine.support.IntegrationTest;
import java.time.Instant;
import java.util.Random;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

// random payments and refunds, then check the books still add up
@IntegrationTest
class FinancialInvariantTest {

    @Autowired
    private PaymentIntentService payments;

    @Autowired
    private RefundService refunds;

    @Autowired
    private Balances balances;

    @Autowired
    private MerchantRepository merchants;

    @Autowired
    private JdbcTemplate jdbc;

    @MockitoBean
    private GatewayClient gateway;

    private UUID merchantId;

    @BeforeEach
    void setUp() {
        merchantId = merchants.saveAndFlush(
                new Merchant("Invariant Shop " + UUID.randomUUID(), CurrencyCode.CAD)).getId();
        when(gateway.authorize(anyString(), anyLong(), anyString(), anyString())).thenAnswer(call -> {
            boolean declined = "tok_declined".equals(call.getArgument(3));
            return new GatewayAuthorization("auth_" + call.getArgument(0), call.getArgument(0), call.getArgument(1),
                    call.getArgument(2),
                    declined ? GatewayAuthorization.Status.DECLINED : GatewayAuthorization.Status.APPROVED,
                    declined ? "card_declined" : null, Instant.now());
        });
    }

    // fixed seeds so a failure can be run again
    @ParameterizedTest
    @ValueSource(longs = {1, 2, 3, 4, 5})
    void balanceIsAlwaysCapturesMinusFeesMinusRefunds(long seed) {
        var random = new Random(seed);
        long expected = 0;

        for (int i = 0; i < 25; i++) {
            long amount = 1 + random.nextInt(20_000);
            boolean manual = random.nextBoolean();
            boolean declined = random.nextInt(5) == 0;
            UUID id = payments.create(merchantId, new Money(amount, CurrencyCode.CAD), null,
                    manual ? CaptureMethod.MANUAL : CaptureMethod.AUTOMATIC).getId();
            payments.confirm(merchantId, id, declined ? "tok_declined" : "tok_visa");
            if (declined) {
                continue;
            }

            long captured = manual ? 1 + random.nextLong(amount) : amount;
            if (manual) {
                payments.capture(merchantId, id, captured);
            }
            long refunded = random.nextLong(captured + 1);
            if (refunded > 0) {
                refunds.refund(merchantId, id, refunded, null);
            }
            expected += captured - payments.get(merchantId, id).getFee() - refunded;
        }

        assertThat(balances.forMerchant(merchantId)).containsExactly(new Balance(CurrencyCode.CAD, expected, 0));
        assertThat(unbalancedEntries()).isZero();
    }

    private long unbalancedEntries() {
        return jdbc.queryForObject("""
                SELECT count(*) FROM (
                    SELECT entry_id FROM journal_lines GROUP BY entry_id
                    HAVING sum(CASE side WHEN 'DEBIT' THEN amount ELSE -amount END) <> 0) unbalanced""", Long.class);
    }
}
