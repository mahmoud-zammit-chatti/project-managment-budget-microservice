# Budget Decision Platform Architecture

**Status:** Agreed integration design. Production authentication and external Audit/AI implementations remain outside this repository.

## 1. Purpose

This project demonstrates a realistic microservice workflow for employee expense requests and project-budget decisions. Its priorities are clear service ownership, REST and gRPC communication, Kafka-based asynchronous processing, reliable message delivery, and observability. Detailed accounting logic is intentionally limited.

## 2. High-level architecture

```mermaid
flowchart LR
    Employee[Employee] -->|HTTPS / REST| Expense[Expense Service]
    Manager[Project Manager] -->|HTTPS / REST| Decision[Decision Service]

    Expense --> ExpenseDB[(Expense DB)]
    Decision --> DecisionDB[(Decision DB)]
    Expense -->|Versioned business events| Kafka[(Kafka)]
    Kafka --> Decision
    Decision -->|Outcomes and lifecycle events| Kafka
    Kafka --> Expense
    Expense -->|Audit events| Kafka
    Decision -->|Audit events| Kafka
    Kafka --> Audit[Audit Service]

    Decision -->|Durable, retry-safe gRPC| AI[AI Service]
    AI -->|Category suggestion| Decision
```

Each service owns its database. Kafka carries business events between Expense and Decision and audit events to Audit Service; Decision uses gRPC for AI classification.

## 3. Service boundaries

### Service entry points and identity

Employees call Expense Service directly; managers call Decision Service directly. Each service enforces its own authorization and ownership rules. The production identity provider and trusted token contract are not supplied in this repository; local identity headers are development scaffolding only.

### Expense Service

Expense Service is the employee-facing workflow owner. It does not own budgets, categories, allocations, or approval rules.

It owns:

- Expense request fields: request ID, project ID, employee ID, title, reason, amount, currency, and timestamps.
- The employee-visible request state.
- Idempotency information for duplicate REST submissions.
- Its outbox and processed-event inbox records.

Request states include:

```text
PENDING_DECISION → APPROVED → ALLOCATED → IN_PROGRESS
PENDING_DECISION → REJECTED
IN_PROGRESS → PENDING_FINAL_REVIEW → FINALIZED | FINAL_AMOUNT_REJECTED
FINAL_AMOUNT_REJECTED → IN_PROGRESS | PENDING_FINAL_REVIEW → FINALIZED | FINAL_AMOUNT_REJECTED
ALLOCATED | IN_PROGRESS | FINAL_AMOUNT_REJECTED → EXPIRED
```

`PENDING_DECISION` means the request has been accepted by Expense Service but a final Decision Service outcome has not been consumed yet.

Employee REST operations are exposed under `/api/expenses`:

```text
POST  /api/expenses
GET   /api/expenses/{requestId}
GET   /api/expenses
PATCH /api/expenses/{requestId}/spending
POST  /api/expenses/{requestId}/finalize
```

On submission, Expense Service writes the request and its outbox record in one local database transaction. An outbox publisher sends the submission event to Kafka; the response includes the request ID and `PENDING_DECISION` status.

### Decision Service

Decision Service is the financial and managerial authority. It owns the budget decision, not the employee request form itself.

It owns:

- Budgets and categories.
- Category limits and the calculation of remaining capacity.
- A local decision/review record for each incoming expense request.
- Manager approval/rejection records.
- Allocation records created after approval.
- Its outbox and processed-event inbox records.

The allocation is created in the same local database transaction that records approval and checks category capacity. This prevents concurrent approvals from exceeding a category limit.

Decision Service exposes manager APIs for budgets, categories, pending reviews, approval/rejection, allocation spending review, and additional funding. It consumes employee submissions from Kafka and persists classification work before dispatching it to AI. The manager's REST action is the approval/rejection command; Kafka does not replace the manager-facing API.

### AI Service

AI Service has one narrow responsibility: recommend the most likely budget category from the submitted title/reason and the categories permitted by the target budget.

It exposes an internal gRPC operation conceptually like:

```proto
rpc ClassifyExpense(ClassifyExpenseRequest)
    returns (ClassifyExpenseResponse);
```

The response includes a suggested category ID, confidence, model/version identifier, and optional short explanation.

AI Service is not allowed to:

- approve or reject an expense;
- write budget, category, allocation, or expense-request records;
- override manager decisions.

Decision Service validates every suggested category against its own database. A suggestion never authorizes approval; confidence thresholds and manual-category policy are configurable product decisions.

### Audit Service

Audit Service consumes versioned Kafka audit events from Expense and Decision Service. Both services persist audit work in their own outboxes and publish asynchronously, so an Audit Service outage does not block business transactions. Technical diagnostics remain in structured application logs and traces.

## 4. Communication contracts

| From | To | Transport | Purpose |
|---|---|---|---|
| Employee | Expense Service | HTTPS/REST | Submit and query expense requests and spending. |
| Manager/Admin | Decision Service | HTTPS/REST | Manage budgets/categories; review, approve, or reject requests. |
| Expense Service | Kafka | Async event | Publish a newly submitted expense request. |
| Kafka | Decision Service | Async event consumption | Deliver submitted requests for categorization and review. |
| Decision Service | AI Service | gRPC | Obtain an advisory category recommendation through durable, retry-safe work. |
| Decision Service | Kafka | Async event | Publish approval/rejection, allocation lifecycle, and final-spending review outcomes. |
| Kafka | Expense Service | Async event consumption | Update the employee-facing request status. |
| Expense Service and Decision Service | Kafka | Versioned audit events | Deliver durable audit records to Audit Service asynchronously. |

Kafka topics are durable streams, not a request/reply queue. Consumers use independent consumer groups, so a future reporting or audit consumer can read the same events without changing the producers.

