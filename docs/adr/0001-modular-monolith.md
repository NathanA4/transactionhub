# ADR-0001: Modular Monolith with Separate Workers

- **Status:** Accepted
- **Date:** 2026-12-14

## Context

A payment platform has several capabilities: payments, ledger, idempotency, routing, events, webhooks, and reconciliation. The most important guarantees (a state transition, its ledger postings, and its outbound event are all recorded together or not at all) depend on atomic writes across those capabilities.

## Decision

Build the synchronous API as one deployable Spring Boot application, with internal module boundaries enforced by package structure. Run asynchronous work (webhook delivery, settlement, reconciliation) in a separately deployable worker process that consumes Kafka. Run the gateway simulator as its own process, because it models an external system reached over the network.

## Alternatives Considered

- **Microservices per capability.** Rejected for now. Splitting the payment and ledger services would replace one local ACID transaction with a distributed saga. That adds failure modes without a scaling need that justifies them.
- **Single process including workers.** Rejected. Webhook retries and reconciliation jobs have different load profiles, and they should not compete with API latency or fail together with the API.

## Consequences

- One database transaction can cover the state change, ledger entries, and outbox row.
- Module boundaries depend on discipline and review instead of network isolation. Packages expose service interfaces only.
- A module can be extracted later if its scaling needs genuinely diverge, because its events already travel through Kafka.
