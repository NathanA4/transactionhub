package com.transactionhub.engine.idempotency;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

class RequestFingerprintTest {

    private static String of(String path, String body) {
        return RequestFingerprint.of("POST", path, body.getBytes(StandardCharsets.UTF_8));
    }

    @Test
    void fieldOrderAndSpacingAreIgnored() {
        assertThat(of("/v1/x", "{\"a\":1,\"b\":{\"c\":2,\"d\":3}}"))
                .isEqualTo(of("/v1/x", "{ \"b\": {\"d\": 3, \"c\": 2},\n \"a\": 1 }"));
    }

    @Test
    void valuesAndPathsMatter() {
        assertThat(of("/v1/x", "{\"a\":1}")).isNotEqualTo(of("/v1/x", "{\"a\":2}"));
        assertThat(of("/v1/x", "{\"a\":1}")).isNotEqualTo(of("/v1/y", "{\"a\":1}"));
        assertThat(of("/v1/x", "{\"a\":1}")).isNotEqualTo(of("/v1/x", "{\"a\":\"1\"}"));
    }

    @Test
    void emptyAndBrokenBodiesStillGetAStableFingerprint() {
        assertThat(of("/v1/x", "")).isEqualTo(of("/v1/x", "")).hasSize(64);
        assertThat(of("/v1/x", "{not json")).isEqualTo(of("/v1/x", "{not json"));
        assertThat(of("/v1/x", "{not json")).isNotEqualTo(of("/v1/x", ""));
    }
}
