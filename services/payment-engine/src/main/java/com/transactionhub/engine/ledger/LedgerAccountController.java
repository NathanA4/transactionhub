package com.transactionhub.engine.ledger;

import com.transactionhub.engine.common.money.CurrencyCode;
import com.transactionhub.engine.merchants.AuthenticatedUser;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/v1/ledger/accounts")
class LedgerAccountController {

    private final LedgerAccounts ledgerAccounts;

    LedgerAccountController(LedgerAccounts ledgerAccounts) {
        this.ledgerAccounts = ledgerAccounts;
    }

    record AccountResponse(UUID id, AccountType type, AccountType.Category category,
            AccountType.Side normalBalance, CurrencyCode currency, Instant createdAt) {

        static AccountResponse from(LedgerAccount account) {
            return new AccountResponse(account.getId(), account.getType(), account.getType().category(),
                    account.getType().normalBalance(), account.getCurrency(), account.getCreatedAt());
        }
    }

    record AccountList(List<AccountResponse> data) {}

    @GetMapping
    @PreAuthorize("hasAuthority('PAYMENTS_READ')")
    AccountList list(@AuthenticationPrincipal AuthenticatedUser user) {
        return new AccountList(ledgerAccounts.forMerchant(user.merchantId()).stream()
                .map(AccountResponse::from).toList());
    }
}
