package com.transactionhub.engine.merchants;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.transactionhub.engine.common.money.CurrencyCode;
import com.transactionhub.engine.support.IntegrationTest;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.support.TransactionTemplate;

/** Not transactional: requests commit for real, so each test uses its own email addresses. */
@IntegrationTest
class MerchantAccountTest {

    private static final String PASSWORD = "correct horse battery staple";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private MerchantRepository merchants;

    @Autowired
    private TransactionTemplate transactions;

    @Autowired
    private JdbcTemplate jdbc;

    private final String email = "owner-" + UUID.randomUUID() + "@example.com";

    @Test
    void newOwnerCanSignUpSignInAndSeeTheirMerchant() throws Exception {
        signUp("Test Shop", "etb", email, PASSWORD)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.merchant.name").value("Test Shop"))
                .andExpect(jsonPath("$.merchant.default_currency").value("ETB"))
                .andExpect(jsonPath("$.merchant.status").value("ACTIVE"))
                .andExpect(jsonPath("$.owner.email").value(email))
                .andExpect(jsonPath("$.owner.role").value("OWNER"));

        mockMvc.perform(get("/v1/merchant").header("Authorization", signIn(email)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Test Shop"));
    }

    @Test
    void failedSignUpLeavesNoMerchantBehind() throws Exception {
        signUp("First Shop", "CAD", email, PASSWORD).andExpect(status().isCreated());
        long before = merchants.count();

        signUp("Second Shop", "CAD", email.toUpperCase(), PASSWORD)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("email_taken"))
                .andExpect(jsonPath("$.error.param").value("email"));

        assertThat(merchants.count()).isEqualTo(before);
    }

    @Test
    void simultaneousSignUpsWithOneEmailCreateOneAccount() throws Exception {
        int attempts = 8;
        long before = merchants.count();
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Integer>> results = new ArrayList<>();
        try (ExecutorService executor = Executors.newFixedThreadPool(attempts)) {
            for (int i = 0; i < attempts; i++) {
                results.add(executor.submit(() -> {
                    start.await();
                    return signUp("Race Shop", "CAD", email, PASSWORD).andReturn().getResponse().getStatus();
                }));
            }
            start.countDown();
        }

        List<Integer> statuses = new ArrayList<>();
        for (Future<Integer> result : results) {
            statuses.add(result.get());
        }
        assertThat(statuses).containsOnlyOnce(201);
        assertThat(statuses).filteredOn(code -> code == 409).hasSize(attempts - 1);
        assertThat(merchants.count()).isEqualTo(before + 1);
    }

    @Test
    void rejectsInvalidSignUps() throws Exception {
        signUp("Test Shop", "XXX", email, PASSWORD)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("currency_unsupported"))
                .andExpect(jsonPath("$.error.param").value("default_currency"));
        signUp("Test Shop", "CAD", email, "too short")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("password_too_short"));
        signUp("Test Shop", "CAD", email, "é".repeat(40))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("password_too_long"));
        signUp("Test Shop", "CAD", "not-an-email", PASSWORD)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.param").value("email"));
        signUp("Test\\u0000Shop", "CAD", email, PASSWORD)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.param").value("business_name"));
        signUp("  ", "CAD", email, PASSWORD)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.param").value("business_name"));
    }

    @Test
    void updatesOnlyTheFieldsThatWereSent() throws Exception {
        signUp("Old Name", "CAD", email, PASSWORD);
        String authorization = signIn(email);

        update(authorization, "{\"name\": \"New Name\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("New Name"))
                .andExpect(jsonPath("$.default_currency").value("CAD"));
        update(authorization, "{\"default_currency\": \"USD\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("New Name"))
                .andExpect(jsonPath("$.default_currency").value("USD"));
        update(authorization, "{\"name\": \"  \"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.param").value("name"));
    }

    @Test
    void oneMerchantsUpdateDoesNotTouchAnother() throws Exception {
        String otherEmail = "other-" + email;
        signUp("Mine", "CAD", email, PASSWORD);
        signUp("Theirs", "CAD", otherEmail, PASSWORD);

        update(signIn(email), "{\"name\": \"Renamed\"}").andExpect(status().isOk());

        mockMvc.perform(get("/v1/merchant").header("Authorization", signIn(otherEmail)))
                .andExpect(jsonPath("$.name").value("Theirs"));
    }

    @Test
    void merchantEndpointRequiresSignIn() throws Exception {
        mockMvc.perform(get("/v1/merchant")).andExpect(status().isUnauthorized());
    }

    @Test
    void renameBasedOnStaleDataCannotUndoASuspension() {
        UUID id = merchants.save(new Merchant("Test Shop", CurrencyCode.CAD)).getId();
        Merchant stale = merchants.findById(id).orElseThrow();
        transactions.executeWithoutResult(tx -> merchants.findById(id).orElseThrow().suspend());

        stale.rename("New Name");

        assertThatThrownBy(() -> merchants.save(stale))
                .isInstanceOf(ObjectOptimisticLockingFailureException.class);
        assertThat(jdbc.queryForObject("SELECT status FROM merchants WHERE id = ?", String.class, id))
                .isEqualTo("SUSPENDED");
    }

    private ResultActions signUp(String name, String currency, String email, String password) throws Exception {
        return mockMvc.perform(post("/v1/merchants").contentType(MediaType.APPLICATION_JSON).content("""
                {"business_name": "%s", "default_currency": "%s", "full_name": "Test Owner",
                 "email": "%s", "password": "%s"}
                """.formatted(name, currency, email, password)));
    }

    private ResultActions update(String authorization, String body) throws Exception {
        return mockMvc.perform(patch("/v1/merchant").header("Authorization", authorization)
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private String signIn(String email) throws Exception {
        String body = mockMvc.perform(post("/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\": \"%s\", \"password\": \"%s\"}".formatted(email, PASSWORD)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return "Bearer " + JsonPath.read(body, "$.token");
    }
}
