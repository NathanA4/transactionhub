# TransactionHub Development Roadmap

Persistent checkpoint for the 45-day build. Each session starts by reading this file, and each day ends by updating it.

## Current Status

- **Current day:** 2 (Database)
- **Last checkpoint:** 2026-12-15. Merchant and user tables, entities, and constraint tests in place.
- **Next action:** Day 2. Money type (integer minor units plus currency). Then Docker Compose (PostgreSQL, Redis, Kafka) once Docker is installed.
- **Blockers:** Docker is not installed on the development machine. It is needed for Day 2 (Compose) and for Testcontainers. Local Node.js is 18.18 (end-of-life). The dashboard needs Node 20.9+, and the project pins 24 LTS in `.nvmrc`.

## Priority Order (if the timeline slips)

1. Payment processing engine
2. Idempotency and concurrency
3. Double-entry ledger
4. Event-driven architecture
5. Payment routing
6. Developer API
7. Hosted checkout
8. Engineering Lab
9. Automated testing
10. Public deployment

## Schedule

Legend: `[x]` done and verified · `[~]` in progress · `[ ]` not started

### Week 1: Foundation and Core Architecture
- [x] Day 1: Repository, architecture, project structure, backend and frontend scaffolding
- [~] Day 2: PostgreSQL, Docker, database models, migrations
- [ ] Day 3: Authentication, merchant accounts, authorization, permissions
- [ ] Day 4: Payment intent models, initial REST endpoints
- [ ] Day 5: Payment state machine, transaction validation
- [ ] Day 6: Simulated gateway, authorization flow
- [ ] Day 7: Integration tests, refactoring, architecture review

### Week 2: Financial Infrastructure
- [ ] Day 8: Idempotency key storage, request fingerprinting
- [ ] Day 9: Concurrent request handling, duplicate payment protection
- [ ] Day 10: Double-entry ledger design
- [ ] Day 11: Debit and credit journal entries
- [ ] Day 12: Merchant balances, pending balances, fees
- [ ] Day 13: Full and partial refunds
- [ ] Day 14: Financial invariant and concurrency testing

### Week 3: Distributed Systems
- [ ] Day 15: Kafka infrastructure, event definitions
- [ ] Day 16: Event producers and consumers
- [ ] Day 17: Transactional outbox
- [ ] Day 18: Consumer idempotency, deduplication
- [ ] Day 19: Retries, dead-letter queues
- [ ] Day 20: Event replay, failure recovery
- [ ] Day 21: Event processing integration tests

### Week 4: Routing and Developer Infrastructure
- [ ] Day 22: Multiple simulated gateways
- [ ] Day 23: Routing engine
- [ ] Day 24: Circuit breakers, health checks, gateway monitoring
- [ ] Day 25: Webhook delivery infrastructure
- [ ] Day 26: Webhook signatures, retries, delivery history
- [ ] Day 27: API key management, interactive API docs
- [ ] Day 28: JavaScript and Python SDKs, CLI, integration examples

### Week 5: Product
- [ ] Day 29: Application layout and navigation
- [ ] Day 30: Merchant dashboard, analytics
- [ ] Day 31: Transaction explorer, refund interface
- [ ] Day 32: Ledger and routing dashboards
- [ ] Day 33: Developer console, API playground
- [ ] Day 34: Hosted checkout, demo storefront
- [ ] Day 35: Real-time updates, responsiveness, accessibility

### Week 6: Advanced Infrastructure and Reliability
- [ ] Day 36: Reconciliation engine
- [ ] Day 37: Reconciliation dashboard, risk engine
- [ ] Day 38: Idempotency and Concurrency Labs
- [ ] Day 39: Gateway Failure and Event Processing Labs
- [ ] Day 40: Ledger, Recovery, Reconciliation Labs
- [ ] Day 41: Monitoring, observability, tracing
- [ ] Day 42: Security review, test hardening, benchmarks

### Release
- [ ] Day 43: Cloud deployment, CI/CD (paid infrastructure needs owner approval)
- [ ] Day 44: Optimization, bug fixes, demo preparation, UI polish
- [ ] Day 45: Final testing, documentation, diagrams, release

## Daily Log

### Day 1 (2026-12-14)
- Initialized the monorepo and directory structure
- Wrote initial architecture overview and ADR-0001 (modular monolith)
- Created the GitHub repository and pushed the first commit
- Scaffolded the payment engine: Spring Boot 4.2.0, Java 21 target, Maven wrapper, actuator health probes
- Added the request ID filter (correlation ID, log-injection safe) and a consistent API error envelope (12 tests passing)
- Scaffolded the dashboard: Next.js 16.5, React 19.3, Tailwind 4.3, with design tokens, logo mark, and home page. Lint, typecheck, and build pass
- Added GitHub Actions CI (backend verify, dashboard lint/typecheck/build)

### Day 2 (2026-12-15)
- Configured Spring Data JPA, Flyway, and the PostgreSQL driver. Flyway owns the schema; Hibernate only validates it
- Added the first migration: a currency reference table with minor-unit digits
- Added database tests that run on embedded PostgreSQL 18.7, because Docker is not installed. Planned move to Testcontainers once it is (16 tests passing)
- Added merchants and users. The database enforces unique case-insensitive emails, valid roles and statuses, and that every user belongs to a real merchant. User lookups by ID or list are scoped to a merchant (27 tests passing)

## Architectural Decisions

| ADR | Decision | Status |
| --- | --- | --- |
| [0001](docs/adr/0001-modular-monolith.md) | Modular monolith with separate background workers | Accepted |

## Development Environment Notes

- `JAVA_HOME` points to JDK 23 and Maven builds with `--release 21`. The `java` on PATH is Java 8, so use `mvn`, not raw `java`.
- No Docker and no GitHub CLI are installed. Git pushes over HTTPS with stored credentials.
- Day 1 frontend verification used a portable Node 24 from a temporary directory. Install Node 24 LTS for regular development.
