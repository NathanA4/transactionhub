package com.transactionhub.engine.gateway;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Runs the client against a small fake gateway on a random local port. */
class GatewayClientTest {

    private static final String APPROVED = """
            {"authorization": {"id": "auth_1", "reference": "pi_1", "amount": 1000, "currency": "CAD",
             "card_token": "tok_visa", "status": "APPROVED", "decline_code": null,
             "created_at": "2026-12-24T20:00:00.123Z"}, "gateway": "Simulated Gateway"}
            """;

    private HttpServer server;
    private GatewayClient client;
    private final AtomicReference<String> lastRequest = new AtomicReference<>();
    private volatile Reply reply;

    private record Reply(int status, String body, Duration delay) {}

    @BeforeEach
    void startFakeGateway() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", this::handle);
        server.start();
        client = clientFor(URI.create("http://127.0.0.1:" + server.getAddress().getPort()));
    }

    @AfterEach
    void stopFakeGateway() {
        server.stop(0);
    }

    @Test
    void anApprovalIsRead() {
        reply(201, APPROVED);

        GatewayAuthorization authorization = client.authorize("pi_1", 1000, "CAD", "tok_visa");

        assertThat(authorization.approved()).isTrue();
        assertThat(authorization.id()).isEqualTo("auth_1");
        assertThat(authorization.amount()).isEqualTo(1000);
        assertThat(authorization.createdAt()).isEqualTo(Instant.parse("2026-12-24T20:00:00.123Z"));
    }

    @Test
    void theRequestUsesTheGatewaysFieldNames() {
        reply(201, APPROVED);

        client.authorize("pi_1", 1000, "CAD", "tok_visa");

        assertThat(lastRequest.get()).isEqualTo("POST /v1/authorizations "
                + "{\"reference\":\"pi_1\",\"amount\":1000,\"currency\":\"CAD\",\"card_token\":\"tok_visa\"}");
    }

    @Test
    void aDeclineIsAnAnswerNotAnError() {
        reply(201, APPROVED.replace("\"APPROVED\"", "\"DECLINED\"")
                .replace("\"decline_code\": null", "\"decline_code\": \"insufficient_funds\""));

        GatewayAuthorization authorization = client.authorize("pi_1", 1000, "CAD", "tok_insufficient_funds");

        assertThat(authorization.approved()).isFalse();
        assertThat(authorization.declineCode()).isEqualTo("insufficient_funds");
    }

    @Test
    void aRepeatedReferenceReturnsTheFirstAnswer() {
        reply(200, APPROVED);

        assertThat(client.authorize("pi_1", 1000, "CAD", "tok_visa").id()).isEqualTo("auth_1");
    }

    @Test
    void newFieldsFromTheGatewayAreIgnored() {
        reply(201, APPROVED.replace("\"gateway\"", "\"region\": \"test\", \"gateway\""));

        assertThat(client.authorize("pi_1", 1000, "CAD", "tok_visa").approved()).isTrue();
    }

    @Test
    void anUnknownTestCardIsRejected() {
        reply(400, "{\"error\": {\"code\": \"unknown_test_card\", \"message\": \"Unknown test card token: tok_x\"}}");

        assertThatThrownBy(() -> client.authorize("pi_1", 1000, "CAD", "tok_x"))
                .isInstanceOfSatisfying(GatewayException.class, ex -> {
                    assertThat(ex.kind()).isEqualTo(GatewayException.Kind.REJECTED);
                    assertThat(ex.code()).isEqualTo("unknown_test_card");
                });
    }

    @Test
    void aReusedReferenceIsRejected() {
        reply(409, "{\"error\": {\"code\": \"reference_reused\", \"message\": \"Already used\"}}");

        assertThatThrownBy(() -> client.authorize("pi_1", 2000, "CAD", "tok_visa"))
                .isInstanceOfSatisfying(GatewayException.class,
                        ex -> assertThat(ex.code()).isEqualTo("reference_reused"));
    }

    @Test
    void aRejectionWithoutABodyStillHasAMessage() {
        reply(400, "not json");

        assertThatThrownBy(() -> client.authorize("pi_1", 1000, "CAD", "tok_visa"))
                .isInstanceOfSatisfying(GatewayException.class, ex -> {
                    assertThat(ex.kind()).isEqualTo(GatewayException.Kind.REJECTED);
                    assertThat(ex.getMessage()).contains("400");
                });
    }

    @Test
    void aServerErrorMeansUnavailable() {
        reply(500, "{}");

        assertThatThrownBy(() -> client.authorize("pi_1", 1000, "CAD", "tok_visa"))
                .isInstanceOfSatisfying(GatewayException.class,
                        ex -> assertThat(ex.kind()).isEqualTo(GatewayException.Kind.UNAVAILABLE));
    }

    @Test
    void anEmptyAnswerMeansUnavailable() {
        reply(201, "{}");

        assertThatThrownBy(() -> client.authorize("pi_1", 1000, "CAD", "tok_visa"))
                .isInstanceOfSatisfying(GatewayException.class,
                        ex -> assertThat(ex.kind()).isEqualTo(GatewayException.Kind.UNAVAILABLE));
    }

    @Test
    void aSlowAnswerIsATimeout() {
        reply = new Reply(201, APPROVED, Duration.ofSeconds(2));

        assertThatThrownBy(() -> client.authorize("pi_1", 1000, "CAD", "tok_timeout"))
                .isInstanceOfSatisfying(GatewayException.class,
                        ex -> assertThat(ex.kind()).isEqualTo(GatewayException.Kind.TIMEOUT));
    }

    @Test
    void aGatewayThatIsNotRunningIsUnavailable() throws IOException {
        int freePort;
        try (ServerSocket socket = new ServerSocket(0)) {
            freePort = socket.getLocalPort();
        }
        GatewayClient nowhere = clientFor(URI.create("http://127.0.0.1:" + freePort));

        assertThatThrownBy(() -> nowhere.authorize("pi_1", 1000, "CAD", "tok_visa"))
                .isInstanceOfSatisfying(GatewayException.class,
                        ex -> assertThat(ex.kind()).isEqualTo(GatewayException.Kind.UNAVAILABLE));
    }

    @Test
    void anEarlierDecisionCanBeLookedUp() {
        reply(200, APPROVED);

        assertThat(client.find("pi_1")).hasValueSatisfying(found -> assertThat(found.id()).isEqualTo("auth_1"));
        assertThat(lastRequest.get()).isEqualTo("GET /v1/authorizations/pi_1 ");
    }

    @Test
    void aReferenceTheGatewayNeverSawIsEmpty() {
        reply(404, "{\"error\": {\"code\": \"authorization_not_found\", \"message\": \"No authorization\"}}");

        assertThat(client.find("pi_unknown")).isEmpty();
    }

    @Test
    void aFailedLookupIsNotMistakenForNotFound() {
        reply(503, "{}");

        assertThatThrownBy(() -> client.find("pi_1"))
                .isInstanceOfSatisfying(GatewayException.class,
                        ex -> assertThat(ex.kind()).isEqualTo(GatewayException.Kind.UNAVAILABLE));
    }

    private static GatewayClient clientFor(URI baseUrl) {
        return new GatewayClient(baseUrl, Duration.ofSeconds(1), Duration.ofMillis(500));
    }

    private void reply(int status, String body) {
        reply = new Reply(status, body, Duration.ZERO);
    }

    private void handle(HttpExchange exchange) throws IOException {
        String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        lastRequest.set(exchange.getRequestMethod() + " " + exchange.getRequestURI() + " " + body);
        Reply current = reply;
        try {
            Thread.sleep(current.delay());
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        }
        byte[] bytes = current.body().getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        exchange.sendResponseHeaders(current.status(), bytes.length);
        exchange.getResponseBody().write(bytes);
        exchange.close();
    }
}
