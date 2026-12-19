package com.transactionhub.engine.merchants;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.transactionhub.engine.common.money.CurrencyCode;
import com.transactionhub.engine.common.security.PasswordHasher;
import com.transactionhub.engine.support.IntegrationTest;
import java.util.EnumMap;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

@IntegrationTest
@Transactional
class UserPermissionTest {

    private static final String PASSWORD = "correct horse battery staple";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private MerchantRepository merchants;

    @Autowired
    private UserRepository users;

    @Autowired
    private PasswordHasher passwordHasher;

    private final Map<UserRole, User> team = new EnumMap<>(UserRole.class);

    @BeforeEach
    void createTeam() {
        Merchant merchant = merchants.save(new Merchant("Test Shop", CurrencyCode.CAD));
        String hash = passwordHasher.hash(PASSWORD);
        for (UserRole role : UserRole.values()) {
            team.put(role, users.saveAndFlush(
                    new User(merchant, "team-" + role + "@example.com", "Test " + role, role, hash)));
        }
    }

    @ParameterizedTest
    @CsvSource({
        "OWNER,     200, 200, 200",
        "ADMIN,     200, 200, 403",
        "DEVELOPER, 403, 200, 403",
        "VIEWER,    403, 403, 403"
    })
    void eachRoleCanDoOnlyWhatItIsAllowedTo(UserRole role, int updateMerchant, int listUsers, int changeRole)
            throws Exception {
        String token = signIn(role);

        send(token, get("/v1/merchant")).andExpect(status().isOk());
        send(token, patch("/v1/merchant").content("{\"name\": \"Renamed\"}")).andExpect(status().is(updateMerchant));
        send(token, get("/v1/users")).andExpect(status().is(listUsers));
        changeRole(token, team.get(UserRole.VIEWER).getId(), "VIEWER").andExpect(status().is(changeRole));
    }

    @Test
    void deniedRequestsUseTheStandardErrorFormat() throws Exception {
        send(signIn(UserRole.VIEWER), get("/v1/users"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("permission_denied"))
                .andExpect(jsonPath("$.error.request_id").exists());
    }

    @Test
    void roleChangeAppliesToSomeoneAlreadySignedIn() throws Exception {
        String viewer = signIn(UserRole.VIEWER);
        send(viewer, get("/v1/users")).andExpect(status().isForbidden());

        changeRole(signIn(UserRole.OWNER), team.get(UserRole.VIEWER).getId(), "DEVELOPER")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.role").value("DEVELOPER"));

        send(viewer, get("/v1/users"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(4));
    }

    @Test
    void ownerCannotBeDemotedOrDuplicated() throws Exception {
        String owner = signIn(UserRole.OWNER);

        changeRole(owner, team.get(UserRole.OWNER).getId(), "VIEWER")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("owner_role_fixed"));
        changeRole(owner, team.get(UserRole.ADMIN).getId(), "OWNER")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("role_not_assignable"));
    }

    @Test
    void cannotSeeOrChangeAnotherMerchantsUsers() throws Exception {
        Merchant other = merchants.save(new Merchant("Other Shop", CurrencyCode.CAD));
        User outsider = users.saveAndFlush(new User(other, "outsider@example.com", "Outsider", UserRole.VIEWER,
                passwordHasher.hash(PASSWORD)));
        String owner = signIn(UserRole.OWNER);

        changeRole(owner, outsider.getId(), "ADMIN").andExpect(status().isNotFound());
        send(owner, get("/v1/users")).andExpect(jsonPath("$.data.length()").value(4));
    }

    private ResultActions changeRole(String token, UUID userId, String role) throws Exception {
        return send(token, patch("/v1/users/{id}", userId).content("{\"role\": \"%s\"}".formatted(role)));
    }

    private ResultActions send(String token, MockHttpServletRequestBuilder request) throws Exception {
        return mockMvc.perform(
                request.header("Authorization", "Bearer " + token).contentType(MediaType.APPLICATION_JSON));
    }

    private String signIn(UserRole role) throws Exception {
        String body = mockMvc.perform(post("/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\": \"%s\", \"password\": \"%s\"}"
                                .formatted(team.get(role).getEmail(), PASSWORD)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.token");
    }
}
