package com.transactionhub.engine.merchants;

import com.transactionhub.engine.common.error.ApiException;
import com.transactionhub.engine.common.error.ErrorType;
import com.transactionhub.engine.common.money.CurrencyCode;
import com.transactionhub.engine.common.security.PasswordHasher;
import com.transactionhub.engine.ledger.LedgerAccounts;
import java.util.UUID;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class MerchantService {

    private static final String EMAIL_CONSTRAINT = "users_email_unique";

    private final MerchantRepository merchants;
    private final UserRepository users;
    private final PasswordHasher passwordHasher;
    private final LedgerAccounts ledgerAccounts;

    MerchantService(MerchantRepository merchants, UserRepository users, PasswordHasher passwordHasher,
            LedgerAccounts ledgerAccounts) {
        this.merchants = merchants;
        this.users = users;
        this.passwordHasher = passwordHasher;
        this.ledgerAccounts = ledgerAccounts;
    }

    /** Creates a merchant and its owner together. If either fails, neither is kept. */
    @Transactional
    public User signUp(String businessName, CurrencyCode defaultCurrency, String fullName, String email,
            String password) {
        String passwordHash = passwordHasher.hash(password);
        Merchant merchant = merchants.save(new Merchant(businessName, defaultCurrency));
        User owner;
        try {
            owner = users.saveAndFlush(new User(merchant, email, fullName, UserRole.OWNER, passwordHash));
        } catch (DataIntegrityViolationException ex) {
            // The database decides, so two simultaneous sign-ups with one email cannot both succeed.
            if (ex.getCause() instanceof ConstraintViolationException violation
                    && EMAIL_CONSTRAINT.equals(violation.getConstraintName())) {
                throw new ApiException(HttpStatus.CONFLICT, ErrorType.INVALID_REQUEST, "email_taken",
                        "An account with this email already exists", "email");
            }
            throw ex;
        }
        ledgerAccounts.openMerchantAccounts(merchant.getId(), defaultCurrency);
        return owner;
    }

    @Transactional(readOnly = true)
    public Merchant get(UUID merchantId) {
        return find(merchantId);
    }

    /** Null arguments leave the current value unchanged. */
    @Transactional
    public Merchant update(UUID merchantId, String name, CurrencyCode defaultCurrency) {
        Merchant merchant = find(merchantId);
        if (name != null) {
            merchant.rename(name);
        }
        if (defaultCurrency != null) {
            merchant.changeDefaultCurrency(defaultCurrency);
            ledgerAccounts.openMerchantAccounts(merchantId, defaultCurrency);
        }
        return merchants.saveAndFlush(merchant);
    }

    private Merchant find(UUID merchantId) {
        return merchants.findById(merchantId)
                .orElseThrow(() -> ApiException.notFound("merchant", merchantId.toString()));
    }
}
