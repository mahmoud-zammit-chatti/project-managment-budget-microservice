# Expense–Decision Kafka contract, version 1

- Expense submissions use `expense.request.submitted.v1`; spending updates and final submissions use `expense.allocation-events.v1`.
- Decision outcomes use `expense.decisions.v1` and identify their wire type in `eventType`.
- Audit records from both services use `audit.events.v1` and the versioned `audit.entity-action.v1` envelope.
- Business events use a stable `eventId`, `eventVersion: 1`, ISO-8601 UTC `occurredAt`, and the original `requestId` as the Kafka key. Audit events use the affected entity/aggregate as their key. Events that correlate across retries include `correlationId`.
- Expense submissions carry the request `title` and `reason` (description); rejected decision events carry the manager explanation in `reason`, returned by Expense as `rejectionReason`. Approval outcomes include the Decision-owned `allocationId`. A final-spending submission has a unique `submissionId`; its review outcome must echo that ID.
- The JSON files in this directory are shared wire fixtures. Both service test suites deserialize or serialize against them so DTO changes cannot silently drift between modules.
- Business delivery is at-least-once; consumers deduplicate by `eventId`. The Audit Service applies the same event-ID deduplication to `audit.entity-action.v1` records.
