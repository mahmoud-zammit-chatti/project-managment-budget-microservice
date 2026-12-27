### Local infrastructure

From the project root (`Budget_Service`), run `docker compose up -d` to start PostgreSQL and a single Kafka KRaft broker. Stop them with `docker compose down`; their named volumes preserve data. `docker compose down -v` deletes that data.

PostgreSQL is available on `localhost:5434` as database `decision_service_db` by default; set `DECISION_DB_HOST_PORT` to use another free host port. Set `DECISION_DB_USERNAME` and `DECISION_DB_PASSWORD` in the root `.env` file for Compose; PostgreSQL initializes these values only for an empty data volume. These credentials are for local development only. Application settings are listed in this module's `.env.example`; Spring Boot does not load that file automatically. Decision listens on port `8082` by default.

Kafka clients on the host use `localhost:9092`; clients on the Compose network use `kafka:19092`. Kafka uses plaintext without authentication; expose it only on a trusted network.

This infrastructure does not configure or start the application.

### Database layer

From the `decision-service` directory, run `mvn test` with PostgreSQL running to apply Flyway migrations and run the database integration tests. Tests use the separate `decision_service_test` database (`DB_TEST_URL`, `DB_TEST_USERNAME`, and `DB_TEST_PASSWORD`); a fresh Compose volume creates it through the initialization script. The application uses `DB_URL`, `DECISION_DB_USERNAME`, and `DECISION_DB_PASSWORD` for its own database. Hibernate validates the migrated schema rather than creating it.

Amounts use `numeric(19,4)`, with validation against the budget currency's fraction digits; amounts with more than four fractional digits are not supported. Database constraints protect individual records. `BudgetService` enforces project assignment and prevents a budget total from falling below its category limits under a budget row lock. `CategoryService` serializes limit changes through the parent budget row and prevents category limits from exceeding the project total or dropping below committed spending and active reservations.

### Budget service layer

`BudgetService` supports create, get-by-ID, get-by-project, list-for-assigned-projects, update, and delete. HTTP routes are `POST/GET /api/v1/budgets`, `GET/PUT/DELETE /api/v1/budgets/{budgetId}`, and `GET /api/v1/projects/{projectId}/budget`. Each project can have one budget. Project ID and currency are fixed after creation; an update changes only the positive total and cannot lower it below the sum of category limits. A budget can be hard-deleted only when it has no categories or review records. Reads and writes require a project-assigned project manager or administrator.

Interactive API documentation is available at `/swagger-ui.html`; the generated OpenAPI JSON is at `/v3/api-docs`.

For local exercises, requests supply identity in `X-Actor-Id`, `X-Actor-Role` (`PROJECT_MANAGER`, `ADMINISTRATOR`, or `EMPLOYEE`), and comma-separated `X-Assigned-Project-Ids` headers; `X-Correlation-Id` is optional. These caller-supplied headers are test scaffolding only, not production authentication or authorization.

Budget operations write versioned JSON audit events to the shared `outbox_events` table in the same PostgreSQL transaction as the operation. The outbox publisher sends them to Kafka topic `audit.events.v1`; budget entity events use the budget UUID as the Kafka key, and budget-list events use the actor UUID. Headers include `event-type` and `content-type`. Event types and actions include `audit.entity-action.v1`, `BUDGET_CREATED`, `BUDGET_READ`, `BUDGET_LISTED`, `BUDGET_UPDATED`, and `BUDGET_DELETED`. Delivery is at-least-once, so Audit Service should deduplicate by `eventId`; if Kafka is unavailable, outbox rows remain pending and are retried without blocking budget operations. Configure `KAFKA_BOOTSTRAP_SERVERS`, `AUDIT_KAFKA_TOPIC`, and the `AUDIT_KAFKA_*` publisher settings. The Audit Service is a separate application and consumes the topic independently.