## 5. Main workflow

### A. Employee submits an expense request

1. The employee sends a request to Expense Service's REST API.
2. Expense Service validates the request format, authenticated employee identity, and ownership.
3. Expense Service stores an expense request with status `PENDING_DECISION` and an outbox record atomically.
4. Its outbox publisher emits `expense.request.submitted.v1` to Kafka.
5. Expense Service returns the request ID and `PENDING_DECISION` status.

See the versioned payload and topic definitions in [Expense Kafka contracts](expense-service/docs/kafka-events.md) and the Decision Service README. Both services validate the same identifiers, amount/currency rules, event version, and correlation fields.

Expense identifies the target project; Decision resolves its budget and category capacity. AI only suggests a category and cannot approve or reject the request.

### B. Decision Service categorizes and prepares review

1. Decision Service consumes `expense.request.submitted.v1` idempotently.
2. It stores a local review record with status `PENDING_CLASSIFICATION`.
3. Decision persists classification work and dispatches a retry-safe gRPC request to AI Service with the expense details and eligible budget categories.
4. AI Service returns an advisory recommendation; Decision validates it and makes the review available to a manager. AI outages leave classification pending and recoverable.
5. The manager retrieves pending items through Decision Service's REST API.

If AI Service is unavailable, Decision Service keeps the item pending; it must not automatically reject the employee's request. Classification uses a durable work record, idempotency, deadlines, bounded retries, a circuit breaker, and a bulkhead.

### C. Manager approves or rejects

1. The manager calls the approve or reject REST endpoint directly on Decision Service.
2. For approval, Decision Service verifies that the selected category can cover the amount.
3. Decision Service atomically creates an allocation, records the decision, and writes an outbox record.
4. For rejection, Decision Service records the rejection and writes an outbox record.
5. The outbox publisher emits the versioned outcome on `expense.decisions.v1`, including the created `allocationId` on approval.
6. Expense Service consumes the outcome idempotently and updates the employee-visible request status.

### D. Employee submits and corrects final spending

Expense Service sends a uniquely identified final-spending submission to Decision Service through Kafka. Decision owns manager review and emits the result; Expense stays pending until that result arrives. On rejection, Expense records the reason and permits a corrected submission under the agreed lifecycle; on approval, Expense marks the final amount approved. Decision remains authoritative for allocation status, expiry, and unused-budget release.

## 6. Decision and allocation rules

The initial rule set should remain deliberately small:

- Only an authorized manager can approve or reject.
- Decision Service is the sole source of truth for category capacity.
- Approval creates an allocation for the approved amount.
- Approval is rejected when the selected category has insufficient available capacity.
- AI classification is advisory and never an approval decision.
- Final spending is a Decision-owned manager review; Expense does not close the request when the employee submits the final amount.
- Decision controls allocation expiry and unused-budget release, and Expense reflects those lifecycle events from Kafka.

## 7. Reliability and failure handling

### Kafka reliability

- Expense Service and Decision Service use a transactional outbox: local state and outgoing event are stored in one database transaction.
- Consumers use an inbox/processed-event record with a unique event ID to make duplicate delivery safe.
- Failed consumer processing uses configured bounded retries and dead-letter topics. Prerequisite-dependent events have durable deferral/reconciliation, and DLT replay is an operator-visible recovery operation.
- Events are versioned from the beginning, for example `expense.request.submitted.v1`.
- Business events carry an event ID, request ID, correlation ID, type/version, and event time. Audit events carry their entity/aggregate identifier, actor, correlation ID, type/version, and event time.

### Decision → AI gRPC resilience

Decision Service applies Resilience4j around the AI client:

- Short deadline/timeout.
- Circuit Breaker to stop calls to an unhealthy AI Service.
- Bulkhead to limit concurrent AI classification work.
- Bounded retry with backoff only for transient technical failures.

The Kafka listener should persist the received request first and hand classification to controlled work, instead of blocking a consumer partition indefinitely on a slow AI call.

### Consistency

Expense Service is eventually consistent with Decision Service. An employee may temporarily see `PENDING_DECISION` after submitting a request or `PENDING_FINAL_REVIEW` while the manager reviews the final amount. Decision Service's allocation and decision transaction is authoritative.

## 8. Security and observability

- Propagate correlation IDs through REST requests, Kafka events, and Decision-to-AI gRPC metadata.
- Services emit structured logs containing service name, trace ID, correlation ID, request/event ID, and error information.
- Spring Boot Actuator, Micrometer, Prometheus, and Grafana are recommended for health and metrics.
- OpenTelemetry tracing should connect the REST request, Kafka publication/consumption, and Decision → AI gRPC call.
- Service authorization distinguishes employee ownership from project-manager actions. Local identity headers are development scaffolding; a production identity provider/token contract is not included here.
- Minimize sensitive employee text in logs and audit records; retention and AI data-handling policies remain deployment decisions.

## 9. Audit and operational boundaries

- Services write business and audit outbox records in their own database transactions and publish asynchronously to Kafka.
- Audit Service consumes the shared `audit.events.v1` contract; the Audit Service implementation is outside this repository.
- Outbox delivery is at-least-once. Consumers deduplicate by event ID; operators monitor pending outbox work and dead-letter topics and replay only after inspecting the failure.

## 10. Remaining external boundaries

- Production authentication/authorization provider and the trusted identity-token contract are not supplied here. Local identity headers are not production authentication.
- AI Service implementation/provider is not included; Decision's gRPC contract and durable retry boundary are implemented independently of that provider.
- Audit Service implementation, retention, search, and access-control policy are external to these service modules.
- Kafka topic configuration and JSON contracts are versioned in the service code/docs; schema registry, production retention, and multi-broker deployment policies remain deployment concerns.
