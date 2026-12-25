# Contrat Audit via Kafka

Expense Service publie sur `audit.expense.events.v1` depuis son worker Outbox après la transaction métier. Le topic est configurable avec `AUDIT_KAFKA_TOPIC`. La clé est `requestId` pour conserver l’ordre des messages d’une demande dans une partition.

Le message JSON reprend l’enveloppe Expense existante. Exemple illustratif

```json
{
  "eventId": "c3a3f7e6-7b19-4ef2-8dae-23a6f67d72a1",
  "requestId": "1a3417bd-7868-43ed-866b-5dd6264d7e31",
  "projectId": "a121bf64-1af0-4be2-8556-fbd94807305e",
  "allocationId": null,
  "eventType": "EXPENSE_CREATED",
  "amount": 100,
  "currency": "TND",
  "timestamp": "2026-01-15T10:00:00Z",
  "actorId": "employee-42",
  "employeeId": "employee-42",
  "title": "Training",
  "reason": null,
  "requestedAmount": 100,
  "correlationId": "1a3417bd-7868-43ed-866b-5dd6264d7e31",
  "schemaVersion": 1
}
```

Les champs facultatifs peuvent être nuls. Les montants sont des nombres décimaux. Audit Service utilise son propre groupe de consommateurs, par exemple `audit-service`, et persiste les événements dans sa propre base.

## Livraison et reprise

- Expense attend l’accusé du broker dans le worker. `audit_status=DELIVERED` signifie que Kafka a accepté le message. Ce statut ne confirme pas sa persistance dans Audit Service.
- Un échec de publication est repris indépendamment de la destination Kafka métier. Après dix échecs, l’état devient FAILED. Après résolution, une reprise peut être effectuée via `OutboxDeliveryWorker.replayFailed`.
- Une interruption ou un délai dépassé peut provoquer un doublon. Audit Service doit imposer l’unicité de `eventId`, traiter les doublons comme déjà enregistrés et valider l’offset après la transaction de persistance.
- Audit Service doit prévoir ses propres reprises et une file d’échec pour les messages non traitables. La rétention Kafka doit couvrir les interruptions prévues et la file d’échec doit être surveillée.

## Configuration

Le bootstrap Kafka et les paramètres du producteur existants sont partagés. Le délai d’attente du worker est configurable avec `AUDIT_KAFKA_TIMEOUT_MS` (3 000 ms par défaut). L’appel initial à Kafka peut aussi attendre jusqu’au `max.block.ms` du producteur. Ces attentes restent dans le worker.

En local, le service crée le topic avec trois partitions et une réplique si la création de topics est autorisée. Adapter le provisionnement et la réplication pour les environnements déployés.
