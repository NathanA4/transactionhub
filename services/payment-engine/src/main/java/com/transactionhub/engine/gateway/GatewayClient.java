package com.transactionhub.engine.gateway;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpConnectTimeoutException;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.http.converter.json.JacksonJsonHttpMessageConverter;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpStatusCodeException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.PropertyNamingStrategies;
import tools.jackson.databind.json.JsonMapper;

/** Talks to the gateway simulator. Only test card tokens are ever sent, never card numbers. */
@Component
public class GatewayClient {

    private static final Logger log = LoggerFactory.getLogger(GatewayClient.class);

    private final RestClient http;

    public GatewayClient(@Value("${transactionhub.gateway.base-url}") URI baseUrl,
            @Value("${transactionhub.gateway.connect-timeout}") Duration connectTimeout,
            @Value("${transactionhub.gateway.read-timeout}") Duration readTimeout) {
        var requestFactory = new JdkClientHttpRequestFactory(
                HttpClient.newBuilder().connectTimeout(connectTimeout).build());
        requestFactory.setReadTimeout(readTimeout);
        // Our own API is strict about what it accepts. As a client we ignore fields the gateway adds later.
        JsonMapper mapper = JsonMapper.builder()
                .propertyNamingStrategy(PropertyNamingStrategies.SNAKE_CASE)
                .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
                .build();
        this.http = RestClient.builder()
                .baseUrl(baseUrl.toString())
                .requestFactory(requestFactory)
                .configureMessageConverters(converters -> converters.withJsonConverter(
                        new JacksonJsonHttpMessageConverter(mapper)))
                .build();
    }

    private record AuthorizeRequest(String reference, long amount, String currency, String cardToken) {}

    private record AuthorizationResponse(GatewayAuthorization authorization) {}

    private record ErrorResponse(ErrorDetail error) {}

    private record ErrorDetail(String code, String message) {}

    /**
     * Asks the gateway to approve a payment. The reference makes this safe to send again after a timeout: the
     * gateway answers with its first decision instead of authorizing twice.
     */
    public GatewayAuthorization authorize(String reference, long amount, String currency, String cardToken) {
        AuthorizationResponse response = call(() -> http.post()
                .uri("/v1/authorizations")
                .contentType(MediaType.APPLICATION_JSON)
                .body(new AuthorizeRequest(reference, amount, currency, cardToken))
                .retrieve()
                .body(AuthorizationResponse.class));
        GatewayAuthorization authorization = response == null ? null : response.authorization();
        if (authorization == null) {
            throw new GatewayException(GatewayException.Kind.UNAVAILABLE, null, "Gateway sent an empty answer", null);
        }
        log.debug("Gateway answered {} for reference {}", authorization.status(), reference);
        return authorization;
    }

    /** What the gateway decided for a reference, if it got that far. */
    public Optional<GatewayAuthorization> find(String reference) {
        try {
            AuthorizationResponse response = call(() -> http.get()
                    .uri("/v1/authorizations/{reference}", reference)
                    .retrieve()
                    .body(AuthorizationResponse.class));
            return Optional.ofNullable(response).map(AuthorizationResponse::authorization);
        } catch (GatewayException ex) {
            if (ex.getCause() instanceof HttpClientErrorException.NotFound) {
                return Optional.empty();
            }
            throw ex;
        }
    }

    private interface Call<T> {
        T run();
    }

    private static <T> T call(Call<T> call) {
        try {
            return call.run();
        } catch (HttpStatusCodeException ex) {
            if (ex.getStatusCode().is4xxClientError() && ex.getStatusCode() != HttpStatus.TOO_MANY_REQUESTS) {
                ErrorDetail error = errorOf(ex);
                throw new GatewayException(GatewayException.Kind.REJECTED, error.code(), error.message(), ex);
            }
            throw new GatewayException(GatewayException.Kind.UNAVAILABLE, null,
                    "Gateway failed with status " + ex.getStatusCode().value(), ex);
        } catch (ResourceAccessException ex) {
            if (isReadTimeout(ex)) {
                throw new GatewayException(GatewayException.Kind.TIMEOUT, null, "Gateway did not answer in time", ex);
            }
            throw new GatewayException(GatewayException.Kind.UNAVAILABLE, null, "Gateway could not be reached", ex);
        } catch (RestClientException ex) {
            throw new GatewayException(GatewayException.Kind.UNAVAILABLE, null, "Gateway sent an unreadable answer", ex);
        }
    }

    private static ErrorDetail errorOf(HttpStatusCodeException ex) {
        try {
            ErrorResponse body = ex.getResponseBodyAs(ErrorResponse.class);
            if (body != null && body.error() != null) {
                return body.error();
            }
        } catch (RuntimeException ignored) {
            // Fall through to a generic message.
        }
        return new ErrorDetail(null, "Gateway refused the request with status " + ex.getStatusCode().value());
    }

    // A connect timeout means the request never got there, so it counts as unavailable, not as a timeout.
    private static boolean isReadTimeout(Throwable ex) {
        for (Throwable cause = ex; cause != null; cause = cause.getCause()) {
            if (cause instanceof HttpConnectTimeoutException) {
                return false;
            }
            if (cause instanceof HttpTimeoutException) {
                return true;
            }
        }
        return false;
    }
}
