package com.transactionhub.engine.ledger;

import com.transactionhub.engine.common.money.CurrencyCode;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

interface LedgerAccountRepository extends JpaRepository<LedgerAccount, UUID> {

    @Query("""
            select a from LedgerAccount a
            where ((:merchantId is null and a.merchantId is null) or a.merchantId = :merchantId)
              and a.type = :type and a.currency = :currency""")
    Optional<LedgerAccount> find(UUID merchantId, AccountType type, CurrencyCode currency);

    List<LedgerAccount> findByMerchantIdOrderByCurrencyAscTypeAsc(UUID merchantId);
}
