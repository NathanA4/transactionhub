# System Architecture

TransactionHub is a sandbox payment processing platform. It is a **modular monolith** (the payment engine) with **separately deployed background workers** and a **gateway simulator** that stands in for external acquiring banks.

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

1. **PostgreSQL is the source of truth.** Kafka carries notifications of committed facts. A consumer can always re-derive state from the database.
2. **Every financial effect is idempotent.** API requests are deduplicated by idempotency key, and events by event ID. Ledger postings carry a unique reference to the operation that caused them.
3. **The ledger is append-only.** Corrections are compensating entries, and every journal entry balances to zero.
4. **Money is integer minor units** (`long` cents plus an ISO 4217 currency). Floating point never touches an amount.
5. **Uncertain outcomes are resolved, not retried.** After a gateway timeout, the payment's status is queried before any further charge attempt.

## Module Boundaries (payment engine)

Packages under `com.transactionhub.engine` are organized by business capability, not by technical layer: `payments`, `ledger`, `idempotency`, `routing`, `events`, `webhooks`, `merchants`, `developer`, `reconciliation`, `risk`. Each module exposes a narrow service interface, and no module reads another module's tables directly.

See [ADR-0001](../adr/0001-modular-monolith.md) for why this is a monolith rather than microservices.
