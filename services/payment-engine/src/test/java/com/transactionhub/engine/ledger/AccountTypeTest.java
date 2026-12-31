package com.transactionhub.engine.ledger;

import static org.assertj.core.api.Assertions.assertThat;

import com.transactionhub.engine.ledger.AccountType.Side;
import org.junit.jupiter.api.Test;

class AccountTypeTest {

    @Test
    void assetsGrowWithDebitsAndEverythingElseWithCredits() {
        assertThat(AccountType.GATEWAY_CLEARING.normalBalance()).isEqualTo(Side.DEBIT);
        assertThat(AccountType.MERCHANT_PENDING.normalBalance()).isEqualTo(Side.CREDIT);
        assertThat(AccountType.MERCHANT_AVAILABLE.normalBalance()).isEqualTo(Side.CREDIT);
        assertThat(AccountType.PLATFORM_FEES.normalBalance()).isEqualTo(Side.CREDIT);
    }

    @Test
    void onlyMerchantBalancesBelongToAMerchant() {
        assertThat(AccountType.MERCHANT_PENDING.merchantScoped()).isTrue();
        assertThat(AccountType.MERCHANT_AVAILABLE.merchantScoped()).isTrue();
        assertThat(AccountType.GATEWAY_CLEARING.merchantScoped()).isFalse();
        assertThat(AccountType.PLATFORM_FEES.merchantScoped()).isFalse();
    }
}
