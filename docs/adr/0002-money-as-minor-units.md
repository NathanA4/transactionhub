# ADR-0002: Money as Integer Minor Units

- **Status:** Accepted
- **Date:** 2026-12-16

## Context

Every payment, fee, refund, and ledger entry carries an amount. Binary floating point cannot represent most decimal fractions exactly (`0.1 + 0.2 != 0.3`), so repeated arithmetic drifts and ledger entries stop balancing.

## Decision

Represent money as a `long` count of minor units plus a currency, in the `Money` type. Each currency defines its number of decimal digits: 2 for CAD, 0 for JPY.

`Money` refuses to guess. Mixing currencies, overflowing, or converting an amount finer than the minor unit throws an exception.

## Alternatives Considered

- **`BigDecimal` everywhere.** Exact, but the scale is part of equality (`1.0` is not equal to `1.00`), and each call site must choose a scale and rounding mode. It is used only at the edges, for conversion and display.
- **A currency library such as JavaMoney.** Covers far more than is needed here, including formatting and exchange rates.

## Consequences

- Amounts map directly to `BIGINT` columns, and addition is exact.
- Percentage fees will not always divide evenly, so fee code must choose its rounding explicitly.
- Supported currencies exist both in the `CurrencyCode` enum and the `currencies` table. A test fails if they differ.
