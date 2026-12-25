# Contrats Kafka — version 1

Ces contrats sont à partager avec Decision Service avant de brancher ce service. Les messages sont des objets JSON UTF-8. La clé Kafka est le requestId UUID.

## Topics publiés

| Topic | eventType |
|---|---|
| expense.request.submitted.v1 | EXPENSE_CREATED |
| expense.spending.updated.v1 | SPENDING_UPDATED |
| expense.spending.finalized.v1 | SPENDING_FINALIZED |
| expense.lifecycle.v1 | EXPENSE_APPROVED, EXPENSE_REJECTED, ALLOCATION_CREATED, ALLOCATION_EXPIRED, UNUSED_AMOUNT_RELEASED |

Exemple de demande soumise

~~~json
{
  "eventId": "11111111-1111-1111-1111-111111111111",
  "requestId": "22222222-2222-2222-2222-222222222222",
  "projectId": "33333333-3333-3333-3333-333333333333",
  "allocationId": null,
  "eventType": "EXPENSE_CREATED",
  "amount": 400.125,
  "currency": "TND",
  "timestamp": "2026-12-25T00:00:00Z",
  "actorId": "emp-001",
  "employeeId": "emp-001",
  "title": "Formation",
  "reason": "Conférence",
  "requestedAmount": 400.125,
  "correlationId": "22222222-2222-2222-2222-222222222222",
  "schemaVersion": 1
}
~~~

## Topics reçus

| Topic | eventType | Données supplémentaires |
|---|---|---|
| expense.request.approved.v1 | EXPENSE_APPROVED | aucune |
| expense.request.rejected.v1 | EXPENSE_REJECTED | aucune |
| allocation.created.v1 | ALLOCATION_CREATED | allocationId, amount, currency, deadline |
| allocation.expired.v1 | ALLOCATION_EXPIRED | allocationId |
| allocation.unused-released.v1 | UNUSED_AMOUNT_RELEASED | allocationId, amount, currency |

Tous les messages reçus contiennent eventId, requestId, projectId, eventType, timestamp et actorId. Les identifiants sont des UUID et les dates au format ISO 8601 UTC.

~~~json
{
  "eventId": "44444444-4444-4444-4444-444444444444",
  "requestId": "22222222-2222-2222-2222-222222222222",
  "projectId": "33333333-3333-3333-3333-333333333333",
  "eventType": "ALLOCATION_CREATED",
  "allocationId": "55555555-5555-5555-5555-555555555555",
  "amount": 400.125,
  "currency": "TND",
  "deadline": "2027-01-31T23:59:59Z",
  "timestamp": "2026-12-25T00:00:00Z",
  "actorId": "decision-service"
}
~~~

Le producteur conserve le même eventId lors des reprises. Expense Service enregistre cet identifiant dans processed_events dans la transaction qui applique l’événement et écrit l’outbox. Les événements reçus peuvent arriver dans un ordre différent entre topics. Une expiration ou libération sans allocation locale est réessayée.

Les erreurs transitoires sont réessayées trois fois après la première tentative, avec une seconde d’intervalle. Les messages invalides et ceux qui échouent définitivement sont dirigés vers <topic>.DLT. La reprise de ces messages se fait après correction de leur cause.

Les topics locaux ont trois partitions et un facteur de réplication de 1. La livraison reste au moins une fois. Les consommateurs doivent dédupliquer par eventId.
