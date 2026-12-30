package com.transactionhub.engine.idempotency;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Repository;

@Repository
class IdempotencyKeys {

    private static final Logger log = LoggerFactory.getLogger(IdempotencyKeys.class);

    sealed interface Claim {}

    record Claimed(UUID id) implements Claim {}

    record InProgress() implements Claim {}

    record Reused() implements Claim {}

    record Stored(int status, String body) implements Claim {}

    private final JdbcTemplate jdbc;
    private final Duration keepFor;

    IdempotencyKeys(JdbcTemplate jdbc, @Value("${transactionhub.idempotency.keep-for:24h}") Duration keepFor) {
        this.jdbc = jdbc;
        this.keepFor = keepFor;
    }

    // plain jdbc on purpose: the insert commits straight away so a second request sees the claim
    Claim claim(UUID merchantId, String key, String method, String path, String fingerprint) {
        Instant now = Instant.now().truncatedTo(ChronoUnit.MICROS);
        for (int attempt = 0; attempt < 3; attempt++) {
            UUID id = UUID.randomUUID();
            int inserted = jdbc.update("""
                    INSERT INTO idempotency_keys (id, merchant_id, idempotency_key, request_method, request_path,
                                                  request_fingerprint, created_at, expires_at)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                    ON CONFLICT (merchant_id, idempotency_key) DO NOTHING
                    """, id, merchantId, key, method, path, fingerprint, Timestamp.from(now),
                    Timestamp.from(now.plus(keepFor)));
            if (inserted == 1) {
                return new Claimed(id);
            }
            List<Claim> existing = jdbc.query("""
                    SELECT response_status, response_body, request_fingerprint, expires_at < ? AS expired
                    FROM idempotency_keys WHERE merchant_id = ? AND idempotency_key = ?
                    """, (rs, n) -> rs.getBoolean("expired") ? null
                            : isDifferent(rs.getString("request_fingerprint"), fingerprint) ? new Reused()
                            : rs.getObject("response_status") == null ? new InProgress()
                            : new Stored(rs.getInt("response_status"), rs.getString("response_body")),
                    Timestamp.from(now), merchantId, key);
            if (existing.isEmpty()) {
                continue;
            }
            if (existing.get(0) != null) {
                return existing.get(0);
            }
            jdbc.update("DELETE FROM idempotency_keys WHERE merchant_id = ? AND idempotency_key = ? AND expires_at < ?",
                    merchantId, key, Timestamp.from(now));
        }
        return new InProgress();
    }

    private static boolean isDifferent(String saved, String fingerprint) {
        return saved != null && !saved.equals(fingerprint);
    }

    void complete(UUID id, int status, String body) {
        jdbc.update("UPDATE idempotency_keys SET response_status = ?, response_body = ? WHERE id = ?", status, body, id);
    }

    void release(UUID id) {
        jdbc.update("DELETE FROM idempotency_keys WHERE id = ?", id);
    }

    @Scheduled(fixedDelayString = "${transactionhub.idempotency.cleanup-interval:1h}")
    int deleteExpired() {
        int deleted = jdbc.update("DELETE FROM idempotency_keys WHERE expires_at < now()");
        if (deleted > 0) {
            log.info("Deleted {} expired idempotency keys", deleted);
        }
        return deleted;
    }
}
