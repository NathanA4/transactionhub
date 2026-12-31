package com.transactionhub.engine.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.transactionhub.engine.common.money.CurrencyCode;
import com.transactionhub.engine.merchants.Merchant;
import com.transactionhub.engine.merchants.MerchantRepository;
import com.transactionhub.engine.merchants.User;
import com.transactionhub.engine.merchants.UserRepository;
import com.transactionhub.engine.merchants.UserRole;
import com.transactionhub.engine.support.IntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

@IntegrationTest
@Transactional
class AuthenticationTest {

    private static final String PASSWORD = "correct horse battery staple";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private MerchantRepository merchants;

    @Autowired
    private UserRepository users;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private JdbcTemplate jdbc;

    private Merchant merchant;
    private User user;

    @BeforeEach
    void createUser() {
        merchant = merchants.saveAndFlush(new Merchant("Test Shop", CurrencyCode.CAD));
        user = users.saveAndFlush(new User(
                merchant, "owner@example.com", "Test Owner", UserRole.OWNER, passwordEncoder.encode(PASSWORD)));
    }

    @Test
    void signsInAndIdentifiesTheUser() throws Exception {
        String token = signIn();

        me(token)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(user.getId().toString()))
                .andExpect(jsonPath("$.merchant_id").value(merchant.getId().toString()))
                .andExpect(jsonPath("$.role").value("OWNER"))
                .andExpect(jsonPath("$.password_hash").doesNotExist());
    }

    @Test
    void emailIsNotCaseSensitive() throws Exception {
        login(" OWNER@Example.com ", PASSWORD).andExpect(status().isOk());
    }

    @Test
    void wrongPasswordAndUnknownEmailAreIndistinguishable() throws Exception {
        for (ResultActions result : new ResultActions[] {
            login("owner@example.com", "wrong"), login("nobody@example.com", PASSWORD)
        }) {
            result.andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.error.type").value("authentication_error"))
                    .andExpect(jsonPath("$.error.code").value("invalid_credentials"))
                    .andExpect(jsonPath("$.error.message").value("Email or password is incorrect"));
        }
    }

    @Test
    void overlongPasswordIsRejectedAsWrongCredentials() throws Exception {
        login("owner@example.com", "x".repeat(500)).andExpect(status().isUnauthorized());
    }

    @Test
    void missingPasswordIsAValidationError() throws Exception {
        mockMvc.perform(post("/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\": \"owner@example.com\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.param").value("password"));
    }

    @Test
    void requestsWithoutAValidTokenGetTheStandardErrorFormat() throws Exception {
        mockMvc.perform(get("/v1/auth/me"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string("WWW-Authenticate", "Bearer"))
                .andExpect(jsonPath("$.error.code").value("authentication_required"))
                .andExpect(jsonPath("$.error.request_id").exists());
        me("ths_forged").andExpect(status().isUnauthorized());
    }

    @Test
    void logoutRevokesOnlyThatSession() throws Exception {
        String laptop = signIn();
        String phone = signIn();

        mockMvc.perform(post("/v1/auth/logout").header("Authorization", "Bearer " + laptop))
                .andExpect(status().isNoContent());

        me(laptop).andExpect(status().isUnauthorized());
        me(phone).andExpect(status().isOk());
    }

    @Test
    void expiredSessionIsRejected() throws Exception {
        String token = signIn();
        jdbc.update("UPDATE user_sessions SET created_at = now() - interval '2 days', expires_at = now() - interval '1 day'");

        me(token).andExpect(status().isUnauthorized());
    }

    @Test
    void suspendingTheMerchantBlocksExistingSessionsAndNewLogins() throws Exception {
        String token = signIn();
        merchant.suspend();
        merchants.flush();

        me(token).andExpect(status().isUnauthorized());
        login("owner@example.com", PASSWORD)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("merchant_suspended"));
    }

    @Test
    void neitherPasswordNorTokenIsStoredInPlainText() throws Exception {
        String token = signIn();

        assertThat(jdbc.queryForObject("SELECT password_hash FROM users WHERE id = ?", String.class, user.getId()))
                .startsWith("{bcrypt}")
                .doesNotContain(PASSWORD);
        assertThat(jdbc.queryForObject("SELECT token_hash FROM user_sessions WHERE user_id = ?", String.class, user.getId()))
                .isEqualTo(SessionToken.hash(token))
                .isNotEqualTo(token);
    }

    private String signIn() throws Exception {
        String body = login("owner@example.com", PASSWORD)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.expires_at").exists())
                .andReturn().getResponse().getContentAsString();
        // The test transaction is still open, so write the session out for the tests that read it over JDBC.
        users.flush();
        return JsonPath.read(body, "$.token");
    }

    private ResultActions login(String email, String password) throws Exception {
        return mockMvc.perform(post("/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\": \"%s\", \"password\": \"%s\"}".formatted(email, password)));
    }

    private ResultActions me(String token) throws Exception {
        return mockMvc.perform(get("/v1/auth/me").header("Authorization", "Bearer " + token));
    }
}