Category operations also enqueue the same versioned audit format transactionally. Category entity events use the category UUID as the Kafka key; category-list events use the budget UUID. Actions include `CATEGORY_CREATED`, `CATEGORY_READ`, `CATEGORY_LISTED`, `CATEGORY_UPDATED`, `CATEGORY_ARCHIVED`, and `CATEGORY_REACTIVATED`.

### Category service layer

Routes are `POST/GET /api/v1/budgets/{budgetId}/categories`, `GET/PUT /api/v1/categories/{categoryId}`, and `POST /api/v1/categories/{categoryId}/archive` and `/reactivate`. All require an assigned project manager or administrator, using the same local-only identity headers as budget routes. Categories have unique names within a budget, including archived categories; deletion is intentionally unavailable so history and names remain reserved.

Creating or increasing a category limit consumes unassigned project budget. A category limit cannot be lowered below active allocation reservations plus finalized spending. Archiving is allowed only after category-linked reviews and allocations are resolved; it preserves finalized spending as the archived limit and returns the unused amount to the project's unassigned budget. Reactivation requires a positive `newAvailableAmount`; that amount is added to historical finalized spending to form the new category limit. Currency precision follows the budget currency.

### Expense submission intake

Decision Service consumes initial submissions from `expense.request.submitted.v1` using consumer group `decision-service`. The Kafka record key must be the original Expense request UUID (the event's `requestId`); this key is retained throughout the workflow to preserve per-request ordering within a topic. Payloads are versioned JSON; the required version 1 body is:

```json
{
  "eventId": "8b7b9312-1c70-4d85-8ce0-f49725e5a56e",
  "eventType": "expense.request.submitted.v1",
  "eventVersion": 1,
  "requestId": "e2052f05-60df-4ae3-83ae-89f899a3dc91",
  "employeeId": "a17e1c91-420e-42e5-bf6c-bbdeedc31f1e",
  "projectId": "7ec7dc71-50e7-437e-9f2a-0b2ca2e8c1f1",
  "title": "Design-tool subscription",
  "reason": "Annual team licence",
  "amount": 400.00,
  "correlationId": "22222222-2222-4222-8222-222222222222",
  "occurredAt": "2026-12-25T18:36:00Z"
}
```

There is deliberately no `budgetId` or request currency in this contract: Expense sends the external `projectId`, Decision Service resolves that project's single budget, and the budget's currency determines amount precision. The submitted title and reason are persisted on the local review so managers can inspect the request; they are not copied into the audit record. A valid project budget creates a temporary category-unassigned `INITIAL_SUBMISSION` review; the final approval/rejection is not sent until a manager decision. If no budget exists, Decision Service stores the processed request marker and atomically writes a `REJECTED` outcome (`NO_PROJECT_BUDGET`) plus audit record.

Incoming `eventId` values are recorded in `inbox_events`; `processed_requests` permanently deduplicates the business `requestId`, even after temporary review cleanup. A duplicate event is acknowledged without repeating effects; a new event ID for an already processed request is recorded in the inbox and otherwise ignored. Review creation, the processed marker, audit outbox event, and (for missing budgets) the rejection outbox event commit together.

Expense outcomes are published from the shared transactional outbox to `expense.decisions.v1`. The missing-budget outcome uses event type `expense.request.rejected.v1`; its JSON includes `eventId`, `eventType`, `eventVersion`, `requestId`, `employeeId`, `projectId`, `outcome`, `reasonCode`, `reason`, `correlationId`, and `occurredAt`. The Kafka key is `requestId`; headers are `event-type` and `content-type: application/json`. Audit events remain independently routed to `audit.events.v1`; both outbox dispatchers select only their own event type.

Technical consumer failures are retried three times after the initial attempt with exponential delays of 1, 2, and 4 seconds, then sent to `expense.request.submitted.v1.dlq` for manual investigation/replay. The DLT must have at least as many partitions as the submission topic. Configure `EXPENSE_SUBMISSION_TOPIC`, `EXPENSE_SUBMISSION_DLT_TOPIC`, `EXPENSE_DECISION_TOPIC`, `EXPENSE_SUBMISSION_CONSUMER_GROUP`, `EXPENSE_SUBMISSION_CONSUMER_ENABLED`, `EXPENSE_DECISION_PUBLISHER_ENABLED`, and the `EXPENSE_OUTBOX_*` settings. Kafka events continue to be keyed by original request ID; this preserves order only within an individual topic.

### Manager review and initial decisions

Pending initial submissions are available through `GET /api/v1/reviews` and `GET /api/v1/reviews/{reviewId}`. The response includes the expense title and employee-provided reason, request/employee/project IDs, requested amount and budget currency, and an optional AI suggestion. These routes require the same project-assigned manager/admin test headers described above.

The initial-submission intake asks the AI Service for an advisory category recommendation over active categories in the project's budget. A valid suggestion is stored with confidence, model version, and explanation for manager visibility; it never chooses the category or approves the request automatically. An AI outage or invalid/out-of-set response leaves the review pending without a suggestion.

Approve with `POST /api/v1/reviews/{reviewId}/approve` and JSON `{"categoryId":"<active category UUID>","deadline":"<future ISO-8601 timestamp>"}`. Approval is always for the full requested amount. The manager must be assigned to the project, cannot be the requesting employee, and the chosen category must belong to the review's budget; both the category and overall budget must have enough available balance. Budget and category row locks serialize competing approvals. In one database transaction, Decision Service subtracts the approved amount from both balances, creates the allocation, removes the temporary review, retains the processed request marker, writes an `expense.request.approved.v1` outcome, and enqueues audit records for `EXPENSE_REVIEW_APPROVED` and `ALLOCATION_CREATED`.

Reject with `POST /api/v1/reviews/{reviewId}/reject` and JSON `{"reason":"<required explanation>"}`. The manager must be assigned and cannot be the requesting employee. The required reason is trimmed and limited to 2000 characters. Rejection publishes `expense.request.rejected.v1` with reason code `MANAGER_REJECTED`; Expense persists the explanation as `rejectionReason` and returns it in the employee expense response. Decision enqueues `EXPENSE_REVIEW_REJECTED` audit and removes the temporary review in the same transaction.

Approved/rejected outcomes both go to `expense.decisions.v1`, keyed by the original Expense request UUID (`requestId`), with `event-type` and JSON content-type headers. Outcome payloads share the version-1 fields `eventId`, `eventType`, `eventVersion`, `requestId`, `employeeId`, `projectId`, `outcome`, `reasonCode`, `reason`, `categoryId`, `approvedAmount`, `deadline`, `correlationId`, and `occurredAt`; fields not relevant to the outcome are null. Audit events use their separate `audit.events.v1` route and the entity UUID as the Kafka key. Outbox writes commit atomically with the decision/allocation; Kafka publishing is asynchronous and at-least-once.

Decision Service’s outbound AI boundary is gRPC, defined in `src/main/proto/ai_service.proto` and implemented by `AiCategoryClient` / `GrpcAiCategoryClient`. The request contains the expense request/project/budget IDs, title/reason, and permitted budget categories; the response carries a suggested category, confidence, model version, and explanation. Configure `AI_GRPC_HOST`, `AI_GRPC_PORT`, `AI_GRPC_PLAINTEXT`, and `AI_GRPC_TIMEOUT_MS`. The AI application and its LLM prompting are outside this Decision Service module.

### Allocation lifecycle

Expense Service sends allocation lifecycle inputs to `expense.allocation-events.v1`, keyed by the original expense `requestId`. Version-1 spending updates use event type `expense.allocation.spending-updated.v1` and fields `eventId`, `eventType`, `eventVersion`, `requestId`, `allocationId`, `employeeId`, `amountSpent`, `correlationId`, and `occurredAt`. Each update is the employee's latest total, so a correction may lower it; it must remain between zero and the approved allocation and follow the budget currency precision. A distinct event ID with an unchanged amount is acknowledged without an audit change; duplicate event IDs are ignored.

Final amount submissions use event type `expense.allocation.final-amount-submitted.v1` and fields `eventId`, `eventType`, `eventVersion`, original `requestId`, a fresh unique `submissionId`, `allocationId`, `employeeId`, `finalAmount`, `correlationId`, and `occurredAt`. Use a new `submissionId` for a corrected submission after rejection. A final amount may be submitted before or after expiry, must be between zero and the approved amount, and only one may await manager review per allocation. During the pending review the existing amount and reservation remain; a manager must approve before any unspent balance is released.

The deadline worker polls every `ALLOCATION_DEADLINE_POLL_INTERVAL_MS` (default 30 seconds). At expiry, an allocation with no final amount pending becomes `AWAITING_FINAL_AMOUNT`; Decision Service writes an `expense.allocation.expired.v1` prompt event and an `ALLOCATION_EXPIRED` audit event atomically. A final amount already awaiting manager approval suppresses a redundant prompt. An unsubmitted final amount leaves the full approved amount reserved. While additional funding is pending, the allocation remains `AWAITING_MANAGER_REVIEW`, but expiry still emits one prompt unless a final amount is already awaiting review; `expiry_notified_at` prevents duplicate prompts. Configure `EXPENSE_ALLOCATION_TOPIC`, `EXPENSE_ALLOCATION_DLT_TOPIC`, `EXPENSE_ALLOCATION_CONSUMER_GROUP`, `EXPENSE_ALLOCATION_CONSUMER_ENABLED`, and `ALLOCATION_DEADLINE_ENABLED` for local tests. Allocation-event processing retries three times with increasing delays before forwarding technical failures to `expense.allocation-events.v1.dlq`.

Managers list final-amount reviews at `GET /api/v1/reviews/final-spending` and fetch one at `GET /api/v1/reviews/final-spending/{reviewId}`. Approve with `POST /api/v1/reviews/{reviewId}/approve-final-spending`; reject with `POST /api/v1/reviews/{reviewId}/reject-final-spending` and JSON `{"reason":"<required explanation>"}`. Assigned project managers/admins may decide, but cannot approve their own allocation. Approval before the deadline sets `CLOSED`; approval at/after the deadline keeps `EXPIRED` and records completion. In either case, final spending remains consumed and the residual is returned to both the category and overall budget balance. A rejected final amount requires a reason and returns the allocation to `ACTIVE` before expiry or `AWAITING_FINAL_AMOUNT` after expiry so the employee can submit a corrected amount.

Expiry prompts, rejected spending-update outcomes, and final-amount approval/rejection outcomes are written to the same transactional outbox and published to `expense.decisions.v1`, keyed by original `requestId`. Their event types are `expense.allocation.expired.v1`, `expense.allocation.spending-update.rejected.v1`, `expense.allocation.final-amount.approved.v1`, and `expense.allocation.final-amount.rejected.v1`; lifecycle payloads carry `allocationId`, `employeeId`, `projectId`, approved/current/final/released amounts where applicable, status, deadline, correlation ID, and occurrence time. Allocation spending changes and every lifecycle transition also enqueue Audit Service events on `audit.events.v1`, keyed by allocation ID. A database-generated outbox sequence preserves publication order across event types for each aggregate; later events wait while an earlier event for that aggregate is pending.

### Additional funding

Expense Service submits an increase to `expense.allocation-events.v1`, keyed by the original allocation `requestId`, with event type `expense.allocation.additional-funding-requested.v1`. The version-1 JSON fields are `eventId`, `eventType`, `eventVersion`, `requestId`, unique `fundingRequestId`, `allocationId`, `employeeId`, positive `additionalAmount`, `correlationId`, and `occurredAt`. The request must have been submitted before the allocation deadline; an event delivered after expiry is accepted only when its `occurredAt` precedes that deadline. Inbox event IDs and processed funding request IDs are both deduplicated, and only one increase may be pending per allocation.

Managers list reviews at `GET /api/v1/reviews/additional-funding`, fetch one at `GET /api/v1/reviews/additional-funding/{reviewId}`, and decide through `POST /api/v1/reviews/additional-funding/{reviewId}/approve` or `/reject`. Approval JSON is `{"deadline":"<new future ISO-8601 timestamp>"}`; the manager chooses a new deadline later than both now and the current deadline. Approval is all-or-nothing and succeeds only if the category has enough capacity. It increases the existing allocation amount and returns it to `ACTIVE`. If a final amount had already been submitted, that temporary final review is removed; the approval outcome includes its `invalidatedFinalSubmissionId`, and the employee must submit a fresh final amount after the extended deadline. A final amount cannot be approved while an increase remains undecided. Rejection JSON is `{"reason":"<required explanation>"}`; the allocation resumes its pre-deadline flow or, after expiry, its final-amount flow.

Approval and rejection outcomes use `expense.allocation.additional-funding.approved.v1` and `expense.allocation.additional-funding.rejected.v1`, respectively, and are published to `expense.decisions.v1` using the original `requestId` as Kafka key. Their payload carries the funding request and allocation IDs, employee/project IDs, increase amount, resulting approved amount, status, deadline, outcome/reason, correlation ID, and occurrence time. Audit records for submission, decision, capacity/lifecycle changes, and invalidated final reviews are enqueued transactionally to `audit.events.v1`, keyed by the affected entity ID.

### Reliability and manual recovery

Both outbox publishers keep failed records in PostgreSQL and retry indefinitely rather than dropping audit or Expense outcomes. Retry delay starts at 1 second, doubles after each failure, and is capped at 60 seconds; override with `AUDIT_OUTBOX_RETRY_INITIAL_DELAY_MS`, `AUDIT_OUTBOX_RETRY_MAX_DELAY_MS`, `EXPENSE_OUTBOX_RETRY_INITIAL_DELAY_MS`, and `EXPENSE_OUTBOX_RETRY_MAX_DELAY_MS`. Each record retains `attempts`, `last_attempt_at`, `next_attempt_at`, and `last_error`. A failed predecessor blocks later records for its aggregate, while independent aggregates continue publishing. A broker acknowledgement timeout can result in a duplicate delivery, so downstream consumers should deduplicate using the event ID.

Inbound technical failures are sent to the configured dead-letter topic after the initial attempt plus three retries. Inspect a dead-letter topic using Kafka UI or, from the project root:

```bash
docker compose exec kafka /opt/kafka/bin/kafka-console-consumer.sh \\
  --bootstrap-server kafka:19092 \\
  --topic expense.request.submitted.v1.dlq \\
  --from-beginning --property print.key=true --property print.headers=true
```

The allocation-event DLT is `expense.allocation-events.v1.dlq`. After fixing the cause, manually replay the original key and JSON value to the corresponding source topic (do not publish the DLT wrapper or exception headers):

```bash
docker compose exec -it kafka /opt/kafka/bin/kafka-console-producer.sh \\
  --bootstrap-server kafka:19092 \\
  --topic expense.request.submitted.v1 \\
  --property parse.key=true --property key.separator=:
```

At the producer prompt, enter one line in the form `<original-request-uuid>:<original-json-payload>`. For allocation events, use topic `expense.allocation-events.v1`; keep the same request ID key. Preserve the event ID when replaying an unchanged event: the inbox makes a previously committed event a no-op, while an event whose transaction rolled back can be processed again. Verify the resulting review/outbox state before replaying another copy. Pending outbox rows can be monitored from PostgreSQL with:

```sql
SELECT event_type, COUNT(*) AS pending, MAX(attempts) AS max_attempts,
       MIN(created_at) AS oldest_created_at
FROM outbox_events
WHERE published_at IS NULL
GROUP BY event_type
ORDER BY oldest_created_at;
```

This module still uses local test identity headers; production authentication requires a trusted identity provider and token contract that are not included here.