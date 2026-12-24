# Budget Decision Platform Architecture

**Status:** Proposed — several decisions are explicitly marked **(Undecided yet)**.

## 1. Purpose

This project demonstrates a realistic microservice workflow for employee expense requests and project-budget decisions. Its priorities are clear service ownership, REST and gRPC communication, Kafka-based asynchronous processing, reliable message delivery, and observability. Detailed accounting logic is intentionally limited.

## 2. High-level architecture

```mermaid
flowchart LR
    Employee[Employee] -->|HTTPS / REST| Gateway[API Gateway]
    Manager[Project Manager / Admin] -->|HTTPS / REST| Gateway

    Gateway -->|REST: submit/check request| Expense[Expense Service]
    Gateway -->|REST: budgets, categories, approve/reject| Decision[Decision Service]

    Expense -->|Kafka: expense.request.submitted.v1| Kafka[(Kafka)]
    Kafka -->|consume submitted request| Decision

    Decision -->|gRPC: classify expense| AI[AI Service]
    AI -->|gRPC: category suggestion + confidence| Decision

    Decision -->|Kafka: expense.request.approved.v1\nexpense.request.rejected.v1| Kafka
    Kafka -->|consume final decision| Expense

    Gateway -.->|gRPC: technical/audit action log\nproposed, non-blocking| Logs[Logs Service]
    Expense -.->|gRPC: technical/audit action log\nproposed, non-blocking| Logs
    Decision -.->|gRPC: technical/audit action log\nproposed, non-blocking| Logs
    AI -.->|gRPC: technical/audit action log\nproposed, non-blocking| Logs
```

