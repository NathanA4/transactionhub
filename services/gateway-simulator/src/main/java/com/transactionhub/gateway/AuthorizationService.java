package com.transactionhub.gateway;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.regex.Pattern;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

/**
 * Decides each authorization from its test card and remembers it by the caller's reference. Kept in memory,
 * because the simulator holds nothing worth keeping across restarts.
 */
@Service
public class AuthorizationService {

    /** 12 to 19 digits, optionally split by spaces or dashes, the shape of a real card number. */
    private static final Pattern CARD_NUMBER = Pattern.compile("^\\d(?:[ -]?\\d){11,18}$");

    private final ConcurrentMap<String, Authorization> byReference = new ConcurrentHashMap<>();
    private final SimulatorProperties properties;

    AuthorizationService(SimulatorProperties properties) {
        this.properties = properties;
    }

    public record Result(Authorization authorization, boolean created) {}

    /**
     * Sending the same reference again returns the first answer instead of authorizing twice, which is how a
     * caller safely retries after a timeout. Reusing a reference for a different payment is refused.
     */
    public Result authorize(String reference, long amount, String currency, String cardToken) {
        if (CARD_NUMBER.matcher(cardToken).matches()) {
            throw new SimulatorException(HttpStatus.BAD_REQUEST, "real_card_number",
                    "This simulator never accepts card numbers. Use a test card token such as tok_visa.");
        }
        TestCard card = TestCard.fromToken(cardToken).orElseThrow(() -> new SimulatorException(
                HttpStatus.BAD_REQUEST, "unknown_test_card", "Unknown test card token: " + cardToken));

        Authorization fresh = new Authorization("auth_" + UUID.randomUUID(), reference, amount, currency, cardToken,
                card.approves() ? Authorization.Status.APPROVED : Authorization.Status.DECLINED, card.declineCode(),
                Instant.now().truncatedTo(ChronoUnit.MILLIS));
        Authorization existing = byReference.putIfAbsent(reference, fresh);
        if (existing != null) {
            if (!existing.sameRequestAs(amount, currency, cardToken)) {
                throw new SimulatorException(HttpStatus.CONFLICT, "reference_reused",
                        "This reference was already used for a different authorization");
            }
            return new Result(existing, false);
        }
        // The decision is already recorded, so a caller that gives up waiting can still look it up.
        pause(delayFor(card));
        return new Result(fresh, true);
    }

    public Optional<Authorization> find(String reference) {
        return Optional.ofNullable(byReference.get(reference));
    }

    private Duration delayFor(TestCard card) {
        return switch (card.speed()) {
            case NORMAL -> properties.processingDelay();
            case SLOW -> properties.slowDelay();
            case TIMEOUT -> properties.timeoutDelay();
        };
    }

    private static void pause(Duration delay) {
        try {
            Thread.sleep(delay);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        }
    }
}
