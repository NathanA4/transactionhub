# ADR-0003: Opaque Session Tokens

- **Status:** Accepted
- **Date:** 2026-12-18

## Context

Dashboard users need to stay signed in. Signing out, or suspending a merchant, must cut off access immediately.

## Decision

Signing in returns a random 256-bit token. The database stores only its SHA-256 hash, the user, and an expiry. Each request sends the token in the `Authorization` header, and the engine looks it up.

Passwords are hashed with BCrypt. A failed sign-in gives the same answer, and does the same hashing work, whether or not the email exists.

## Alternatives Considered

- **JWTs.** They avoid a lookup, but stay valid until they expire. Revoking one needs a server-side deny list, which brings the lookup back. The engine is one service that already queries the database on each request, so the saving is small.
- **Session cookies from the engine.** They would need CSRF protection on every write and do not suit SDK clients.

## Consequences

- Revocation is immediate.
- Every authenticated request costs one indexed query. Redis can cache it if measurements show a need.
- Sign-in attempts are not rate limited, so password guessing is slowed only by the cost of BCrypt.
