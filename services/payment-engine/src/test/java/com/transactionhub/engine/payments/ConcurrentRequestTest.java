package com.transactionhub.engine.payments;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.jayway.jsonpath.JsonPath;
import com.transactionhub.engine.common.money.CurrencyCode;
import com.transactionhub.engine.common.money.Money;
import com.transactionhub.engine.gateway.GatewayAuthorization;
import com.transactionhub.engine.gateway.GatewayClient;
import com.transactionhub.engine.merchants.Merchant;
import com.transactionhub.engine.merchants.MerchantRepository;
import com.transactionhub.engine.merchants.UserRole;
import com.transactionhub.engine.support.IntegrationTest;
import com.transactionhub.engine.support.TestUsers;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

// not @Transactional: each request has to commit for the race to be real
@IntegrationTest
class ConcurrentRequestTest {

    private static final int THREADS = 8;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private MerchantRepository merchants;

    @Autowired
    private PaymentIntentService payments;

    @Autowired
    private PaymentIntentRepository paymentIntents;

    @Autowired
    private JdbcTemplate jdbc;

    @MockitoBean
    private GatewayClient gateway;

    private UUID merchantId;
    private ExecutorService pool;

    @BeforeEach
    void setUp() {
        merchantId = merchants.saveAndFlush(new Merchant("Race Shop " + UUID.randomUUID(), CurrencyCode.CAD)).getId();
        pool = Executors.newFixedThreadPool(THREADS);
        when(gateway.authorize(anyString(), anyLong(), anyString(), anyString())).thenAnswer(call -> {
            Thread.sleep(100);
            return new GatewayAuthorization("auth_" + call.getArgument(0), call.getArgument(0), call.getArgument(1),
                    call.getArgument(2), GatewayAuthorization.Status.APPROVED, null, Instant.now());
        });
    }

    @AfterEach
    void tearDown() {
        pool.shutdownNow();
    }

    @Test
    void theSameKeySentAtOnceMakesOnePayment() throws Exception {
        List<MockHttpServletResponse> responses = race(() -> post("/v1/payment-intents")
                .header("Idempotency-Key", "double-click")
                .contentType(MediaType.APPLICATION_JSON).content("{\"amount\": 2550}"));

        assertThat(count("SELECT count(*) FROM payment_intents WHERE merchant_id = ?")).isEqualTo(1);
        assertThat(responses).allSatisfy(r -> assertThat(r.getStatus()).isIn(201, 409));
        List<String> ids = responses.stream().filter(r -> r.getStatus() == 201).map(this::id).distinct().toList();
        assertThat(ids).hasSize(1);
    }

    @Test
    void confirmingAtOnceChargesOnce() throws Exception {
        UUID id = newPayment(CaptureMethod.AUTOMATIC);

        List<MockHttpServletResponse> responses = race(() -> post("/v1/payment-intents/{id}/confirm", id)
                .contentType(MediaType.APPLICATION_JSON).content("{\"payment_method\": \"tok_visa\"}"));

        verify(gateway, times(1)).authorize(anyString(), anyLong(), anyString(), anyString());
        assertThat(responses).filteredOn(r -> r.getStatus() == 200).hasSize(1);
        assertThat(responses).filteredOn(r -> r.getStatus() == 409).hasSize(THREADS - 1);
        assertThat(paymentIntents.findById(id).orElseThrow().getStatus()).isEqualTo(PaymentIntentStatus.SUCCEEDED);
    }

    @Test
    void capturingAtOnceCapturesOnce() throws Exception {
        UUID id = heldPayment();

        List<MockHttpServletResponse> responses = race(() -> post("/v1/payment-intents/{id}/capture", id));

        assertThat(responses).filteredOn(r -> r.getStatus() == 200).hasSize(1);
        assertThat(responses).filteredOn(r -> r.getStatus() == 409).hasSize(THREADS - 1);
        assertThat(historyLength(id)).isEqualTo(4);
    }

    @Test
    void captureAndCancelAtOnceOnlyOneWins() throws Exception {
        UUID id = heldPayment();
        CountDownLatch start = new CountDownLatch(1);
        Future<MockHttpServletResponse> capture = pool.submit(send(start, () -> post("/v1/payment-intents/{id}/capture", id)));
        Future<MockHttpServletResponse> cancel = pool.submit(send(start, () -> post("/v1/payment-intents/{id}/cancel", id)));
        start.countDown();

        int captured = capture.get().getStatus();
        int canceled = cancel.get().getStatus();
        PaymentIntentStatus end = paymentIntents.findById(id).orElseThrow().getStatus();

        assertThat(List.of(captured, canceled)).containsExactlyInAnyOrder(200, 409);
        assertThat(end).isEqualTo(captured == 200 ? PaymentIntentStatus.SUCCEEDED : PaymentIntentStatus.CANCELED);
        assertThat(historyLength(id)).isEqualTo(4);
    }

    private UUID newPayment(CaptureMethod captureMethod) {
        return payments.create(merchantId, new Money(2550, CurrencyCode.CAD), null, captureMethod).getId();
    }

    private UUID heldPayment() throws Exception {
        UUID id = newPayment(CaptureMethod.MANUAL);
        MockHttpServletResponse confirmed = mockMvc.perform(post("/v1/payment-intents/{id}/confirm", id)
                        .with(TestUsers.signedIn(merchantId, UserRole.OWNER))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"payment_method\": \"tok_visa\"}"))
                .andReturn().getResponse();
        assertThat(confirmed.getStatus()).isEqualTo(200);
        return id;
    }

    private List<MockHttpServletResponse> race(Callable<MockHttpServletRequestBuilder> request) throws Exception {
        CountDownLatch start = new CountDownLatch(1);
        List<Future<MockHttpServletResponse>> futures = new ArrayList<>();
        for (int i = 0; i < THREADS; i++) {
            futures.add(pool.submit(send(start, request)));
        }
        start.countDown();
        List<MockHttpServletResponse> responses = new ArrayList<>();
        for (Future<MockHttpServletResponse> future : futures) {
            responses.add(future.get());
        }
        return responses;
    }

    private Callable<MockHttpServletResponse> send(CountDownLatch start, Callable<MockHttpServletRequestBuilder> request) {
        return () -> {
            MockHttpServletRequestBuilder builder = request.call().with(TestUsers.signedIn(merchantId, UserRole.OWNER));
            start.await();
            return mockMvc.perform(builder).andReturn().getResponse();
        };
    }

    private String id(MockHttpServletResponse response) {
        try {
            return JsonPath.read(response.getContentAsString(), "$.id");
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private int count(String sql) {
        return jdbc.queryForObject(sql, Integer.class, merchantId);
    }

    private int historyLength(UUID id) {
        return jdbc.queryForObject("SELECT count(*) FROM payment_status_changes WHERE payment_intent_id = ?",
                Integer.class, id);
    }
}