Solid arrows are part of the main business flow. Dotted logging arrows reflect the current proposal and must not make a business operation fail if Logs Service is unavailable. The recommended durable audit alternative is described in [Section 9](#9-logs-service-and-audit-design).

## 3. Service boundaries

### API Gateway

The gateway is the public entry point. It does not own business data or implement budget decisions.

Responsibilities:

- Route external HTTP requests to Expense Service or Decision Service.
- Terminate TLS. **(Undecided yet: where TLS is terminated in local and production deployments.)**
- Apply cross-cutting concerns such as request IDs, rate limits, and basic request-size limits.
- Authenticate incoming users and propagate their identity/roles. **(Undecided yet: identity provider, token format, and whether each downstream service also validates tokens.)**

The gateway must not access service databases or replace service-level authorization.

### Expense Service

Expense Service is the employee-facing workflow owner. It does not own budgets, categories, allocations, or approval rules.

It owns:

- Expense request fields: request ID, employee ID, title, reason, amount, and timestamps.
- The employee-visible request state.
- Idempotency information for duplicate REST submissions.
- Its outbox and processed-event inbox records.

Suggested request states:

```text
SUBMITTED → PENDING_DECISION → APPROVED | REJECTED
```

`PENDING_DECISION` means the request has been accepted by Expense Service but a final Decision Service outcome has not been consumed yet.

External REST endpoints, initially:

```text
POST /expense-requests
GET  /expense-requests/{requestId}
GET  /expense-requests?mine=true
```

On submission, Expense Service writes the expense request and an outbox record in one local database transaction. An outbox publisher sends the submission event to Kafka. The REST response should normally be `202 Accepted`, with the request ID and a pending status.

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

Admin/manager REST endpoints, initially:

```text
POST /budgets
PUT  /budgets/{budgetId}
POST /budgets/{budgetId}/categories
PUT  /budgets/{budgetId}/categories/{categoryId}
GET  /decision-requests?status=PENDING_MANAGER_REVIEW
POST /decision-requests/{requestId}/approve
POST /decision-requests/{requestId}/reject
```

Decision Service consumes the employee submission event, asks AI Service for a category suggestion, then places the request in `PENDING_MANAGER_REVIEW`. The manager's REST action is the approval/rejection command; Kafka does not replace the manager-facing API.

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

Decision Service validates every suggested category against its own database. **(Undecided yet: confidence threshold, fallback when confidence is low, and whether the manager may override the suggestion.)**

### Logs Service

Logs Service receives technical/action records from the other services under the current proposal. It must not own business decisions or become the source of truth for budgets, expenses, or allocations.

Possible responsibilities:

- Store append-only records for significant business actions and state transitions.
- Provide audit search by request ID, budget ID, actor ID, correlation ID, and time range.
- Retain trace/correlation identifiers needed to investigate a cross-service operation.

**(Undecided yet: whether this is a business Audit Service, a technical logging platform, or both. These should ideally be separated.)**

## 4. Communication contracts

| From | To | Transport | Purpose |
|---|---|---|---|
| Employee | API Gateway → Expense Service | HTTPS/REST | Submit and query expense requests. |
| Manager/Admin | API Gateway → Decision Service | HTTPS/REST | Manage budgets/categories; review, approve, or reject requests. |
| Expense Service | Kafka | Async event | Publish a newly submitted expense request. |
| Kafka | Decision Service | Async event consumption | Deliver submitted requests for categorization and review. |
| Decision Service | AI Service | gRPC | Obtain an immediate typed category recommendation. |
| Decision Service | Kafka | Async event | Publish final approval/rejection after the manager's decision and allocation transaction. |
| Kafka | Expense Service | Async event consumption | Update the employee-facing request status. |
| Services | Logs Service | gRPC, proposed | Record actions/transitions without blocking business operations. |

Kafka topics are durable streams, not a request/reply queue. Consumers use independent consumer groups, so a future reporting or audit consumer can read the same events without changing the producers.

## 5. Main workflow

### A. Employee submits an expense request

1. The employee sends `POST /expense-requests` through API Gateway.
2. Expense Service validates the request format and caller identity.
3. Expense Service stores an expense request with status `PENDING_DECISION` and an outbox record atomically.
4. Its outbox publisher emits `expense.request.submitted.v1` to Kafka.
5. Expense Service returns `202 Accepted` with the request ID.

Illustrative event payload:

```json
{
  "eventId": "evt-...",
  "eventType": "expense.request.submitted.v1",
  "requestId": "req-...",
  "employeeId": "emp-...",
  "budgetId": "budget-...",
  "title": "Design-tool subscription",
  "reason": "Annual team licence",
  "amount": 400,
  "currency": "TND",
  "correlationId": "corr-...",
  "occurredAt": "..."
}
```

**(Undecided yet: whether the employee selects a category, a budget/project, both, or neither. If the category is selected by the employee, AI should validate/suggest rather than silently replace it.)**

### B. Decision Service categorizes and prepares review

1. Decision Service consumes `expense.request.submitted.v1` idempotently.
2. It stores a local review record with status `PENDING_CLASSIFICATION`.
3. It calls AI Service by gRPC with the expense details and the list of categories allowed by the relevant budget.
4. AI Service returns a recommendation; Decision Service validates it and changes the review state to `PENDING_MANAGER_REVIEW`.
5. The manager retrieves pending items through Decision Service's REST API.

If AI Service is unavailable, Decision Service keeps the item pending; it must not automatically reject the employee's request. Retry and manual-category fallback behavior are **(Undecided yet)**.

### C. Manager approves or rejects

1. The manager calls the approve or reject REST endpoint through API Gateway.
2. For approval, Decision Service verifies that the selected category can cover the amount.
3. Decision Service atomically creates an allocation, records the decision, and writes an outbox record.
4. For rejection, Decision Service records the rejection and writes an outbox record.
5. The outbox publisher emits either `expense.request.approved.v1` or `expense.request.rejected.v1`.
6. Expense Service consumes the outcome idempotently and updates the employee-visible request status.

## 6. Decision and allocation rules

The initial rule set should remain deliberately small:

- Only an authorized manager can approve or reject.
- Decision Service is the sole source of truth for category capacity.
- Approval creates an allocation for the approved amount.
- Approval is rejected when the selected category has insufficient available capacity.
- AI classification is advisory and never an approval decision.

**(Undecided yet: whether an allocation represents a final expense, a temporary reservation, or a planned expense that can later be released.)**

## 7. Reliability and failure handling

### Kafka reliability

- Expense Service and Decision Service use a transactional outbox: local state and outgoing event are stored in one database transaction.
- Consumers use an inbox/processed-event record with a unique event ID to make duplicate delivery safe.
- Failed consumer processing uses bounded retries and a dead-letter topic (DLT). **(Undecided yet: retry count, backoff, and DLT replay process.)**
- Events are versioned from the beginning, for example `expense.request.submitted.v1`.
- Every event carries an event ID, request ID, correlation ID, type/version, and timestamp.

### Decision → AI gRPC resilience

Decision Service applies Resilience4j around the AI client:

- Short deadline/timeout.
- Circuit Breaker to stop calls to an unhealthy AI Service.
- Bulkhead to limit concurrent AI classification work.
- Bounded retry with backoff only for transient technical failures.

The Kafka listener should persist the received request first and hand classification to controlled work, instead of blocking a consumer partition indefinitely on a slow AI call.

### Consistency

Expense Service is eventually consistent with Decision Service. An employee may temporarily see `PENDING_DECISION` after submitting a request. Decision Service's allocation and decision transaction is authoritative.

## 8. Security and observability

- API Gateway propagates a correlation ID to REST headers, Kafka headers, and gRPC metadata.
- Services emit structured logs containing service name, trace ID, correlation ID, request/event ID, and error information.
- Spring Boot Actuator, Micrometer, Prometheus, and Grafana are recommended for health and metrics.
- OpenTelemetry tracing should connect the REST request, Kafka publication/consumption, and Decision → AI gRPC call.
- Authorization must distinguish employees from project managers. **(Undecided yet: role model and identity provider.)**
- Sensitive employee text should be minimized/redacted in logs and audit records. **(Undecided yet: data-retention policy and AI-data handling policy.)**

## 9. Logs Service and audit design

The current proposal sends all action/transition records to Logs Service by gRPC. This is possible only if it is explicitly non-blocking: a Logs Service outage must not prevent an expense request, budget update, or manager decision from completing.

The recommended design is:

- Use structured application logs and OpenTelemetry for technical diagnostics.
- Let an Audit Service consume Kafka business events for durable, replayable business history.
- Do not make business transactions synchronously dependent on a logging service.

**(Undecided yet: retain the proposed gRPC Logs Service, replace it with Kafka-consuming Audit Service, or use both with clearly separate purposes.)**

## 10. Open decisions

- **(Undecided yet)** Database technology and whether every service has a separate database instance or a separate schema/database on the same local server.
- **(Undecided yet)** Kafka topic naming, partition keys, retention, and consumer groups.
- **(Undecided yet)** Event schema format and governance: JSON Schema, Avro/Protobuf, and whether to add a schema registry.
- **(Undecided yet)** Authentication/authorization implementation and service-to-service trust model.
- **(Undecided yet)** AI model/provider, data sent to it, confidence threshold, cost limits, and manual fallback.
- **(Undecided yet)** Allocation lifecycle: final expense versus reservation/confirmation/release lifecycle.
- **(Undecided yet)** Nginx versus Spring Cloud Gateway, and local Docker Compose topology.
- **(Undecided yet)** Definition of audit versus technical logging, retention, and access control.
