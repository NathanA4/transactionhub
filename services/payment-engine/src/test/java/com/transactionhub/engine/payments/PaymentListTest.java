package com.transactionhub.engine.payments;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.transactionhub.engine.common.money.CurrencyCode;
import com.transactionhub.engine.common.money.Money;
import com.transactionhub.engine.merchants.AuthenticatedUser;
import com.transactionhub.engine.merchants.Merchant;
import com.transactionhub.engine.merchants.MerchantRepository;
import com.transactionhub.engine.merchants.UserRole;
import com.transactionhub.engine.support.IntegrationTest;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.annotation.Transactional;

@IntegrationTest
@Transactional
class PaymentListTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private MerchantRepository merchants;

    @Autowired
    private PaymentIntentService paymentIntents;

    private UUID merchantId;

    /** Oldest first, as created. */
    private final List<String> created = new ArrayList<>();

    @BeforeEach
    void createPayments() {
        merchantId = merchants.saveAndFlush(new Merchant("Test Shop", CurrencyCode.CAD)).getId();
        for (int i = 1; i <= 5; i++) {
            created.add(paymentIntents.create(merchantId, new Money(i * 100, CurrencyCode.CAD), "Order " + i)
                    .getId().toString());
        }
    }

    @Test
    void listsNewestFirst() throws Exception {
        list("")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(5))
                .andExpect(jsonPath("$.data[0].id").value(created.get(4)))
                .andExpect(jsonPath("$.data[4].id").value(created.get(0)))
                .andExpect(jsonPath("$.has_more").value(false));
    }

    @Test
    void pagesThroughEveryPaymentExactlyOnce() throws Exception {
        list("?limit=2")
                .andExpect(jsonPath("$.data[0].id").value(created.get(4)))
                .andExpect(jsonPath("$.data[1].id").value(created.get(3)))
                .andExpect(jsonPath("$.has_more").value(true));
        list("?limit=2&starting_after=" + created.get(3))
                .andExpect(jsonPath("$.data[0].id").value(created.get(2)))
                .andExpect(jsonPath("$.data[1].id").value(created.get(1)))
                .andExpect(jsonPath("$.has_more").value(true));
        list("?limit=2&starting_after=" + created.get(1))
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].id").value(created.get(0)))
                .andExpect(jsonPath("$.has_more").value(false));
    }

    @Test
    void showsOnlyTheMerchantsOwnPayments() throws Exception {
        UUID other = merchants.saveAndFlush(new Merchant("Other Shop", CurrencyCode.CAD)).getId();
        paymentIntents.create(other, new Money(100, CurrencyCode.CAD), null);

        list("").andExpect(jsonPath("$.data.length()").value(5));
        mockMvc.perform(get("/v1/payment-intents").with(user(other)))
                .andExpect(jsonPath("$.data.length()").value(1));
    }

    @ParameterizedTest
    @ValueSource(strings = {"?limit=0", "?limit=101", "?limit=ten"})
    void rejectsABadLimit(String query) throws Exception {
        list(query)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.param").value("limit"));
    }

    @Test
    void rejectsAMalformedCursor() throws Exception {
        list("?starting_after=pay_123")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.param").value("starting_after"));
    }

    private ResultActions list(String query) throws Exception {
        return mockMvc.perform(get("/v1/payment-intents" + query).with(user(merchantId)));
    }

    private static RequestPostProcessor user(UUID merchantId) {
        AuthenticatedUser user = new AuthenticatedUser(
                UUID.randomUUID(), merchantId, "viewer@example.com", "Test Viewer", UserRole.VIEWER);
        return authentication(UsernamePasswordAuthenticationToken.authenticated(user, null,
                UserRole.VIEWER.permissions().stream().map(p -> new SimpleGrantedAuthority(p.name())).toList()));
    }
}
