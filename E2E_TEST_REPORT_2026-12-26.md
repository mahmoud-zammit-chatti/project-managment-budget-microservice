# Budget Service integration verification

Run date: 2026-12-26

## Current result

The fresh live rerun verified request intake, manager approval/rejection, final-spending submission/review, additional-funding approval/rejection, and allocation expiry across Expense, Decision, PostgreSQL, and Kafka. The first expiry attempt exposed a null correlation ID; Decision now generates one when publishing expiry, and the corrected rerun transitioned Expense to `EXPIRED`. All exercised service boundaries passed.

A force push has not been performed. The active branch is `expenseService`; `origin/main` has different/older history. Rewriting `main` remains a separate, destructive repository operation and requires a final review of the exact commits and target.

## Code changes verified

- Decision creates a correlation UUID when one is absent.
- Expense validates decimal precision after removing trailing zero scale and normalizes persisted allocation/final amounts to the database scale.
- Final-spending submission, approval, rejection, and resubmission carry submission IDs and update Expense state through Decision events.
- Additional-funding Decision events now include currency. Expense validates the outcome and applies an approved amount/deadline increase; a matching pending final submission is invalidated and cleared.
- Decision now generates a correlation ID when an allocation expiry event has no initiating request correlation ID. A contract regression checks that expiry events always include a textual correlation ID.
- Kafka contract fixture `integration-contracts/v1/decision-additional-funding-approved-v1.json` covers the added currency field.
- Test-only identity filters are gated by `e2e.test-auth.enabled=true` and accept only configured local bearer tokens.

## Automated checks

| Check | Result |
| --- | ---: |
| Expense full Maven suite | 31 tests, 0 failures, 0 errors, 6 gated skips |
| Expense API regression suite | 8 tests, 0 failures, 0 errors |
| Expense PostgreSQL and Kafka integration tests (gates enabled, isolated PostgreSQL) | 5 tests, 0 failures, 0 errors |
| Decision full Maven suite after expiry fix (isolated PostgreSQL) | 70 tests, 0 failures, 0 errors, 1 Kafka-gated skip |
| Decision Kafka integration test (gate enabled, isolated PostgreSQL) | 1 test, 0 failures, 0 errors |
| Decision wire contract test after adding additional-funding fixture | 4 tests, 0 failures, 0 errors |

## Live rerun evidence

Fresh services ran on ports 8083 (Expense) and 8082 (Decision), connected to isolated E2E PostgreSQL databases and the already-running Kafka broker. New consumer groups were used. Only test-auth bearer tokens were accepted by the enabled test filters.

- Unauthenticated protected endpoints returned HTTP 401.
- Expense request `284e3434-c4c5-4698-b1f0-456d235abc47` was created and consumed by Decision. Manager approval produced allocation `ab8b86a7-07bf-4744-8820-a13ebad4f0f7`; Expense reported `ALLOCATED`, 60 TND, and the same deadline.
- Synthetic upstream additional-funding request `66fe0aa7-1e64-43ab-83df-a2d498b3c3f3` was reviewed and approved. Decision returned 80 TND and deadline `2026-12-29T18:00:00Z`; Expense consumed the Kafka event and stored 80 TND with the new deadline.
- Synthetic additional-funding request `d9f1cf49-c706-4d2d-bb33-93432ef8300f` was rejected. Expense correctly retained 80 TND and the existing deadline.
- Earlier live runs in this session exercised initial request rejection, final-spending approval, final-spending rejection/resubmission/approval, plus budget/category CRUD and role checks. Those flows are documented in the session history; the fresh rerun specifically reconfirmed the core approval and new funding boundaries.
- Expiry first attempt: request `1b8eb5e7-099a-4e63-baba-d98b0357c877`, allocation `32cceda9-49c7-4b3c-a7fb-21b06589dfd9`. Decision expired it and published the event, but the event had `correlationId: null`; Expense correctly rejected it. This revealed the final boundary defect.
- Corrected expiry rerun: request `d71a42b2-94c9-4475-8ac9-faa1bd452fe6`, allocation `f373cf59-d695-4161-8c8f-58d88ddfd3e5`, deadline `2026-12-26T14:24:00Z`. Decision’s expiry event carried a generated correlation ID, and Expense transitioned to `EXPIRED` after the deadline.

## Test data and assumptions

- Employee: `33333333-3333-4333-8333-333333333333`
- Manager: `11111111-1111-4111-8111-111111111111`
- Project: `22222222-2222-4222-8222-222222222222`
- E2E category: `4ca75c7a-a4ab-493a-a04e-0a30589befd3`
- Local test tokens: `codex-e2e-employee-20261226` and `codex-e2e-manager-20261226`
- The upstream project-management and identity services are outside this checkout. Project, employee, manager, role, and assignment context were supplied by the gated local E2E identity filter.
- The additional-funding request is an upstream-shaped Kafka message synthesized for this integration test. The service-to-service response was emitted by Decision’s real outbox and consumed by Expense.
- AI classification was disabled for the live run; manager review used the Decision HTTP API.

## Database and infrastructure handling

The live core rerun used isolated databases `expense_service_e2e_20261226` and `decision_service_e2e_20261226` on the existing Expense and Decision Postgres containers. After testing, both isolated databases and the temporary `budget_e2e` roles were removed. Kafka and all existing containers/volumes were preserved. Earlier warm-up checks in this session may have created synthetic records in the normal service databases; no volume was deleted. Test credentials are deliberately omitted.

## Rerun commands

Expense gated persistence/Kafka tests:

```sh
RUN_KAFKA_TESTS=true RUN_POSTGRES_TESTS=true \
DB_TEST_URL=jdbc:postgresql://127.0.0.1:5433/expense_service_e2e_20261226 \
DB_TEST_USERNAME=budget_e2e DB_TEST_PASSWORD='<temporary test password>' \
mvn -Dtest=ExpensePostgresIntegrationTests,ExpenseKafkaIntegrationTests test
```

Decision Kafka integration test:

```sh
RUN_KAFKA_TESTS=true \
DB_TEST_URL=jdbc:postgresql://127.0.0.1:5435/decision_service_e2e_20261226 \
DB_TEST_USERNAME=budget_e2e DB_TEST_PASSWORD='<temporary test password>' \
mvn -Dtest=DecisionExpenseKafkaIntegrationTests test
```

Use unique Kafka consumer groups for every live rerun. Enable the local test-auth filter only on a local isolated test process.
