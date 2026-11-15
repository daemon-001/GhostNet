---
inclusion: always
---

# GhostNet: Coding Standards

## Process rules

- One approved task at a time. Do not silently expand scope. Do not modify unrelated files.
- Every feature has documented acceptance criteria and tests. A task is not done until its tests ran.
- Never claim a test, lint, type check, or build passed unless the command was run in this session and its result is reported. Report the command and the outcome.
- Commit working milestones only. Keep diffs reviewable.
- Record assumptions and unresolved decisions in the spec or TDR, not only in chat.

## Kotlin

- Kotlin official style. Format and lint with the tool chosen in M0 (ktlint or spotless, decided there and recorded in the TDR).
- Coroutines and Flow. Inject dispatchers and the clock. No `GlobalScope`.
- Immutable data classes for domain models. Sealed types for states and errors.
- No `!!` in production code. No broad `catch (Throwable)` that hides failures. Cancellation exceptions must propagate.
- Public API of `:ghostnet-core` is explicit (`explicitApi()`), small, and documented.
- Android framework access sits behind small interfaces so logic runs in plain JVM tests.
- Logging goes through the redacting `GhostLog`. Never `Log.*` directly, never `println`.
- Parsing and crypto code has zero dependencies on UI or React Native.

## TypeScript / React Native

- `strict` TypeScript. No `any` without a comment explaining why.
- Presentation only. All domain state comes from native events through one store (Zustand, decided in the TDR).
- Components are small and typed. Accessibility labels on every interactive element. Respect font scaling.
- The native module has one typed wrapper file. Screens never call `NativeModules` directly.
- ESLint and Prettier config committed. Type check, lint, and tests run from `package.json` scripts.

## Tests

| Level | Tooling | Scope |
| --- | --- | --- |
| Kotlin unit | JUnit + kotlinx-coroutines-test | crypto envelope, packet parsing, routing, state machines, rate limits |
| Kotlin integration | AndroidX Test + Room in-memory/instrumented | DAOs, migrations, restart recovery |
| TS unit | Jest + React Native Testing Library | store reducers, bridge wrapper, screen states |
| Device | Manual protocol in `docs/testing.md` | radios, permissions, lifecycle, OEM behaviour |

- Routing and protocol logic are tested against a fake transport and fake clock, **and** device tests are still required for radio claims. A simulated test is never evidence that radios work.
- Test names describe behaviour. Negative tests (reject, expire, duplicate, malformed) are mandatory for packet handling.
- Device test records include model, Android version, transport, measured time, and actual result.

## Naming and layout

- Kotlin package root: `com.daemon.ghostnet` (assumption, see TDR-0001). Feature packages: `identity`, `pairing`, `peers`, `transport.ble`, `messaging`, `routing`, `storage`, `diagnostics`.
- Specs in `.kiro/specs/<kebab-name>/{requirements,design,tasks}.md`. Requirements use EARS phrasing and numbered IDs (`IDN-1`) so tests can reference them.
- Docs are plain, specific, and state limits. No marketing claims.

## Dependencies

Add a dependency only when a spec task needs it. Record name, version, license, and reason in the TDR. Pin versions. Prefer maintained, widely used libraries. No dependency may require a network service at runtime.

## Hooks (planned, after M0 is stable)

Bounded, non-destructive, documented in `.kiro/hooks/README.md`: TS format/lint/typecheck on save, Kotlin lint on save, proto regeneration check, secret scan before commit, spec-changed reminder. Hooks never run destructive commands or print secrets.
