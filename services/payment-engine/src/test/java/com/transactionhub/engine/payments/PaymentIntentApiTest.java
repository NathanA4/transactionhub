package com.transactionhub.engine.payments;

import static org.hamcrest.Matchers.nullValue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.transactionhub.engine.common.money.CurrencyCode;
import com.transactionhub.engine.merchants.AuthenticatedUser;
import com.transactionhub.engine.merchants.Merchant;
import com.transactionhub.engine.merchants.MerchantRepository;
import com.transactionhub.engine.merchants.UserRole;
import com.transactionhub.engine.support.IntegrationTest;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.annotation.Transactional;

@IntegrationTest
@Transactional
class PaymentIntentApiTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private MerchantRepository merchants;

    private UUID merchantId;

    @BeforeEach
    void createMerchant() {
        merchantId = merchants.saveAndFlush(new Merchant("Test Shop", CurrencyCode.CAD)).getId();
    }

    @Test
    void createsAPaymentAndReadsItBack() throws Exception {
        String id = JsonPath.read(create("{\"amount\": 2550, \"currency\": \"etb\", \"description\": \"Coffee beans\"}")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("REQUIRES_CONFIRMATION"))
                .andReturn().getResponse().getContentAsString(), "$.id");

        mockMvc.perform(get("/v1/payment-intents/{id}", id).with(user(merchantId, UserRole.OWNER)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(id))
                .andExpect(jsonPath("$.amount").value(2550))
                .andExpect(jsonPath("$.currency").value("ETB"))
                .andExpect(jsonPath("$.description").value("Coffee beans"))
                .andExpect(jsonPath("$.created_at").exists());
    }

    @Test
    void currencyDefaultsToTheMerchants() throws Exception {
        create("{\"amount\": 100}")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.currency").value("CAD"))
                .andExpect(jsonPath("$.description").value(nullValue()));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', quoteCharacter = '\'', value = {
        "{}                                   | parameter_invalid    | amount",
        "{\"amount\": 0}                      | parameter_invalid    | amount",
        "{\"amount\": -5}                     | parameter_invalid    | amount",
        "{\"amount\": 100, \"currency\": \"XXX\"} | currency_unsupported | currency"
    })
    void rejectsInvalidRequests(String body, String code, String param) throws Exception {
        create(body)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value(code))
                .andExpect(jsonPath("$.error.param").value(param));
    }

    @ParameterizedTest
    @ValueSource(strings = {"10.5", "true", "\"ten\"", "99999999999999999999"})
    void wrongTypeOfAmountNamesTheField(String amount) throws Exception {
        create("{\"amount\": %s}".formatted(amount))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("parameter_invalid"))
                .andExpect(jsonPath("$.error.param").value("amount"));
    }

    @Test
    void misspelledFieldIsRejectedInsteadOfIgnored() throws Exception {
        create("{\"amount\": 100, \"curency\": \"USD\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("parameter_unknown"))
                .andExpect(jsonPath("$.error.param").value("curency"));
    }

    @Test
    void amountAboveTheLimitIsRejected() throws Exception {
        create("{\"amount\": 100000000}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.param").value("amount"));
        create("{\"amount\": 99999999}").andExpect(status().isCreated());
    }

    @Test
    void fieldSentTwiceIsRejectedInsteadOfKeepingOneValue() throws Exception {
        create("{\"amount\": 100, \"amount\": 99999}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("parameter_duplicate"))
                .andExpect(jsonPath("$.error.param").value("amount"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"{\"amount\": 100} {\"amount\": 5}", "{\"amount\": 100} extra"})
    void textAfterTheJsonIsRejected(String body) throws Exception {
        create(body).andExpect(status().isBadRequest()).andExpect(jsonPath("$.error.code").value("invalid_request"));
    }

    @Test
    void deeplyNestedJsonIsRejected() throws Exception {
        create("{\"amount\": 100, \"x\": " + "[".repeat(50) + "]".repeat(50) + "}")
                .andExpect(status().isBadRequest());
    }

    @Test
    void invisibleControlCharactersAreRejectedButLineBreaksAreAllowed() throws Exception {
        create("{\"amount\": 100, \"description\": \"Gift\\u0007card\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.param").value("description"));
        create("{\"amount\": 100, \"description\": \"Line one\\nLine two\"}")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.description").value("Line one\nLine two"));
    }

    @Test
    void nulCharacterIsAClientErrorNotAServerError() throws Exception {
        create("{\"amount\": 100, \"description\": \"a\\u0000b\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.param").value("description"));
    }

    @Test
    void rejectsADescriptionThatIsTooLong() throws Exception {
        create("{\"amount\": 100, \"description\": \"%s\"}".formatted("x".repeat(501)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.param").value("description"));
    }

    @Test
    void anotherMerchantsPaymentIsNotFound() throws Exception {
        String id = JsonPath.read(
                create("{\"amount\": 100}").andReturn().getResponse().getContentAsString(), "$.id");
        UUID other = merchants.saveAndFlush(new Merchant("Other Shop", CurrencyCode.CAD)).getId();

        mockMvc.perform(get("/v1/payment-intents/{id}", id).with(user(other, UserRole.OWNER)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("resource_missing"));
    }

    @Test
    void malformedIdIsABadRequest() throws Exception {
        mockMvc.perform(get("/v1/payment-intents/not-an-id").with(user(merchantId, UserRole.OWNER)))
                .andExpect(status().isBadRequest());
    }

    @ParameterizedTest
    @EnumSource(UserRole.class)
    void everyRoleCanReadButViewersCannotCreate(UserRole role) throws Exception {
        String id = JsonPath.read(
                create("{\"amount\": 100}").andReturn().getResponse().getContentAsString(), "$.id");

        mockMvc.perform(get("/v1/payment-intents/{id}", id).with(user(merchantId, role))).andExpect(status().isOk());
        createAs(role, "{\"amount\": 100}").andExpect(status().is(role == UserRole.VIEWER ? 403 : 201));
    }

    @Test
    void requiresSignIn() throws Exception {
        mockMvc.perform(post("/v1/payment-intents").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\": 100}"))
                .andExpect(status().isUnauthorized());
    }

    private ResultActions create(String body) throws Exception {
        return createAs(UserRole.OWNER, body);
    }

    private ResultActions createAs(UserRole role, String body) throws Exception {
        return mockMvc.perform(post("/v1/payment-intents").with(user(merchantId, role))
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private static RequestPostProcessor user(UUID merchantId, UserRole role) {
        AuthenticatedUser user =
                new AuthenticatedUser(UUID.randomUUID(), merchantId, "user@example.com", "Test User", role);
        return authentication(UsernamePasswordAuthenticationToken.authenticated(user, null,
                role.permissions().stream().map(permission -> new SimpleGrantedAuthority(permission.name())).toList()));
    }
}
