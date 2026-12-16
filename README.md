# TransactionHub

Engineered for every transaction.

Distributed payment processing infrastructure featuring idempotent transactions, double-entry accounting, intelligent payment routing, and fault-tolerant event-driven architecture.

> Sandbox only. TransactionHub uses synthetic data and simulated funds. It does not process real money, collect real card data, or connect to banking networks.

## Key Features

- Payment intents with a formal state machine (authorize, capture, cancel, refund)
- Idempotency engine safe under concurrent retries
- Immutable double-entry ledger with invariant checks
- Gateway routing with health checks, circuit breakers, and safe failover
- Kafka event pipeline with transactional outbox and idempotent consumers
- Signed webhooks with retries and replay
- Automated reconciliation against simulated settlement reports
- Developer platform: REST API, JavaScript and Python SDKs, CLI
- Engineering Lab: live demonstrations of the backend's guarantees

## Technology Stack

| Layer | Technology |
| --- | --- |
| Frontend | Next.js, React, TypeScript, Tailwind CSS, shadcn/ui, Recharts |
| Backend | Java 21, Spring Boot, Spring Security, Spring Data JPA |
| Data | PostgreSQL, Flyway, Redis, Apache Kafka |
| Operations | Docker, GitHub Actions, Prometheus, Grafana, OpenTelemetry |
| Testing | JUnit, Mockito, Testcontainers, Playwright, k6 |

## Architecture

See [docs/architecture/overview.md](docs/architecture/overview.md).

## Local Setup

Requirements: JDK 21+, Node.js 24 LTS (20.9+), PostgreSQL 18.

Tests start their own PostgreSQL. To run the backend, create a `transactionhub` database and set the `POSTGRES_*` environment variables listed in [.env.example](.env.example).

```bash
# Backend
cd services
./mvnw verify
./mvnw -pl payment-engine spring-boot:run   # http://localhost:8080/actuator/health

# Dashboard
npm install
npm run dev                                 # http://localhost:3000
```

## Links

- Live demo: not deployed yet
- API documentation: not published yet
