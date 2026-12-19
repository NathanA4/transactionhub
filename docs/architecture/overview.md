# System Architecture

TransactionHub is a sandbox payment processing platform. The payment engine handles requests, background workers take care of slower jobs and a gateway simulator plays the part of the banks.

## Components

| Component | Location | Responsibility |
| --- | --- | --- |
| Payment engine | `services/payment-engine` | Public REST API, payment state machine, idempotency, ledger, routing decisions, outbox writes |
| Workers | `services/workers` | Kafka consumers: webhook delivery, settlement, reconciliation, expirations |
| Gateway simulator | `services/gateway-simulator` | Simulated acquirers with configurable latency, declines, timeouts, and outages |
| Dashboard | `apps/dashboard` | Merchant dashboard, developer console, Engineering Lab, hosted checkout |
| Storefront | `apps/storefront` | Demo merchant shop that integrates through the JavaScript SDK |
| SDKs and CLI | `packages/*`, `cli` | Client libraries used by integrators and the storefront |

## Request Flow (payment confirmation)

```mermaid
sequenceDiagram
  participant C as Client / SDK
  participant API as Payment Engine
  participant DB as PostgreSQL
  participant GW as Gateway Simulator
  participant K as Kafka
  participant W as Workers

  C->>API: POST /v1/payment-intents/:id/confirm (Idempotency-Key)
  API->>DB: Claim idempotency key (unique constraint)
  API->>GW: Authorize via selected gateway
  GW-->>API: approved / declined / timeout
  API->>DB: One transaction: state transition, ledger entries, outbox event
  API-->>C: Payment intent (cached for replays)
  API->>K: Outbox relay publishes payment.succeeded
  K->>W: Consume (deduplicated by event id)
  W->>C: Signed webhook delivery
```

## Core Principles

- **Never charge twice.** If a request is sent again it returns the original result instead of taking another payment.
- **Keep the full history.** Ledger entries are never edited or deleted. Mistakes are fixed by adding a new entry and the books always balance.
- **Count money exactly.** Amounts are stored as whole numbers in the currency's smallest unit (like cents) so nothing is lost to rounding.
- **Check before trying again.** If a gateway doesn't answer we find out what happened to the payment before charging again.
- **Save first, then tell others.** A payment is saved before anyone is notified so a missed message never means a lost payment.

## Module Boundaries (payment engine)

Packages under `com.transactionhub.engine` are organized by business capability, not by technical layer: `payments`, `ledger`, `idempotency`, `routing`, `events`, `webhooks`, `merchants`, `developer`, `reconciliation`, `risk`. Each module exposes a narrow service interface, and no module reads another module's tables directly.

See [Design Decisions](../decisions.md) for the reasons behind how money and sign-in work.
