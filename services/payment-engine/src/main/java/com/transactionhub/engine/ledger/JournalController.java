package com.transactionhub.engine.ledger;

import com.transactionhub.engine.common.error.ApiException;
import com.transactionhub.engine.merchants.AuthenticatedUser;
import java.util.List;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/v1/ledger/entries")
class JournalController {

    private static final int MAX_LIMIT = 100;

    private final Journal journal;

    JournalController(Journal journal) {
        this.journal = journal;
    }

    record EntryList(List<JournalEntry> data) {}

    @GetMapping
    @PreAuthorize("hasAuthority('PAYMENTS_READ')")
    EntryList list(@AuthenticationPrincipal AuthenticatedUser user, @RequestParam(defaultValue = "20") int limit) {
        if (limit < 1 || limit > MAX_LIMIT) {
            throw ApiException.invalid("parameter_invalid", "limit must be between 1 and " + MAX_LIMIT, "limit");
        }
        return new EntryList(journal.forMerchant(user.merchantId(), limit));
    }
}
